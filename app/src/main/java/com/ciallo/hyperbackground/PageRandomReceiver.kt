package com.ciallo.hyperbackground

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher
import com.ciallo.hyperbackground.background.rotation.RandomRotationRequests

/** Stable Android component name retained for installed modules and previously loaded hooks. */
class PageRandomReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RandomRotationRequests.onPage(context, intent) { threadName, owner ->
            val pending = goAsync()
            Thread({
                try {
                    RandomBackgroundFetcher.rotateOnPage(context.applicationContext, owner)
                } finally {
                    pending.finish()
                }
            }, threadName).start()
        }
    }
}