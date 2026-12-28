package com.ciallo.hyperbackground.ui.features.random

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.draw.rotate
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.rotation.LocalRandomBackgroundStore
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher
import com.ciallo.hyperbackground.ui.MainActivity
import top.yukonga.miuix.kmp.icon.symbol.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun fetchAll(activity: MainActivity, onDone: () -> Unit) {
    // 只刷新未固定的槽位，固定槽位保留现有 random 图不动。
    val slots = activity.config.refreshableRandomSlots()
    if (slots.isEmpty()) {
        android.widget.Toast.makeText(activity, R.string.random_no_refreshable, android.widget.Toast.LENGTH_SHORT).show()
        onDone()
        return
    }
    if (activity.config.getInt(
            BackgroundContract.UI_RANDOM_BG_SOURCE,
            BackgroundContract.RANDOM_BG_SOURCE_API,
        ) == BackgroundContract.RANDOM_BG_SOURCE_LOCAL &&
        LocalRandomBackgroundStore.imageCount(activity) == 0
    ) {
        android.widget.Toast.makeText(activity, R.string.random_local_empty, android.widget.Toast.LENGTH_SHORT).show()
        onDone()
        return
    }
    val total = slots.size
    val context = activity.applicationContext
    activity.lifecycleScope.launch {
        val failed = withContext(Dispatchers.IO) {
            if (RandomBackgroundFetcher.rotate(context, manual = true) == null) 0 else total
        }
        onDone()
        // UI background is refreshed immediately. Other slots take effect on reopening their pages.
        activity.refreshUi()
        val msg = if (failed == 0) {
            activity.getString(R.string.random_fetch_done)
        } else {
            activity.getString(R.string.random_fetch_failed, failed, total)
        }
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
