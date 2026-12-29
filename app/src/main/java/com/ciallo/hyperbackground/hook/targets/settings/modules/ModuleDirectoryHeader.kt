package com.ciallo.hyperbackground.hook.targets.settings.modules

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Drawable
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.ModuleEntryConfig
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.targets.settings.SettingsHeaderBinding

/** A real OEM Header, placed only when the verified "My device" row is unique. */
internal object ModuleDirectoryHeader {
    const val ID = 0x68424d6f6473L
    const val ICON = 0x7e00b402
    @Volatile private var iconState: Drawable.ConstantState? = null
    fun icon(): Drawable? = iconState?.newDrawable()

    fun currentTitle() = ModuleEntryConfig.title(HookRuntime.preferences().getString(ModuleEntryConfig.LABEL_KEY, null))

    fun insert(activity: Activity, binding: SettingsHeaderBinding, headers: MutableList<Any>) {
        if (!ModuleEntryNative.available() || !HookRuntime.preferences().getBoolean(ModuleEntryConfig.ENABLED, false)) {
            headers.removeAll { binding.id.getLong(it) == ID }
            return
        }
        val title = currentTitle()
        headers.singleOrNull { binding.id.getLong(it) == ID }?.let {
            binding.title.set(it, title)
            return
        }
        ModuleEntryNative.warm(activity)
        val anchor = activity.resources.getIdentifier("my_device", "id", activity.packageName)
        if (anchor == 0) return
        val index = ModuleEntryConfig.uniqueAnchor(headers.map { binding.id.getLong(it) }, anchor.toLong(), ID) ?: return
        if (iconState == null) {
            val resources = activity.packageManager.getResourcesForApplication(BuildConfig.APPLICATION_ID)
            iconState = resources.getDrawable(R.drawable.ic_settings_module_root, null).constantState ?: return
        }
        val header = binding.model.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        binding.id.setLong(header, ID)
        binding.title.set(header, title)
        binding.icon.setInt(header, ICON)
        binding.group.setInt(header, binding.group.getInt(headers[index]))
        // The verified native click hook supplies a fresh in-process nonce and SubSettings intent.
        // A valid native Intent also keeps the Header in the normal row (not separator) type.
        binding.intent.set(header, Intent(Intent.ACTION_MAIN)
            .setComponent(ComponentName(activity.packageName, "com.android.settings.SubSettings"))
            .putExtra(":settings:show_fragment", "com.android.settings.MiuiSettingsPreferenceFragment"))
        headers.add(index + 1, header)
    }
}
