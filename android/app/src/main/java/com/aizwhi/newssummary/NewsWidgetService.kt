package com.aizwhi.newssummary

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService

/** ウィジェットの記事一覧（スクロールするリスト）の中身を作る */
class NewsWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return Factory(applicationContext, id)
    }

    private class Factory(private val ctx: Context, private val id: Int) : RemoteViewsService.RemoteViewsFactory {
        private var items: List<Article> = emptyList()
        private var sources: List<Source> = emptyList()
        private var read: Set<String> = emptySet()

        override fun onCreate() {}
        override fun onDestroy() {}

        override fun onDataSetChanged() {
            val feed = News.loadVisible(ctx)
            val cat = News.widgetCat(ctx, id)
            val all = feed?.items.orEmpty()
            items = if (cat == News.ALL || all.none { it.category == cat }) all else all.filter { it.category == cat }
            sources = feed?.sources.orEmpty()
            read = News.readSet(ctx)
        }

        override fun getCount() = items.size

        override fun getViewAt(position: Int): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_item)
            val a = items.getOrNull(position) ?: return v
            val isRead = a.url in read
            val color = News.siteColor(sources, a.source)

            v.setInt(R.id.iBar, "setColorFilter", color)
            v.setTextViewText(R.id.iSrc, a.source)
            v.setTextColor(R.id.iSrc, color)
            v.setTextViewText(R.id.iTime, a.timeLabel + if (isRead) "　既読" else "")
            v.setTextViewText(R.id.iTitle, a.title)
            v.setTextColor(R.id.iTitle, if (isRead) 0xFF7E848B.toInt() else 0xFFFFFFFF.toInt())
            v.setTextViewText(R.id.iSum, a.summary.take(2).joinToString("\n") { "・$it" })
            v.setTextColor(R.id.iSum, if (isRead) 0xFF6B7078.toInt() else 0xFFB4B9BF.toInt())

            v.setOnClickFillInIntent(R.id.iRoot, Intent().putExtra(OpenActivity.EXTRA_URL, a.url))
            return v
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = items.getOrNull(position)?.url?.hashCode()?.toLong() ?: position.toLong()
        override fun hasStableIds() = true
    }
}
