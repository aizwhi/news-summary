# news-summary

技術ニュースのRSSを毎朝集めて、Gemini API(無料枠)で3行に要約するリポジトリです。
Androidアプリはここで作られる JSON を読んで表示します。

## アプリのインストール

スマホで [Releases の最新版](https://github.com/aizwhi/news-summary/releases/latest) を開き、`.apk` をタップしてインストールします。
`android/` を変更して push すると、GitHub Actions が自動で APK を作ってリリースします。

- 一覧画面：カテゴリ（国内IT・キャリア・ネットワーク・AI・Windows・開発・クラウド・セキュリティ・脆弱性・ガジェット・車・経済・株式）で絞り込み。サイト別（見出しタップでたたむ）と新着順を切り替え。タップで元記事を開き、開いた記事は薄く表示
- ウィジェット：記事をスクロールできる一覧で表示（サイト色・見出し・要約2行）。見出し行のカテゴリをタップで切り替え、記事タップで元記事を開いて既読に。右上のボタンで更新
- 設定画面（⚙）：表示するカテゴリとサイト、表示期間（6時間〜7日）、既読を隠すか、車のニュースのメーカー・車種での絞り込みを選べる。アプリとウィジェット共通

## 仕組み

1. GitHub Actions が毎日 2:23・8:23・14:23・20:23(日本時間。混雑で遅れることあり)に `scripts/summarize.py` を実行
2. `feeds.json` のサイトから直近48時間の記事を集める(1サイト最大20件)（`days` を書いたサイトはその日数。更新の少ないJPCERTは14日）
3. まだ要約していない記事だけを Gemini API でまとめて要約(無料枠の回数を節約)
4. 結果を `data/news.json` に保存してコミット(7日分を保持。件数の多いサイトは `keep` で3日分)

アプリから読む URL:

```
https://raw.githubusercontent.com/aizwhi/news-summary/main/data/news.json
```

## 設定

| 場所 | 名前 | 内容 |
|---|---|---|
| Settings → Secrets → Actions | `GEMINI_API_KEY` | Google AI Studio で作ったキー(必須) |
| Settings → Variables → Actions | `GEMINI_MODEL` | 使うモデルを変えたいときだけ(任意) |

取得するサイトを変えるときは `feeds.json` を編集します。`days` で取得・保持する日数、`max` で1回に取る件数の上限、`keep` で保存する日数を変えられます。

## 手動で実行する

Actions タブ → 「ニュース要約」→ 「Run workflow」。

## news.json の形

```json
{
 "generated_at": "2026-12-05T05:24:10+09:00",
 "count": 30,
 "items": [
  {
   "source": "Publickey",
   "category": "国内IT",
   "title": "元の見出し",
   "title_ja": "日本語の見出し",
   "url": "https://...",
   "published": "2026-12-04T10:00:00+09:00",
   "summary": ["1行目", "2行目", "3行目"],
   "summarized": true
  }
 ]
}
```

`summarized` が `false` の記事は要約に失敗したもので、本文の冒頭が入っています。次回の実行で再度要約されます。
