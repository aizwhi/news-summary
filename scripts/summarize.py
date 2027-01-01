"""RSSを集めて Gemini API(無料枠)で3行要約し、data/news.json に保存する。

環境変数:
  GEMINI_API_KEY  必須。GitHub Secrets から渡す
  GEMINI_MODEL    任意。使うモデルを先頭に追加する(例: gemini-2.5-flash)
"""

from __future__ import annotations

import html
import json
import os
import re
import sys
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import feedparser
import requests

ROOT = Path(__file__).resolve().parent.parent
FEEDS_FILE = ROOT / "feeds.json"
OUT_FILE = ROOT / "data" / "news.json"

JST = timezone(timedelta(hours=9))
PER_FEED = 20           # 1サイト・1回あたり最大何件取るか
LOOKBACK_HOURS = 48     # 何時間前までの記事を対象にするか
KEEP_DAYS = 7           # news.json に何日分残すか(アプリ側で表示期間を選ぶ)
BATCH_SIZE = 15         # 1回のAPI呼び出しで要約する件数(無料枠の回数節約。多すぎると応答が遅れて時間切れになる)
MODELS = ["gemini-3.1-flash-lite"]  # 最初に試すモデル。使えないときは list_models() で今あるモデルから選ぶ
LIST_URL = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200"
API_URL = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
UA = "news-summary/1.0 (+https://github.com/aizwhi/news-summary)"


def clean(text: str, limit: int = 600) -> str:
    text = re.sub(r"<[^>]+>", " ", text or "")
    text = re.sub(r"\s+", " ", html.unescape(text)).strip()
    return text[:limit]


def entry_time(e) -> datetime | None:
    for key in ("published_parsed", "updated_parsed"):
        t = e.get(key)
        if t:
            return datetime(*t[:6], tzinfo=timezone.utc)
    return None


def lookback(feed: dict) -> timedelta:
    """更新の少ないサイト(JPCERTなど)は feeds.json の "days" で長めに取る"""
    return timedelta(days=feed["days"]) if feed.get("days") else timedelta(hours=LOOKBACK_HOURS)


def keep_for(feed: dict | None) -> timedelta:
    """保存する期間。件数の多いサイトは feeds.json の "keep" で短くできる(データを軽くするため)"""
    feed = feed or {}
    if feed.get("keep"):
        return max(timedelta(days=feed["keep"]), lookback(feed))
    return max(timedelta(days=KEEP_DAYS), lookback(feed))


def fetch_feed(feed: dict, now: datetime) -> list[dict]:
    try:
        r = requests.get(feed["url"], headers={"User-Agent": UA}, timeout=30)
        r.raise_for_status()
    except requests.RequestException as ex:
        print(f"[warn] {feed['name']}: 取得失敗 {ex}", file=sys.stderr)
        return []
    parsed = feedparser.parse(r.content)
    items = []
    for e in parsed.entries:
        url = e.get("link")
        if not url:
            continue
        t = entry_time(e)
        if t and now - t > lookback(feed):
            continue
        items.append({
            "source": feed["name"],
            "category": feed["category"],
            "title": clean(e.get("title", ""), 200),
            "url": url,
            "published": (t or now).astimezone(JST).isoformat(),
            "_text": clean(e.get("summary") or e.get("description") or ""),
        })
        if len(items) >= feed.get("max", PER_FEED):  # 件数の多いサイト(JVNなど)は "max" で絞る
            break
    print(f"{feed['name']}: {len(items)}件")
    return items


SCHEMA = {
    "type": "ARRAY",
    "items": {
        "type": "OBJECT",
        "properties": {
            "id": {"type": "INTEGER"},
            "title_ja": {"type": "STRING"},
            "summary": {"type": "ARRAY", "items": {"type": "STRING"}},
        },
        "required": ["id", "title_ja", "summary"],
    },
}

PROMPT = """あなたはIT・クラウド分野のニュース編集者です。
以下の各記事について、インフラエンジニア向けに日本語で要約してください。
- title_ja: 日本語の見出し(元が日本語ならそのまま、英語なら自然な日本語に訳す。40字以内)
- summary: 要点を3行(各行40字以内、体言止め可)。本文が短い場合も見出しから分かる範囲で書く
- 推測で事実を足さない
- id は入力の id をそのまま返す

記事:
{articles}"""


def list_models(key: str) -> list[str]:
    """今使える Flash 系モデルを、Flash-Lite・正式版・新しい順に並べて返す(古いモデルの終了に備える)"""
    try:
        r = requests.get(LIST_URL, headers={"x-goog-api-key": key}, timeout=30)
        r.raise_for_status()
        names = [m["name"].split("/", 1)[-1] for m in r.json().get("models", [])
                 if "generateContent" in m.get("supportedGenerationMethods", [])]
    except (requests.RequestException, ValueError, KeyError) as ex:
        print(f"[warn] モデル一覧の取得に失敗 {ex}", file=sys.stderr)
        return []

    def version(n: str) -> float:
        m = re.search(r"gemini-(\d+(?:\.\d+)?)", n)
        return float(m.group(1)) if m else 0.0

    flash = [n for n in names if "flash" in n
             and not re.search(r"image|tts|audio|live|thinking|exp|embedding|native", n)]
    flash.sort(key=lambda n: ("lite" not in n, "preview" in n, -version(n), n))
    return flash[:4]


