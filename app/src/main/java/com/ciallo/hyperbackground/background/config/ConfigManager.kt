package com.ciallo.hyperbackground.background.config

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.ciallo.hyperbackground.background.media.AtomicMediaWriter
import com.ciallo.hyperbackground.HyperBackgroundApp
import io.github.libxposed.service.XposedService
import java.io.File
import java.util.UUID
import kotlin.collections.minus

/** Central local storage that mirrors hook-facing state through libxposed. */
class ConfigManager private constructor(private val context: Context) : SharedPreferences {
    private val preferences = context.getSharedPreferences(BackgroundContract.PREFS, Context.MODE_PRIVATE)

    private val mirror = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val queued = java.util.concurrent.atomic.AtomicBoolean()

    init {
        if (!preferences.getBoolean("merged_preferences_v1", false)) {
            val editor = preferences.edit()
            missingLegacyPreferences(
                preferences.all.keys,
                context.getSharedPreferences("settings_appearance", Context.MODE_PRIVATE).all,
                context.getSharedPreferences("device_profile", Context.MODE_PRIVATE).all,
            ).forEach { (key, value) -> editor.putValue(key, value) }
            editor.putBoolean("merged_preferences_v1", true).commit()
        }
        // 拨号盘槽位已从随机背景中移除（整屏宽度渲染基准与其它槽位不同，随机图无法正确居中）。
        // 清理历史数据，避免 hook 侧仍按旧配置对拨号盘生效而 UI 已无法关闭。
        LegacySettingsMedia.adopt(context, preferences, backgroundsDir)
        if (!preferences.getBoolean(BackgroundSources.MIGRATED, false)) {
            migrateRemoveDialpadFromRandom()
            val manual = backgroundsDir.listFiles().orEmpty().asSequence()
                .filter { it.isFile && it.name.endsWith(".bin") && !it.name.endsWith(".random.bin") }
                .map { it.name.removeSuffix(".bin") }.toMutableSet()
            if (uiBackgroundFile.isFile) manual += BackgroundContract.RANDOM_SLOT_UI
            BackgroundSources.migrate(preferences, manual)
        }
        ensurePageRandomToken()
    }

    private fun ensurePageRandomToken() {
        if (!getString(BackgroundContract.UI_RANDOM_BG_PAGE_TOKEN, null).isNullOrBlank()) return
        edit()
            .putString(BackgroundContract.UI_RANDOM_BG_PAGE_TOKEN, UUID.randomUUID().toString())
            .commit()
    }

    private fun migrateRemoveDialpadFromRandom() {
        val slots = getStringSet(BackgroundContract.UI_RANDOM_BG_SLOTS, mutableSetOf()) ?: mutableSetOf()
        if (BackgroundContract.CONTACTS_DIALPAD in slots) {
            edit().putStringSet(
                BackgroundContract.UI_RANDOM_BG_SLOTS,
                (slots - BackgroundContract.CONTACTS_DIALPAD).toMutableSet(),
            ).apply()
        }
        val pinned = getStringSet(BackgroundContract.UI_RANDOM_BG_PINNED, mutableSetOf()) ?: mutableSetOf()
        if (BackgroundContract.CONTACTS_DIALPAD in pinned) {
            edit().putStringSet(
                BackgroundContract.UI_RANDOM_BG_PINNED,
                (pinned - BackgroundContract.CONTACTS_DIALPAD).toMutableSet(),
            ).apply()
        }
    }

    val backgroundsDir: File
        get() = File(context.filesDir, "backgrounds").apply { mkdirs() }

    val uiBackgroundFile: File
        get() = File(context.filesDir, "ui_background.bin")

    // 随机背景独立文件：与用户手动背景（<slot>.bin / ui_background.bin）隔离，开关切换互不覆盖。
    val uiRandomBackgroundFile: File
        get() = File(context.filesDir, "ui_background.random.bin")

    private fun canonicalFile(slot: String) = File(backgroundsDir, "$slot.bin")

    fun backgroundFile(slot: String): File = LegacySettingsMedia.readFile(context, preferences, canonicalFile(slot), slot)

    fun randomBackgroundFile(slot: String): File = File(backgroundsDir, "$slot.random.bin")

