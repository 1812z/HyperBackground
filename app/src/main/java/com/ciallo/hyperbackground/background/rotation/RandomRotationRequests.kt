package com.ciallo.hyperbackground.background.rotation

import android.content.Context
import android.content.Intent
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.config.ConfigManager

/** Validate triggers before scheduling the shared random background rotation. */
internal object RandomRotationRequests {
    fun onBoot(context: Context, intent: Intent, enqueue: (String) -> Unit) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val config = ConfigManager.get(context)
        if (!config.getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)) return
        val mode = config.getInt(BackgroundContract.UI_RANDOM_BG_MODE, BackgroundContract.RANDOM_BG_MODE_MANUAL)
        if (mode != BackgroundContract.RANDOM_BG_MODE_BOOT && mode != BackgroundContract.RANDOM_BG_MODE_BOTH) return
        // 跳过固定槽位：固定的图保留不动，只刷新可刷新的槽位。
        val slots = config.refreshableRandomSlots()
        if (slots.isEmpty()) return

        enqueue("RandomBg-Boot")
    }

    fun onPage(context: Context, intent: Intent, enqueue: (String) -> Unit) {
        if (intent.action != BackgroundContract.ACTION_RANDOM_BG_PAGE_REQUEST) return
        val config = ConfigManager.get(context)
        val token = intent.getStringExtra(BackgroundContract.EXTRA_RANDOM_BG_TOKEN).orEmpty()
        val expectedToken = config.getString(BackgroundContract.UI_RANDOM_BG_PAGE_TOKEN, null)
        if (token.isBlank() || token != expectedToken) return
        if (!config.getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)) return
        if (config.getInt(
                BackgroundContract.UI_RANDOM_BG_MODE,
                BackgroundContract.RANDOM_BG_MODE_MANUAL,
            ) != BackgroundContract.RANDOM_BG_MODE_PAGE
        ) return

        val slot = intent.getStringExtra(BackgroundContract.EXTRA_RANDOM_BG_SLOT).orEmpty()
        if ((slot !in PAGE_SLOTS && !BackgroundContract.isAppSlot(slot)) || slot !in config.refreshableRandomSlots()) return

        enqueue("RandomBg-Page")
    }

    private val PAGE_SLOTS = setOf(
        BackgroundContract.HOME,
        BackgroundContract.DEVICE,
        BackgroundContract.GLOBAL,
        BackgroundContract.CONTACTS,
        BackgroundContract.MMS,
        BackgroundContract.MMS_CHAT,
    )
}