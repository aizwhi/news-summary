package com.aizwhi.newssummary

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** ウィジェットのカテゴリ選び：一覧から1つ選ぶと、そのウィジェットの表示が切り替わる */
class CategoryPickActivity : Activity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        val feed = News.loadVisible(this)
        val items = feed?.items.orEmpty()
        val now = News.widgetCat(this, id)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(16), dp(8), dp(12))
            setBackgroundColor(0xFF171A21.toInt())
        }
        list.addView(TextView(this).apply {
            text = "表示するカテゴリ"
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), 0, dp(12), dp(10))
        })
        for (c in News.categories(feed)) {
            val n = if (c == News.ALL) items.size else items.count { it.category == c }
            val color = if (c == News.ALL) Color.WHITE else News.catColor(c)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                if (c == now) background = GradientDrawable().apply {
                    setColor(0xFF2B5C99.toInt()); cornerRadius = dp(10).toFloat()
                }
                contentDescription = "$c ${n}件"
                setOnClickListener {
                    News.setWidgetCat(this@CategoryPickActivity, id, c)
                    NewsWidget.render(this@CategoryPickActivity)
                    finish()
                }
            }
            row.addView(android.view.View(this).apply {
                background = GradientDrawable().apply { setColor(color); cornerRadius = dp(5).toFloat() }
            }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) })
            row.addView(TextView(this).apply {
                text = c
                textSize = 16f
                setTextColor(Color.WHITE)
                if (c == now) typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "${n}件"
                textSize = 13f
                setTextColor(0xFF9AA0A6.toInt())
            })
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(ScrollView(this).apply { addView(list) })
        window?.setLayout((resources.displayMetrics.widthPixels * 0.86).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