    private fun sharedSlot(slot: String): String? =
        getString(BackgroundContract.GENERATION, null)?.takeIf {
            it in BackgroundContract.sharedSlots &&
                getStringSet(BackgroundContract.PARTICIPANTS, null)?.contains(slot) == true
        }

    fun backgroundMime(slot: String): String =
        getString(BackgroundContract.MIME_PREFIX + slot, "application/octet-stream")
            ?: "application/octet-stream"

    fun backgroundSource(slot: String) = BackgroundSources.read(preferences, slot)
    fun effectiveBackgroundSource(slot: String) = BackgroundSources.resolve(preferences, slot).mode

    @Synchronized
    fun setBackgroundSource(slot: String, mode: BackgroundSourceMode) {
        require(BackgroundSources.valid(slot))
        require(mode != BackgroundSourceMode.INHERIT ||
            (slot != BackgroundContract.GLOBAL && slot != BackgroundContract.RANDOM_SLOT_UI))
        if (backgroundSource(slot) == mode) return
        edit().putString(BackgroundSources.key(slot), mode.name).remove(BackgroundSources.pinKey(slot)).apply()
        onBackgroundScopeChanged()
    }

    /** Called only after the shared rotation gate has reserved a page request.
     * This bookkeeping is local to the module process; hooked applications never set it. */
    internal fun recordPageRandomAttempt(now: Long): Boolean =
        preferences.edit().putLong(BackgroundContract.UI_RANDOM_BG_PAGE_LAST_ATTEMPT, now).commit()

    fun onBackgroundScopeChanged() {
        HyperBackgroundApp.updateBootReceiverState(context)
        if (refreshableRandomSlots().isNotEmpty() && BackgroundSources.generation(preferences) == null) {
            com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher.ensureCached(context)
        }
    }

    private fun choiceFile(slot: String): File {
        val choice = BackgroundSources.resolve(preferences, slot)
        return when (choice.mode) {
            BackgroundSourceMode.RANDOM -> {
                val media = BackgroundSources.randomMedia(preferences, choice.owner)
                if (media == BackgroundContract.RANDOM_SLOT_UI) uiRandomBackgroundFile else randomBackgroundFile(media)
            }
            BackgroundSourceMode.CUSTOM ->
                if (choice.owner == BackgroundContract.RANDOM_SLOT_UI) uiBackgroundFile else backgroundFile(choice.owner)
            // A directory is not a media file. Existing callers check isFile before loading.
            else -> backgroundsDir
        }
    }

    fun currentBackgroundFile(slot: String): File = choiceFile(slot)
    fun currentUiBackgroundFile(): File = choiceFile(BackgroundContract.RANDOM_SLOT_UI)

    fun currentBackgroundMime(slot: String): String {
        val choice = BackgroundSources.resolve(preferences, slot)
        if (choice.mode == BackgroundSourceMode.RANDOM) {
            val media = BackgroundSources.randomMedia(preferences, choice.owner)
            val key = if (media == BackgroundContract.RANDOM_SLOT_UI) BackgroundContract.UI_RANDOM_BG_UI_MIME
                else BackgroundContract.RANDOM_MIME_PREFIX + media
            return getString(key, null) ?: "image/jpeg"
        }
        return if (choice.owner == BackgroundContract.RANDOM_SLOT_UI) getString(BackgroundContract.UI_BG_MIME, null) ?: "image/*"
            else backgroundMime(choice.owner)
    }

    fun currentUiBackgroundMime(): String = currentBackgroundMime(BackgroundContract.RANDOM_SLOT_UI)
    fun refreshableRandomSlots(): Set<String> = BackgroundSources.consumers(preferences)
    private fun pinnedRandomSlots(): Set<String> = BackgroundSources.candidates(preferences)
        .filterTo(mutableSetOf()) { BackgroundSources.frozen(preferences, it) }

    fun backgroundOpacity(slot: String): Int =
        getInt(BackgroundContract.OPACITY_PREFIX + slot, 100).coerceIn(0, 100)

    fun backgroundBlurEnabled(slot: String): Boolean =
        getBoolean(BackgroundContract.BLUR_ENABLED_PREFIX + slot, false)

    fun backgroundBlurRadius(slot: String): Int =
        getInt(BackgroundContract.BLUR_RADIUS_PREFIX + slot, 20).coerceIn(0, 80)

