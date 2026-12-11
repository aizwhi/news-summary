package com.aizwhi.newssummary

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** 1件の記事（要約済み） */
data class Article(
    val source: String,
    val category: String,
    val title: String,
    val url: String,
    val published: String,
    val summary: List<String>,
) {
    /** 「12/4 10:00」の形の日時 */
    val timeLabel: String
        get() = runCatching { OffsetDateTime.parse(published).format(DateTimeFormatter.ofPattern("M/d HH:mm")) }
            .getOrDefault("")

    /** 公開日時（ミリ秒）。読めないときは 0 */
    val epochMs: Long by lazy {
        runCatching { OffsetDateTime.parse(published).toInstant().toEpochMilli() }.getOrDefault(0L)
    }
}

data class Source(val name: String, val category: String)

data class Feed(val generatedAt: String, val items: List<Article>, val sources: List<Source>)

/** GitHub にある news.json の取得と、端末内への保存 */
object News {
    private const val URL_JSON = "https://raw.githubusercontent.com/aizwhi/news-summary/main/data/news.json"
    private const val CACHE = "news.json"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("news", Context.MODE_PRIVATE)

    fun parse(text: String): Feed {
        val o = JSONObject(text)
        val a = o.getJSONArray("items")
        val items = (0 until a.length()).map { i ->
            val x = a.getJSONObject(i)
            val s = x.optJSONArray("summary")
            Article(
                source = x.optString("source"),
                category = x.optString("category"),
                title = x.optString("title_ja").ifBlank { x.optString("title") },
                url = x.optString("url"),
                published = x.optString("published"),
                summary = if (s == null) emptyList() else (0 until s.length()).map { s.getString(it) }.filter { it.isNotBlank() },
            )
        }.filter { it.url.isNotBlank() }
        // サイトの並び順（無ければ記事に出てくる順）
        val sa = o.optJSONArray("sources")
        val listed = if (sa == null) emptyList() else (0 until sa.length()).map {
            val x = sa.getJSONObject(it)
            Source(x.optString("name"), x.optString("category"))
        }
        val extra = items.map { Source(it.source, it.category) }.distinctBy { it.name }
            .filter { e -> listed.none { it.name == e.name } }
        return Feed(o.optString("generated_at"), items, listed + extra)
    }

    /** 端末に保存してある最後のデータ */
    fun load(ctx: Context): Feed? = runCatching {
        parse(File(ctx.filesDir, CACHE).readText())
    }.getOrNull()

