package com.aizwhi.newssummary

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 一覧画面：カテゴリ別に記事と3行要約を表示し、タップで元記事を開く */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var chips: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private var category = ALL

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        category = savedInstanceState?.getString("category") ?: ALL

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), 0)
        }

        // 見出し行：タイトルと更新ボタン
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("ニュース要約", 22f, Color.WHITE, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(Button(this).apply {
            text = "更新"
            setOnClickListener { refresh() }
        })
        root.addView(header)

        status = text("", 12f, GRAY).apply { setPadding(0, dp(2), 0, dp(10)) }
        root.addView(status)

        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("category", category)
    }

    override fun onResume() {
        super.onResume()
        current = this
        show()
        // 30分以上たっていたら自動で取り直す
        if (!News.refreshing(this) && System.currentTimeMillis() - News.fetchedAt(this) > 30 * 60 * 1000L) refresh()
    }

    override fun onPause() {
        super.onPause()
        if (current === this) current = null
    }

    private fun refresh() {
        NewsWidget.refreshNow(this) // ウィジェットと同じ仕組みで取り直す（終わると notifyUpdated が呼ばれる）
        status.text = "更新中…"
    }

    private fun show() {
        val feed = News.load(this)
        status.text = statusText(feed)

        val items = feed?.items.orEmpty()
        val cats = listOf(ALL) + items.map { it.category }.filter { it.isNotBlank() }.distinct()
        if (category !in cats) category = ALL

        chips.removeAllViews()
        for (c in cats) {
            val n = if (c == ALL) items.size else items.count { it.category == c }
            chips.addView(chip("$c $n", c == category) {
                category = c
                show()
                scroll.scrollTo(0, 0)
            })
        }

        list.removeAllViews()
        val shown = if (category == ALL) items else items.filter { it.category == category }
        if (shown.isEmpty()) {
            list.addView(text(if (feed == null) "まだデータがありません。「更新」を押してください。" else "記事がありません",
                14f, GRAY).apply { setPadding(0, dp(24), 0, 0) })
            return
        }
        val read = News.readSet(this)
        val urls = items.map { it.url }
        for (a in shown) list.addView(card(a, a.url in read, urls))
    }

    private fun statusText(feed: Feed?): String {
        if (News.refreshing(this)) return "更新中…"
        val parts = mutableListOf<String>()
        feed?.generatedAt?.let { g ->
            runCatching { java.time.OffsetDateTime.parse(g).format(java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm")) }
                .getOrNull()?.let { parts.add("要約 $it") }
        }
        val t = News.fetchedAt(this)
        if (t > 0) {
            val fmt = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).apply { timeZone = TimeZone.getTimeZone("Asia/Tokyo") }
            parts.add("確認 " + fmt.format(Date(t)))
        }
        if (News.failed(this)) parts.add("（直近の取得に失敗）")
        return parts.joinToString("　")
    }

    private fun card(a: Article, read: Boolean, urls: List<String>): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xFF171A21.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xFF262A33.toInt())
            }
            alpha = if (read) 0.5f else 1f
            isClickable = true
            setOnClickListener {
                News.markRead(this@MainActivity, a.url, urls)
                alpha = 0.5f
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url)))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this@MainActivity, "ブラウザが見つかりません", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val meta = text("${a.source}・${a.timeLabel}", 11f, catColor(a.category))
        box.addView(meta)
        box.addView(text(a.title, 16f, Color.WHITE, bold = true).apply { setPadding(0, dp(4), 0, dp(6)) })
        for (s in a.summary) {
            box.addView(text("・$s", 13f, 0xFFC9CDD2.toInt()).apply { setPadding(0, dp(1), 0, dp(1)) })
        }
        return box.also {
            it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
    }

    private fun chip(label: String, on: Boolean, click: () -> Unit) = text(label, 13f,
        if (on) Color.WHITE else GRAY, bold = on).apply {
        setPadding(dp(14), dp(7), dp(14), dp(7))
        background = GradientDrawable().apply {
            setColor(if (on) 0xFF2B5C99.toInt() else 0xFF171A21.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), if (on) 0xFF4DA3FF.toInt() else 0xFF262A33.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = dp(8) }
        setOnClickListener { click() }
    }

    private fun catColor(c: String) = when (c) {
        "クラウド" -> 0xFF4DA3FF.toInt()
        "国内IT" -> 0xFF5AD19A.toInt()
        else -> 0xFFE0B354.toInt()
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        setLineSpacing(0f, 1.15f)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    companion object {
        private const val ALL = "すべて"
        private val GRAY = 0xFF9AA0A6.toInt()
        private var current: MainActivity? = null

        /** 裏で更新が終わったら、開いている画面の表示も直す */
        fun notifyUpdated() {
            Handler(Looper.getMainLooper()).post { current?.show() }
        }
    }
}