    @Synchronized
    fun saveBackground(slot: String, uri: Uri, mime: String) {
        val file = canonicalFile(slot)
        copyMedia(file, uri)
        syncMedia(BackgroundContract.remoteMediaName(slot), file)
        edit().remove(LegacySettingsMedia.aliasKey(slot)).remove(LegacySettingsMedia.pendingKey(slot))
            .putString(BackgroundContract.MIME_PREFIX + slot, mime)
            .putLong(BackgroundContract.SIZE_PREFIX + slot, file.length())
            .putLong(BackgroundContract.MODIFIED_PREFIX + slot, file.lastModified())
            .apply()
    }

    @Synchronized
    fun saveUiBackground(uri: Uri, mime: String) {
        copyMedia(uiBackgroundFile, uri)
        edit().putString(BackgroundContract.UI_BG_MIME, mime).apply()
    }

    @Synchronized
    fun clearBackground(slot: String): Boolean {
        val file = canonicalFile(slot)
        if (file.exists() && !file.delete()) return false
        syncMedia(BackgroundContract.remoteMediaName(slot), null)
        edit().remove(LegacySettingsMedia.aliasKey(slot)).remove(LegacySettingsMedia.pendingKey(slot))
            .remove(BackgroundContract.MIME_PREFIX + slot)
            .remove(BackgroundContract.SIZE_PREFIX + slot)
            .remove(BackgroundContract.MODIFIED_PREFIX + slot)
            .apply()
        return true
    }

    @Synchronized
    fun clearUiBackground(): Boolean {
        if (uiBackgroundFile.exists() && !uiBackgroundFile.delete()) return false
        edit().remove(BackgroundContract.UI_BG_MIME).apply()
        return true
    }

    /**
     * 把 API 下载好的随机图（[source] 临时文件）落盘为指定槽位的 random 背景。
     * 系统槽位写入 backgrounds/<slot>.random.bin 并同步到 libxposed remote（background_<slot>.random.bin）；
     * UI 槽位（[BackgroundContract.RANDOM_SLOT_UI]）写入 ui_background.random.bin，仅模块进程内使用。
     * 不触碰用户手动背景文件。
     */
    @Synchronized
    fun importRandomBackground(slot: String, source: File, mime: String) {
        if (slot == BackgroundContract.SHARED) {
            val targets = refreshableRandomSlots()
            if (targets.isEmpty()) return
            val old = getString(BackgroundContract.GENERATION, null)
            // Freeze the previous image only for slots pinned since the last rotation.
            if (old != null && old in BackgroundContract.sharedSlots && randomBackgroundFile(old).isFile) {
                pinnedRandomSlots().filter { sharedSlot(it) == old }.forEach {
                    importRandomBackground(it, randomBackgroundFile(old),
                        getString(BackgroundContract.RANDOM_MIME_PREFIX + old, null) ?: "image/jpeg")
                }
            }
            // Publish after the inactive file is complete. Readers keep using the old file during IO.
            val next = BackgroundContract.sharedSlots.first { it != old }
            val file = randomBackgroundFile(next)
            replaceFile(file, source)
            syncMedia(BackgroundContract.remoteMediaName(next, true), file)
            edit().putString(BackgroundContract.GENERATION, next)
                .putStringSet(BackgroundContract.PARTICIPANTS, targets.toMutableSet())
                .putString(BackgroundContract.RANDOM_MIME_PREFIX + next, mime)
                .putLong(BackgroundContract.RANDOM_SIZE_PREFIX + next, file.length())
                .putLong(BackgroundContract.RANDOM_MODIFIED_PREFIX + next, file.lastModified())
                .commit()
            return
        }
        if (slot == BackgroundContract.RANDOM_SLOT_UI) {
            replaceFile(uiRandomBackgroundFile, source)
            edit().putString(BackgroundContract.UI_RANDOM_BG_UI_MIME, mime).apply()
            return
        }
        val target = randomBackgroundFile(slot)
        replaceFile(target, source)
        syncMedia(BackgroundContract.remoteMediaName(slot, random = true), target)
        edit()
            .putString(BackgroundContract.RANDOM_MIME_PREFIX + slot, mime)
            .putLong(BackgroundContract.RANDOM_SIZE_PREFIX + slot, target.length())
            .putLong(BackgroundContract.RANDOM_MODIFIED_PREFIX + slot, target.lastModified())
            .apply()
    }

