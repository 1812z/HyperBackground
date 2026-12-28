package com.ciallo.hyperbackground.background.config

import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import java.io.File
import java.io.FileOutputStream

/** File and preference transport. The caller owns the ConfigManager transaction lock. */
internal object RemoteBackgroundSync {
    fun syncAll(
        preferences: SharedPreferences,
        backgroundsDir: File,
        service: XposedService,
        backgroundFile: (String) -> File,
    ) {
        fun randomBackgroundFile(slot: String) = File(backgroundsDir, "$slot.random.bin")
        val mediaSlots = listOf(
            BackgroundContract.HOME, BackgroundContract.DEVICE, BackgroundContract.GLOBAL,
            BackgroundContract.CONTACTS, BackgroundContract.CONTACTS_DIALPAD,
            BackgroundContract.MMS, BackgroundContract.MMS_CHAT,
        ) +
            BackgroundContract.sharedSlots + buildSet {
                // Random-only app slots must not be misread as package names ending in ".random".
                backgroundsDir.listFiles().orEmpty().forEach { file ->
                    val slot = when {
                        file.name.endsWith(".random.bin") -> file.name.removeSuffix(".random.bin")
                        file.name.endsWith(".bin") -> file.name.removeSuffix(".bin")
                        else -> return@forEach
                    }
                    if (BackgroundContract.isAppSlot(slot)) add(slot)
                }
                // Also retain explicitly configured apps, including genuine package names ending in ".random".
                preferences.all.keys.forEach { key ->
                    val slot = when {
                        key.startsWith(BackgroundContract.SIZE_PREFIX) -> key.removePrefix(BackgroundContract.SIZE_PREFIX)
                        key.startsWith(BackgroundContract.RANDOM_SIZE_PREFIX) -> key.removePrefix(BackgroundContract.RANDOM_SIZE_PREFIX)
                        else -> return@forEach
                    }
                    if (BackgroundContract.isAppSlot(slot)) add(slot)
                }
            }
        val metadata = preferences.edit()
        mediaSlots.forEach { slot ->
            val file = backgroundFile(slot)
            if (file.isFile) {
                metadata.putLong(BackgroundContract.SIZE_PREFIX + slot, file.length())
                metadata.putLong(BackgroundContract.MODIFIED_PREFIX + slot, file.lastModified())
            } else {
                metadata.remove(BackgroundContract.SIZE_PREFIX + slot)
                metadata.remove(BackgroundContract.MODIFIED_PREFIX + slot)
            }
            // random 文件元数据同样校正，保证 hook 侧读到的 size/modified 与落盘文件一致。
            val randomFile = randomBackgroundFile(slot)
            if (randomFile.isFile) {
                metadata.putLong(BackgroundContract.RANDOM_SIZE_PREFIX + slot, randomFile.length())
                metadata.putLong(BackgroundContract.RANDOM_MODIFIED_PREFIX + slot, randomFile.lastModified())
            } else {
                metadata.remove(BackgroundContract.RANDOM_SIZE_PREFIX + slot)
                metadata.remove(BackgroundContract.RANDOM_MODIFIED_PREFIX + slot)
            }
        }
        metadata.commit()
        val remote = service.getRemotePreferences(BackgroundContract.PREFS)
        val previous = remote.all
        mediaSlots.forEach { slot ->
            for (random in listOf(false, true)) {
                val file = if (random) randomBackgroundFile(slot) else backgroundFile(slot)
                val size = (if (random) BackgroundContract.RANDOM_SIZE_PREFIX else BackgroundContract.SIZE_PREFIX) + slot
                val modified = (if (random) BackgroundContract.RANDOM_MODIFIED_PREFIX else BackgroundContract.MODIFIED_PREFIX) + slot
                val pendingAdoption = !random && preferences.getBoolean(LegacySettingsMedia.pendingKey(slot), false)
                if (!pendingAdoption && file.isFile && previous[size] == file.length() && previous[modified] == file.lastModified()) continue
                if (!file.isFile && size !in previous) continue
                syncMedia(BackgroundContract.remoteMediaName(slot, random), file.takeIf(File::isFile), service)
                if (pendingAdoption) preferences.edit().remove(LegacySettingsMedia.pendingKey(slot)).apply()
            }
        }
        copyPreferences(preferences, remote)
    }

    fun syncMedia(name: String, source: File?, service: XposedService?) {
        service ?: return
        if (source == null || !source.isFile) {
            service.deleteRemoteFile(name)
            return
        }
        service.openRemoteFile(name).use { descriptor ->
            FileOutputStream(descriptor.fileDescriptor).use { output ->
                output.channel.truncate(0)
                output.channel.position(0)
                source.inputStream().use { it.copyTo(output) }
                output.fd.sync()
            }
        }
    }

    fun copyPreferences(source: SharedPreferences, target: SharedPreferences) {
        val values = source.all
        val previous = target.all
        val editor = target.edit()
        (previous.keys - values.keys).forEach { editor.remove(it) }
        values.forEach { (key, value) ->
            if (previous[key] != value) editor.putValue(key, value)
        }
        editor.commit()
    }

}

internal fun SharedPreferences.Editor.putValue(key: String, value: Any?) {
    when (value) {
        is String -> putString(key, value)
        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toMutableSet())
        is Int -> putInt(key, value)
        is Long -> putLong(key, value)
        is Float -> putFloat(key, value)
        is Boolean -> putBoolean(key, value)
    }
}
