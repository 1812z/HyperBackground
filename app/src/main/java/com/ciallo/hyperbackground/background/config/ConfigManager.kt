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
        migrateRemoveDialpadFromRandom()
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

    fun backgroundFile(slot: String): File = File(backgroundsDir, "$slot.bin")

    fun randomBackgroundFile(slot: String): File = File(backgroundsDir, "$slot.random.bin")

    private fun sharedSlot(slot: String): String? =
        getString(BackgroundContract.GENERATION, null)?.takeIf {
            it in BackgroundContract.sharedSlots &&
                getStringSet(BackgroundContract.PARTICIPANTS, null)?.contains(slot) == true
        }

    fun backgroundMime(slot: String): String =
        getString(BackgroundContract.MIME_PREFIX + slot, "application/octet-stream")
            ?: "application/octet-stream"

    /**
     * 当前实际生效的背景文件：随机开关开启 + 槽位被勾选 + random 文件存在时返回 random 图，
     * 否则返回手动背景文件。
     */
    fun currentBackgroundFile(slot: String): File {
        val randomOn = getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)
        val randomSlots = getStringSet(BackgroundContract.UI_RANDOM_BG_SLOTS, mutableSetOf()) ?: emptySet()
        val random = randomBackgroundFile(sharedSlot(slot) ?: slot)
        return if (randomOn && slot in randomSlots && random.isFile) random else backgroundFile(slot)
    }

    /** 当前实际生效的模块自身 UI 背景文件（随机优先）。 */
    fun currentUiBackgroundFile(): File {
        val randomOn = getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)
        val randomSlots = getStringSet(BackgroundContract.UI_RANDOM_BG_SLOTS, mutableSetOf()) ?: emptySet()
        val random = sharedSlot(BackgroundContract.RANDOM_SLOT_UI)?.let(::randomBackgroundFile) ?: uiRandomBackgroundFile
        return if (randomOn && BackgroundContract.RANDOM_SLOT_UI in randomSlots && random.isFile) {
            random
        } else {
            uiBackgroundFile
        }
    }

    /** 当前实际生效的背景 mime（随机优先）。 */
    fun currentBackgroundMime(slot: String): String {
        val file = currentBackgroundFile(slot)
        return if (file != backgroundFile(slot)) {
            getString(BackgroundContract.RANDOM_MIME_PREFIX + (sharedSlot(slot) ?: slot), "image/jpeg") ?: "image/jpeg"
        } else {
            backgroundMime(slot)
        }
    }

    /** 当前实际生效的模块自身 UI 背景 mime（随机优先）。 */
    fun currentUiBackgroundMime(): String {
        val file = currentUiBackgroundFile()
        val shared = sharedSlot(BackgroundContract.RANDOM_SLOT_UI)
        if (shared != null && file == randomBackgroundFile(shared)) {
            return getString(BackgroundContract.RANDOM_MIME_PREFIX + shared, null) ?: "image/jpeg"
        }
        return if (file == uiRandomBackgroundFile) {
            getString(BackgroundContract.UI_RANDOM_BG_UI_MIME, "image/jpeg") ?: "image/jpeg"
        } else {
            getString(BackgroundContract.UI_BG_MIME, "image/*") ?: "image/*"
        }
    }

    /** 随机背景已启用的槽位集合。 */
    fun randomSlots(): Set<String> =
        getStringSet(BackgroundContract.UI_RANDOM_BG_SLOTS, mutableSetOf()) ?: emptySet()

    /** 随机背景中被固定的槽位集合（固定=启用但跳过刷新）。 */
    fun pinnedRandomSlots(): Set<String> =
        getStringSet(BackgroundContract.UI_RANDOM_BG_PINNED, mutableSetOf()) ?: emptySet()

    /** 实际需要刷新（换图）的槽位：启用但未固定。 */
    fun refreshableRandomSlots(): Set<String> = randomSlots() - pinnedRandomSlots()

    /** 槽位随机状态：0=不使用，1=随刷新，2=固定。 */
    fun randomSlotState(slot: String): Int = when {
        slot !in randomSlots() -> 0
        slot in pinnedRandomSlots() -> 2
        else -> 1
    }

    /** 设置槽位随机状态（0/1/2），同时维护 SLOTS 与 PINNED 两个集合。 */
    @Synchronized
    fun setRandomSlotState(slot: String, state: Int) {
        val slots = randomSlots().toMutableSet()
        val pinned = pinnedRandomSlots().toMutableSet()
        when (state) {
            0 -> { slots.remove(slot); pinned.remove(slot) }
            1 -> { slots.add(slot); pinned.remove(slot) }
            2 -> { slots.add(slot); pinned.add(slot) }
        }
        edit()
            .putStringSet(BackgroundContract.UI_RANDOM_BG_SLOTS, slots)
            .putStringSet(BackgroundContract.UI_RANDOM_BG_PINNED, pinned)
            .apply()
    }

    fun backgroundOpacity(slot: String): Int =
        getInt(BackgroundContract.OPACITY_PREFIX + slot, 100).coerceIn(0, 100)

    fun backgroundBlurEnabled(slot: String): Boolean =
        getBoolean(BackgroundContract.BLUR_ENABLED_PREFIX + slot, false)

    fun backgroundBlurRadius(slot: String): Int =
        getInt(BackgroundContract.BLUR_RADIUS_PREFIX + slot, 20).coerceIn(0, 80)

    @Synchronized
    fun saveBackground(slot: String, uri: Uri, mime: String) {
        copyMedia(backgroundFile(slot), uri)
        syncMedia(BackgroundContract.remoteMediaName(slot), backgroundFile(slot))
        val file = backgroundFile(slot)
        edit()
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
        val file = backgroundFile(slot)
        if (file.exists() && !file.delete()) return false
        syncMedia(BackgroundContract.remoteMediaName(slot), null)
        edit()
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
            if (targets.isEmpty() || !getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)) return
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
        RemoteBackgroundSync.syncAll(preferences, backgroundsDir, service)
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