    /** 清除某槽位的 random 背景（不影响手动背景）。 */
    @Synchronized
    fun clearRandomBackground(slot: String): Boolean {
        if (slot == BackgroundContract.RANDOM_SLOT_UI) {
            if (uiRandomBackgroundFile.exists() && !uiRandomBackgroundFile.delete()) return false
            edit().remove(BackgroundContract.UI_RANDOM_BG_UI_MIME).apply()
            return true
        }
        val file = randomBackgroundFile(slot)
        if (file.exists() && !file.delete()) return false
        syncMedia(BackgroundContract.remoteMediaName(slot, random = true), null)
        edit()
            .remove(BackgroundContract.RANDOM_MIME_PREFIX + slot)
            .remove(BackgroundContract.RANDOM_SIZE_PREFIX + slot)
            .remove(BackgroundContract.RANDOM_MODIFIED_PREFIX + slot)
            .apply()
        return true
    }

    @Synchronized
    fun syncToRemote(service: XposedService? = HyperBackgroundApp.xposedService) {
        service ?: return
        RemoteBackgroundSync.syncAll(preferences, backgroundsDir, service, ::backgroundFile)
    }

    private fun copyMedia(target: File, uri: Uri) {
        AtomicMediaWriter.replace(target) {
            requireNotNull(context.contentResolver.openInputStream(uri)) { "Unable to open media: $uri" }
        }
    }

    private fun replaceFile(target: File, source: File) {
        AtomicMediaWriter.replace(target, source::inputStream)
    }

    private fun syncMedia(name: String, source: File?) {
        RemoteBackgroundSync.syncMedia(name, source, HyperBackgroundApp.xposedService)
    }

    override fun getAll(): MutableMap<String, *> = preferences.all
    override fun getString(key: String?, defValue: String?): String? = preferences.getString(key, defValue)
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = preferences.getStringSet(key, defValues)
    override fun getInt(key: String?, defValue: Int): Int = preferences.getInt(key, defValue)
    override fun getLong(key: String?, defValue: Long): Long = preferences.getLong(key, defValue)
    override fun getFloat(key: String?, defValue: Float): Float = preferences.getFloat(key, defValue)
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = preferences.getBoolean(key, defValue)
    override fun contains(key: String?): Boolean = preferences.contains(key)
    override fun edit(): SharedPreferences.Editor = MirroringEditor(preferences.edit())
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) =
        preferences.registerOnSharedPreferenceChangeListener(listener)
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) =
        preferences.unregisterOnSharedPreferenceChangeListener(listener)

    companion object {
        @Volatile private var instance: ConfigManager? = null

        @JvmStatic
        fun get(context: Context): ConfigManager = instance ?: synchronized(this) {
            instance ?: ConfigManager(context.applicationContext).also { instance = it }
        }
    }

    private inner class MirroringEditor(
        private val local: SharedPreferences.Editor,
    ) : SharedPreferences.Editor {
        override fun putString(key: String?, value: String?) = apply { local.putString(key, value) }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { local.putStringSet(key, values) }
        override fun putInt(key: String?, value: Int) = apply { local.putInt(key, value) }
        override fun putLong(key: String?, value: Long) = apply { local.putLong(key, value) }
        override fun putFloat(key: String?, value: Float) = apply { local.putFloat(key, value) }
        override fun putBoolean(key: String?, value: Boolean) = apply { local.putBoolean(key, value) }
        override fun remove(key: String?) = apply { local.remove(key) }
        override fun clear() = apply { local.clear() }

        override fun commit(): Boolean {
            val committed = local.commit()
            if (committed) mirrorPreferences()
            return committed
        }

        override fun apply() {
            local.apply()
            if (queued.compareAndSet(false, true)) mirror.execute {
                queued.set(false)
                runCatching { mirrorPreferences() }.onFailure {
                    android.util.Log.w("HyperBackground", "Preferences sync failed", it)
                }
            }
        }
    }

    @Synchronized
    private fun mirrorPreferences() {
        HyperBackgroundApp.xposedService?.let { service ->
            RemoteBackgroundSync.copyPreferences(preferences, service.getRemotePreferences(BackgroundContract.PREFS))
        }
    }

}