def call_gemini(articles: list[dict], key: str, models: list[str]) -> dict[int, dict]:
    body = {
        "contents": [{"parts": [{"text": PROMPT.format(
            articles=json.dumps(articles, ensure_ascii=False, indent=1))}]}],
        "generationConfig": {
            "responseMimeType": "application/json",
            "responseSchema": SCHEMA,
            "temperature": 0.2,
        },
    }
    for model in models:
        for attempt in range(3):
            try:
                r = requests.post(API_URL.format(model=model), json=body, timeout=180,
                                  headers={"x-goog-api-key": key})
            except requests.RequestException as ex:
                print(f"[warn] {model}: 通信エラー {ex}", file=sys.stderr)
                time.sleep(10)
                continue
            if r.status_code == 200:
                try:
                    text = r.json()["candidates"][0]["content"]["parts"][0]["text"]
                    return {int(x["id"]): x for x in json.loads(text)}
                except (KeyError, IndexError, ValueError) as ex:
                    print(f"[warn] {model}: 応答の解析に失敗 {ex}", file=sys.stderr)
                    break
            if r.status_code in (429, 500, 503):
                wait = 20 * (attempt + 1)
                print(f"[warn] {model}: HTTP {r.status_code}、{wait}秒待って再試行", file=sys.stderr)
                time.sleep(wait)
                continue
            print(f"[warn] {model}: HTTP {r.status_code} {r.text[:200]}", file=sys.stderr)
            break  # 404(モデル無し)などは次のモデルへ
    return {}


def main() -> int:
    key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not key:
        print("GEMINI_API_KEY が設定されていません", file=sys.stderr)
        return 1
    models = MODELS[:]
    if os.environ.get("GEMINI_MODEL"):
        models.insert(0, os.environ["GEMINI_MODEL"].strip())
    for m in list_models(key):  # 予備のモデルは、その時点で本当にあるものから選ぶ
        if m not in models:
            models.append(m)
    print("使うモデルの順番:", " → ".join(models))

    now = datetime.now(timezone.utc)
    feeds = json.loads(FEEDS_FILE.read_text(encoding="utf-8"))

    old = {}
    if OUT_FILE.exists():
        try:
            old = {x["url"]: x for x in json.loads(OUT_FILE.read_text(encoding="utf-8"))["items"]}
        except (ValueError, KeyError):
            pass

    # 同じ記事が複数のフィードに載ることがある(@IT全体と自分戦略研究所など)。先に書いたサイトを優先
    fresh, seen = [], set()
    for f in feeds:
        for it in fetch_feed(f, now):
            if it["url"] not in seen:
                seen.add(it["url"])
                fresh.append(it)
    todo = [it for it in fresh if not old.get(it["url"], {}).get("summarized")]
    # 前回までに要約できず、もうRSSから消えた記事も、保存期間のうちは要約をやり直す(本文の代わりに控えの冒頭を使う)
    fresh_urls = {it["url"] for it in fresh}
    retry = [dict(x, _text=" ".join(x.get("summary", []))) for x in old.values()
             if not x.get("summarized") and x["url"] not in fresh_urls]
    print(f"新規に要約する記事: {len(todo)}件、やり直し: {len(retry)}件")
    todo += retry

    for i in range(0, len(todo), BATCH_SIZE):
        batch = todo[i:i + BATCH_SIZE]
        payload = [{"id": n, "title": it["title"], "body": it["_text"]} for n, it in enumerate(batch)]
        result = call_gemini(payload, key, models)
        for n, it in enumerate(batch):
            r = result.get(n)
            if r and r.get("summary"):
                it["title_ja"] = r.get("title_ja") or it["title"]
                it["summary"] = [s.strip() for s in r["summary"] if s.strip()][:3]
                it["summarized"] = True
        if i + BATCH_SIZE < len(todo):
            time.sleep(5)

    merged = dict(old)
    for it in fresh:
        if it["url"] in merged and merged[it["url"]].get("summarized"):
            # 要約は使い回し、サイト名とカテゴリだけ今の設定に合わせる
            merged[it["url"]]["source"] = it["source"]
            merged[it["url"]]["category"] = it["category"]
            continue
        if not it.get("summarized"):  # 要約失敗時は本文の冒頭で代用し、次回また要約を試す
            it["title_ja"] = it["title"]
            it["summary"] = [it["_text"][:80]] if it["_text"] else []
            it["summarized"] = False
        it.pop("_text", None)
        merged[it["url"]] = it

    for it in retry:  # やり直した記事は、成功したものだけ差し替わる
        it.pop("_text", None)
        merged[it["url"]] = it

    by_name = {f["name"]: f for f in feeds}
    items = [x for x in merged.values()
             if x["source"] in by_name  # feeds.json から外したサイトは消す
             and datetime.fromisoformat(x["published"]) >= now - keep_for(by_name[x["source"]])]
    items.sort(key=lambda x: x["published"], reverse=True)

    OUT_FILE.parent.mkdir(exist_ok=True)
    OUT_FILE.write_text(json.dumps({
        "generated_at": now.astimezone(JST).isoformat(timespec="seconds"),
        "count": len(items),
        "sources": [{"name": f["name"], "category": f["category"]} for f in feeds],
        "items": items,
    }, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    ok = sum(1 for x in items if x.get("summarized"))
    print(f"保存しました: {len(items)}件(要約済み {ok}件)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
