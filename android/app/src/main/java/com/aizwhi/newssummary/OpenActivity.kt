package com.aizwhi.newssummary

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/** ウィジェットの記事タップ用：既読にしてからブラウザで開き、すぐ閉じる（画面は出ない） */
class OpenActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        if (!url.isNullOrBlank()) {
            val keep = News.load(this)?.items.orEmpty().map { it.url }
            News.markRead(this, url, keep)
            NewsWidget.notifyList(this)
            MainActivity.notifyUpdated()
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, "ブラウザが見つかりません", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_URL = "url"
    }
}
