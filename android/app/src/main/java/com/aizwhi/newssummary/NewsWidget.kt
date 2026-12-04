package com.aizwhi.newssummary

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** ホーム画面ウィジェット：最新ニュースの見出しと要約1行目。タップで記事を開く */
class NewsWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(ctx)
        schedulePeriodic(ctx, ExistingPeriodicWorkPolicy.KEEP)
        refreshNow(ctx)
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, opts: Bundle) {
        render(ctx)
    }

    override fun onEnabled(ctx: Context) {
        schedulePeriodic(ctx, ExistingPeriodicWorkPolicy.UPDATE)
    }

    override fun onDisabled(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            refreshNow(ctx)
            return
        }
        super.onReceive(ctx, intent)
    }

    companion object {
        const val ACTION_REFRESH = "com.aizwhi.newssummary.REFRESH"
        private const val PERIODIC = "news-periodic"
        private const val ONCE = "news-once"

        fun ids(ctx: Context): IntArray =
            AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, NewsWidget::class.java))

        /** 要約は1日1回作られるので、3時間ごとの確認で十分 */
        fun schedulePeriodic(ctx: Context, policy: ExistingPeriodicWorkPolicy) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, policy, req)
        }

        fun refreshNow(ctx: Context) {
            News.setRefreshing(ctx, true)
            render(ctx)
            val req = OneTimeWorkRequestBuilder<UpdateWorker>().build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, req)
        }

        fun render(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val all = ids(ctx)
            if (all.isEmpty()) return
            val feed = News.load(ctx)
            for (id in all) {
                runCatching { mgr.updateAppWidget(id, build(ctx, mgr.getAppWidgetOptions(id), feed)) }
            }
        }

        private fun build(ctx: Context, opts: Bundle, feed: Feed?): RemoteViews {
            var h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            if (h <= 0) h = 180
            // 1行あたり約38dp（見出し＋要約1行）。高さに合わせて件数を決める
            val rows = ((h - 34) / 38).coerceIn(1, 8)

            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.wStatus, status(ctx, feed))
            v.removeAllViews(R.id.wRows)

            val items = feed?.items.orEmpty()
            if (items.isEmpty()) {
                val row = RemoteViews(ctx.packageName, R.layout.widget_row)
                row.setTextViewText(R.id.rTitle, if (News.refreshing(ctx)) "読み込み中…" else "まだデータがありません")
                row.setTextViewText(R.id.rSub, "右上の更新ボタンで取得します")
                v.addView(R.id.wRows, row)
            }
            items.take(rows).forEachIndexed { i, a ->
                val row = RemoteViews(ctx.packageName, R.layout.widget_row)
                row.setTextViewText(R.id.rTitle, a.title)
                val sub = a.summary.firstOrNull()
                if (sub == null) {
                    row.setViewVisibility(R.id.rSub, View.GONE)
                } else {
                    row.setTextViewText(R.id.rSub, a.source + "｜" + sub)
                }
                val open = PendingIntent.getActivity(
                    ctx, 100 + i, Intent(Intent.ACTION_VIEW, Uri.parse(a.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                row.setOnClickPendingIntent(R.id.rRoot, open)
                v.addView(R.id.wRows, row)
            }

            val refresh = PendingIntent.getBroadcast(
                ctx, 1, Intent(ctx, NewsWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val app = PendingIntent.getActivity(
                ctx, 2, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.wRefresh, refresh)
            v.setOnClickPendingIntent(R.id.wHeader, app)
            v.setOnClickPendingIntent(R.id.wRoot, app)
            return v
        }

        private fun status(ctx: Context, feed: Feed?): String {
            if (News.refreshing(ctx)) return "更新中…"
            if (News.failed(ctx) && feed == null) return "取得失敗"
            val t = News.fetchedAt(ctx)
            if (t == 0L) return ""
            val fmt = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).apply { timeZone = TimeZone.getTimeZone("Asia/Tokyo") }
            return fmt.format(Date(t)) + if (News.failed(ctx)) " 取得失敗" else " 確認"
        }
    }
}
