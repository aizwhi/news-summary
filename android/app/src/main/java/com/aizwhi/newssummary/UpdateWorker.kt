package com.aizwhi.newssummary

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** news.json を取り直して、ウィジェットとアプリの表示を更新する */
class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        try {
            News.download(ctx)
        } finally {
            News.setRefreshing(ctx, false)
            NewsWidget.render(ctx)
            MainActivity.notifyUpdated()
        }
        return Result.success()
    }
}
