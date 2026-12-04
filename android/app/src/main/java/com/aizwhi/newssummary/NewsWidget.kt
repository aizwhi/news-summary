package com.aizwhi.newssummary

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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

/**
 * ホーム画面ウィジェット：記事をスクロールできる一覧で表示する。
 * 見出し行のカテゴリをタップで切り替え、記事をタップで元記事を開く（既読になる）。
 */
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
        when (intent.action) {
            ACTION_REFRESH -> refreshNow(ctx)
            ACTION_NEXT_CAT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val cats = News.categories(News.loadVisible(ctx))
                    val now = cats.indexOf(News.widgetCat(ctx, id)).coerceAtLeast(0)
                    News.setWidgetCat(ctx, id, cats[(now + 1) % cats.size])
                    render(ctx)
                }
            }
            else -> super.onReceive(ctx, intent)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.aizwhi.newssummary.REFRESH"
        const val ACTION_NEXT_CAT = "com.aizwhi.newssummary.NEXT_CAT"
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

        /** 一覧の中身（既読など）だけ描き直す */
        fun notifyList(ctx: Context) {
            val all = ids(ctx)
            if (all.isNotEmpty()) {
                @Suppress("DEPRECATION")
                AppWidgetManager.getInstance(ctx).notifyAppWidgetViewDataChanged(all, R.id.wList)
            }
        }

        fun render(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val all = ids(ctx)
            if (all.isEmpty()) return
            val feed = News.loadVisible(ctx)
            for (id in all) {
                runCatching { mgr.updateAppWidget(id, build(ctx, id, feed)) }
            }
            notifyList(ctx)
        }

        @Suppress("DEPRECATION")
        private fun build(ctx: Context, id: Int, feed: Feed?): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.wStatus, News.windowLabel(ctx) + "・" + status(ctx))

            // カテゴリ（タップで次へ）。無くなったカテゴリは「すべて」に戻す
            val cats = News.categories(feed)
            var cat = News.widgetCat(ctx, id)
            if (cat !in cats) cat = News.ALL
            val n = feed?.items.orEmpty().count { cat == News.ALL || it.category == cat }
            v.setTextViewText(R.id.wCat, "$cat ${n}件 ▸")
            v.setTextColor(R.id.wCat, if (cat == News.ALL) 0xFFFFFFFF.toInt() else News.catColor(cat))

            // 記事一覧（スクロール可）。ウィジェットごとに別の一覧として扱わせるため data に id を入れる
            val svc = Intent(ctx, NewsWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            svc.data = Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME))
            v.setRemoteAdapter(R.id.wList, svc)
            v.setEmptyView(R.id.wList, R.id.wEmpty)
            v.setTextViewText(R.id.wEmpty, when {
                News.refreshing(ctx) -> "読み込み中…"
                feed == null -> "右上の更新ボタンで取得します"
                else -> "表示期間（${News.windowLabel(ctx)}）の記事がありません\n⚙ で期間やカテゴリを変えられます"
            })

            // 記事タップ：OpenActivity が既読にしてからブラウザで開く
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val template = PendingIntent.getActivity(
                ctx, 10, Intent(ctx, OpenActivity::class.java),
                mutable or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setPendingIntentTemplate(R.id.wList, template)

            val next = PendingIntent.getBroadcast(
                ctx, 1000 + id,
                Intent(ctx, NewsWidget::class.java).setAction(ACTION_NEXT_CAT)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val refresh = PendingIntent.getBroadcast(
                ctx, 1, Intent(ctx, NewsWidget::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val app = PendingIntent.getActivity(
                ctx, 2, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.wCat, next)
            v.setOnClickPendingIntent(R.id.wRefresh, refresh)
            v.setOnClickPendingIntent(R.id.wTitle, app)
            val settings = PendingIntent.getActivity(
                ctx, 3, Intent(ctx, SettingsActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.wSettings, settings)
            v.setOnClickPendingIntent(R.id.wStatus, app)
            v.setOnClickPendingIntent(R.id.wEmpty, refresh)
            return v
        }

        private fun status(ctx: Context): String {
            if (News.refreshing(ctx)) return "更新中…"
            val t = News.fetchedAt(ctx)
            if (t == 0L) return if (News.failed(ctx)) "取得失敗" else "未取得"
            val fmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = TimeZone.getTimeZone("Asia/Tokyo") }
            return fmt.format(Date(t)) + if (News.failed(ctx)) " 失敗" else ""
        }
    }
}
