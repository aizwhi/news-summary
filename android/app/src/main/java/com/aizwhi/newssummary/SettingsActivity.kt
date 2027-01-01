package com.aizwhi.newssummary

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/** 設定画面：表示するカテゴリ・表示期間・既読の扱い。変更はアプリとウィジェットにすぐ反映 */
class SettingsActivity : Activity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        root.addView(text("設定", 22f, Color.WHITE, bold = true))
        root.addView(text("アプリの一覧とホーム画面のウィジェットの両方に反映されます。", 12f, GRAY)
            .apply { setPadding(0, dp(4), 0, dp(8)) })

        // 表示期間
        root.addView(section("表示する期間"))
        root.addView(text("何時間前までのニュースを表示するか", 12f, GRAY))
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val nowH = News.windowHours(this)
        News.WINDOWS.forEachIndexed { i, (h, label) ->
            group.addView(RadioButton(this).apply {
                id = 100 + i
                text = "${label}前まで"
                textSize = 15f
                setTextColor(Color.WHITE)
                buttonTintList = ColorStateList.valueOf(ACCENT)
                isChecked = h == nowH
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            News.WINDOWS.getOrNull(checkedId - 100)?.let { News.setWindowHours(this, it.first); changed() }
        }
        root.addView(group)

        // カテゴリ
        root.addView(section("表示するカテゴリとサイト"))
        root.addView(text("カテゴリごと、またはサイトごとにオン・オフできます。", 12f, GRAY))
        val all = News.load(this)
        val cats = News.allCategories(all).ifEmpty { listOf("国内IT", "キャリア", "ネットワーク", "AI", "Windows", "開発", "クラウド", "セキュリティ", "脆弱性", "ガジェット", "車", "経済", "株式") }
        val hidden = News.hiddenCats(this)
        val hiddenSites = News.hiddenSites(this)
        val sources = all?.sources.orEmpty()
        for (c in cats) {
            val siteBoxes = mutableListOf<CheckBox>()
            root.addView(CheckBox(this).apply {
                text = c
                textSize = 15f
                setTextColor(News.catColor(c))
                buttonTintList = ColorStateList.valueOf(News.catColor(c))
                isChecked = c !in hidden
                setOnCheckedChangeListener { _, on ->
                    News.setCatHidden(this@SettingsActivity, c, !on)
                    siteBoxes.forEach { it.isEnabled = on; it.alpha = if (on) 1f else 0.4f }
                    changed()
                }
            })
            // そのカテゴリのサイト（カテゴリがオフのときは薄く表示して触れない）
            for (s in sources.filter { it.category == c }) {
                val box = CheckBox(this).apply {
                    text = s.name
                    textSize = 13f
                    setTextColor(0xFFC9CDD2.toInt())
                    buttonTintList = ColorStateList.valueOf(News.siteColor(sources, s.name))
                    isChecked = s.name !in hiddenSites
                    isEnabled = c !in hidden
                    alpha = if (c in hidden) 0.4f else 1f
                    setOnCheckedChangeListener { _, on ->
                        News.setSiteHidden(this@SettingsActivity, s.name, !on)
                        changed()
                    }
                }
                siteBoxes.add(box)
                root.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = dp(28) })
            }
        }

        // 車のニュースの絞り込み
        root.addView(section("車のニュースの絞り込み"))
        root.addView(text("選んだメーカーや入力した車種を含む記事だけを表示します。何も選ばなければすべて表示。", 12f, GRAY))
        val chosen = News.carMakers(this)
        News.MAKERS.map { it.first }.chunked(3).forEach { rowMakers ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (m in rowMakers) {
                row.addView(CheckBox(this).apply {
                    text = m
                    textSize = 14f
                    setTextColor(Color.WHITE)
                    buttonTintList = ColorStateList.valueOf(News.catColor(News.CAR))
                    isChecked = m in chosen
                    setOnCheckedChangeListener { _, on ->
                        News.setCarMaker(this@SettingsActivity, m, on)
                        changed()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(3 - rowMakers.size) { row.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            root.addView(row)
        }
        root.addView(text("車種・キーワード（「、」区切り）", 12f, GRAY).apply { setPadding(0, dp(8), 0, 0) })
        val input = EditText(this).apply {
            setText(News.carKeywords(this@SettingsActivity))
            hint = "例：ヴォクシー、ノア、プリウス"
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF6B7078.toInt())
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> saveCar(); false }
        }
        carInput = input
        root.addView(input)

        // 既読
        root.addView(section("既読の記事"))
        root.addView(CheckBox(this).apply {
            text = "開いた記事は一覧に表示しない"
            textSize = 15f
            setTextColor(Color.WHITE)
            buttonTintList = ColorStateList.valueOf(ACCENT)
            isChecked = News.hideRead(this@SettingsActivity)
            setOnCheckedChangeListener { _, on ->
                News.setHideRead(this@SettingsActivity, on)
                changed()
            }
        })

        root.addView(Button(this).apply {
            text = "記事一覧を開く"
            setOnClickListener {
                startActivity(Intent(this@SettingsActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(24) })

        // このアプリについて
        root.addView(section("このアプリについて"))
        @Suppress("DEPRECATION")
        val pi = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        val build = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        root.addView(text("バージョン ${pi.versionName}（ビルド${build}）", 15f, Color.WHITE))
        root.addView(Button(this).apply {
            text = "新しい版を入手する"
            setOnClickListener {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(RELEASES_URL))) }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })
        root.addView(text("データと通信", 13f, Color.WHITE, bold = true).apply { setPadding(0, dp(12), 0, dp(2)) })
        root.addView(text(
            "・通信するのは、要約済みのニュース（GitHub上の news.json）を読み込むときだけです。3時間ごとと、更新ボタンを押したときに読み込みます。\n" +
            "・このアプリから送る個人のデータはありません。既読や設定は端末の中だけに保存します。\n" +
            "・ニュースは1日4回（2時・8時・14時・20時台）に集めて要約します。要約はAIによるもので、誤りがあることがあります。詳しくは元記事を確かめてください。",
            12f, GRAY).apply { setLineSpacing(0f, 1.2f) })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private var carInput: EditText? = null

    /** 車種の入力は、確定したときと画面を離れるときに保存する */
    private fun saveCar() {
        val t = carInput?.text?.toString()?.trim() ?: return
        if (t != News.carKeywords(this)) {
            News.setCarKeywords(this, t)
            changed()
        }
    }

    override fun onPause() {
        super.onPause()
        saveCar()
    }

    /** 設定が変わったらウィジェットと一覧を描き直す */
    private fun changed() {
        NewsWidget.render(this)
        MainActivity.notifyUpdated()
    }

    private fun section(s: String) = text(s, 16f, Color.WHITE, bold = true).apply { setPadding(0, dp(20), 0, dp(4)) }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    companion object {
        private val GRAY = 0xFF9AA0A6.toInt()
        private val ACCENT = 0xFF4DA3FF.toInt()
        private const val RELEASES_URL = "https://github.com/aizwhi/news-summary/releases/latest"
    }
}