    /** GitHub から取り直す。成功したら true */
    fun download(ctx: Context): Boolean {
        val ok = runCatching {
            val c = URL(URL_JSON).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.useCaches = false
            c.setRequestProperty("Cache-Control", "no-cache")
            try {
                if (c.responseCode != 200) return@runCatching false
                val text = c.inputStream.bufferedReader(Charsets.UTF_8).readText()
                parse(text) // 壊れたデータは保存しない
                File(ctx.filesDir, CACHE).writeText(text)
                true
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
        val e = prefs(ctx).edit()
        e.putBoolean("failed", !ok)
        e.putBoolean("refreshing", false)
        if (ok) e.putLong("fetched_at", System.currentTimeMillis())
        e.apply()
        return ok
    }

    fun fetchedAt(ctx: Context) = prefs(ctx).getLong("fetched_at", 0L)
    fun failed(ctx: Context) = prefs(ctx).getBoolean("failed", false)
    fun refreshing(ctx: Context) = prefs(ctx).getBoolean("refreshing", false)
    fun setRefreshing(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("refreshing", on).apply()

    /** サイトごとの色（サイト一覧の順に割り当てる） */
    private val SITE_COLORS = intArrayOf(
        0xFF5AD19A.toInt(), 0xFF4DA3FF.toInt(), 0xFFE0B354.toInt(), 0xFFFF9F43.toInt(), 0xFF7FD3FF.toInt(),
        0xFFFF6B6B.toInt(), 0xFFC58CFF.toInt(), 0xFFFF8CC6.toInt(), 0xFFB5E36B.toInt(), 0xFF9AA0FF.toInt(),
        0xFFFFD166.toInt(), 0xFF4ECDC4.toInt(), 0xFFF38181.toInt(), 0xFFA0E7E5.toInt(), 0xFFFFAAA5.toInt(),
        0xFF95E1D3.toInt(), 0xFFDDA0DD.toInt(), 0xFFF9ED69.toInt(), 0xFF6C9BFF.toInt(), 0xFFFFB86B.toInt(),
        0xFF8BE9FD.toInt(), 0xFFE6A0FF.toInt(), 0xFFA8E6A3.toInt(), 0xFFFF7AA2.toInt(), 0xFFC9B6FF.toInt(),
        0xFF7CE0B5.toInt(), 0xFFFFC2E2.toInt(), 0xFFB0C4FF.toInt(),
    )

    fun siteColor(sources: List<Source>, name: String): Int {
        val i = sources.indexOfFirst { it.name == name }
        return SITE_COLORS[(if (i < 0) (name.hashCode() and 0x7fffffff) else i) % SITE_COLORS.size]
    }

    fun catColor(c: String) = when (c) {
        "クラウド" -> 0xFF4DA3FF.toInt()
        "国内IT" -> 0xFF5AD19A.toInt()
        "セキュリティ" -> 0xFFFF6B6B.toInt()
        "キャリア" -> 0xFFC58CFF.toInt()
        "AI" -> 0xFFFF8CC6.toInt()
        "Windows" -> 0xFF7FD3FF.toInt()
        "ネットワーク" -> 0xFFFF9F43.toInt()
        "開発" -> 0xFFB5E36B.toInt()
        "脆弱性" -> 0xFFFF7AA2.toInt()
        "ガジェット" -> 0xFF8BE9FD.toInt()
        "車" -> 0xFFFFB86B.toInt()
        "経済" -> 0xFFFFD166.toInt()
        "株式" -> 0xFF4ECDC4.toInt()
        else -> 0xFFE0B354.toInt()
    }

    /** ウィジェットごとに選んだカテゴリ */
    const val ALL = "すべて"
    fun widgetCat(ctx: Context, id: Int) = prefs(ctx).getString("wcat_$id", ALL) ?: ALL
    fun setWidgetCat(ctx: Context, id: Int, c: String) = prefs(ctx).edit().putString("wcat_$id", c).apply()

    /** 記事のあるカテゴリ（サイト一覧の順） */
    fun categories(feed: Feed?): List<String> {
        val items = feed?.items.orEmpty()
        return listOf(ALL) + feed?.sources.orEmpty().map { it.category }
            .filter { c -> c.isNotBlank() && items.any { it.category == c } }.distinct()
    }

    // ---- 設定（アプリとウィジェット共通） ----

    /** 表示期間の選択肢（時間）と表示名 */
    val WINDOWS = listOf(6 to "6時間", 12 to "12時間", 24 to "24時間", 48 to "2日", 72 to "3日", 168 to "7日")
    fun windowHours(ctx: Context) = prefs(ctx).getInt("window_hours", 48)
    fun setWindowHours(ctx: Context, h: Int) = prefs(ctx).edit().putInt("window_hours", h).apply()
    fun windowLabel(ctx: Context) = WINDOWS.firstOrNull { it.first == windowHours(ctx) }?.second ?: "${windowHours(ctx)}時間"

    /** 非表示にしたカテゴリ */
    fun hiddenCats(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden_cats", emptySet()) ?: emptySet()
    fun setCatHidden(ctx: Context, c: String, hidden: Boolean) {
        val set = hiddenCats(ctx).toMutableSet()
        if (hidden) set.add(c) else set.remove(c)
        prefs(ctx).edit().putStringSet("hidden_cats", set).apply()
    }

    /** 非表示にしたサイト */
    fun hiddenSites(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden_sites", emptySet()) ?: emptySet()
    fun setSiteHidden(ctx: Context, name: String, hidden: Boolean) {
        val set = hiddenSites(ctx).toMutableSet()
        if (hidden) set.add(name) else set.remove(name)
        prefs(ctx).edit().putStringSet("hidden_sites", set).apply()
    }

    /** 既読の記事を一覧から外すか */
    fun hideRead(ctx: Context) = prefs(ctx).getBoolean("hide_read", false)
    fun setHideRead(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("hide_read", on).apply()

    /** 設定（カテゴリ・表示期間・既読）で絞り込んだデータ。画面とウィジェットはこれを使う */
    fun loadVisible(ctx: Context): Feed? {
        val feed = load(ctx) ?: return null
        val hidden = hiddenCats(ctx)
        val offSites = hiddenSites(ctx)
        val since = System.currentTimeMillis() - windowHours(ctx) * 3600_000L
        val read = if (hideRead(ctx)) readSet(ctx) else emptySet()
        val carWords = carWords(ctx)
        val items = feed.items.filter {
            it.category !in hidden && it.source !in offSites && (it.epochMs == 0L || it.epochMs >= since) && it.url !in read &&
                (it.category != CAR || carWords.isEmpty() || matches(it, carWords))
        }
        return feed.copy(items = items)
    }

    // ---- 車のニュースの絞り込み（メーカー・車種） ----
    const val CAR = "車"

    /** メーカー名と、記事中での書かれ方 */
    val MAKERS = listOf(
        "トヨタ" to listOf("トヨタ", "TOYOTA"),
        "レクサス" to listOf("レクサス", "LEXUS"),
        "ホンダ" to listOf("ホンダ", "HONDA"),
        "日産" to listOf("日産", "NISSAN"),
        "マツダ" to listOf("マツダ", "MAZDA"),
        "スバル" to listOf("スバル", "SUBARU"),
        "スズキ" to listOf("スズキ", "SUZUKI"),
        "ダイハツ" to listOf("ダイハツ", "DAIHATSU"),
        "三菱" to listOf("三菱自", "MITSUBISHI"),
        "輸入車" to listOf("メルセデス", "BMW", "アウディ", "フォルクスワーゲン", "ポルシェ", "ボルボ",
            "テスラ", "BYD", "ヒョンデ", "ジープ", "プジョー", "ルノー", "フィアット", "MINI", "ランドローバー"),
    )
    fun carMakers(ctx: Context): Set<String> = prefs(ctx).getStringSet("car_makers", emptySet()) ?: emptySet()
    fun setCarMaker(ctx: Context, m: String, on: Boolean) {
        val set = carMakers(ctx).toMutableSet()
        if (on) set.add(m) else set.remove(m)
        prefs(ctx).edit().putStringSet("car_makers", set).apply()
    }
    /** 車種などの自由入力（「、」「,」「空白」区切り） */
    fun carKeywords(ctx: Context) = prefs(ctx).getString("car_keywords", "") ?: ""
    fun setCarKeywords(ctx: Context, s: String) = prefs(ctx).edit().putString("car_keywords", s).apply()

    /** 絞り込みに使う言葉。空なら絞り込まない */
    fun carWords(ctx: Context): List<String> {
        val chosen = carMakers(ctx)
        val fromMakers = MAKERS.filter { it.first in chosen }.flatMap { it.second }
        val free = carKeywords(ctx).split(Regex("[,、，　\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }
        return fromMakers + free
    }

    private fun matches(a: Article, words: List<String>): Boolean {
        val text = a.title + " " + a.summary.joinToString(" ")
        return words.any { text.contains(it, ignoreCase = true) }
    }

    /** 全カテゴリ（設定画面用、サイト一覧の順） */
    fun allCategories(feed: Feed?): List<String> =
        feed?.sources.orEmpty().map { it.category }.filter { it.isNotBlank() }.distinct()

    // 表示のしかた（サイト別 / 新着順）と、たたんだサイト
    fun bySite(ctx: Context) = prefs(ctx).getBoolean("by_site", true)
    fun setBySite(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("by_site", on).apply()
    fun collapsed(ctx: Context): Set<String> = prefs(ctx).getStringSet("collapsed", emptySet()) ?: emptySet()
    fun toggleCollapsed(ctx: Context, name: String) {
        val set = collapsed(ctx).toMutableSet()
        if (!set.remove(name)) set.add(name)
        prefs(ctx).edit().putStringSet("collapsed", set).apply()
    }

    // 既読の記事（アプリで開いたもの）
    fun readSet(ctx: Context): Set<String> = prefs(ctx).getStringSet("read", emptySet()) ?: emptySet()

    fun markRead(ctx: Context, url: String, keep: Collection<String>) {
        // 今のデータに無い古い既読は捨てて、増え続けないようにする
        val set = readSet(ctx).filter { it in keep }.toMutableSet()
        set.add(url)
        prefs(ctx).edit().putStringSet("read", set).apply()
    }
}
