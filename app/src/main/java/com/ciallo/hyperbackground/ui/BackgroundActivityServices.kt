package com.ciallo.hyperbackground.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher
import com.ciallo.hyperbackground.background.config.ConfigManager
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.appearance.AppearanceUiController
import com.ciallo.hyperbackground.appearance.CardConfigCodec
import com.ciallo.hyperbackground.appearance.DeviceProfileSettings
import com.ciallo.hyperbackground.appearance.SettingsAppearanceSettings
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

abstract class BackgroundActivityServices : ComponentActivity() {
    lateinit var config: ConfigManager
        private set
    lateinit var appearanceController: AppearanceUiController
        private set
    var revision by mutableIntStateOf(0)
        private set
    // 外观配置版本号：外观/设备信息表单每次写库后自增，供 Compose 侧刷新（与 revision 语义相同但独立）。
    var appearanceRevision by mutableIntStateOf(0)
        private set
    var appearance by mutableStateOf(SettingsAppearanceSettings())
        private set
    var deviceProfile by mutableStateOf(DeviceProfileSettings())
        private set
    var cardOpacity by mutableFloatStateOf(1f)
        private set
    var bottomBarBlurEnabled by mutableStateOf(false)
        private set
    var navigationStyle by mutableIntStateOf(0)
        private set
    private var pendingMediaResult: ((Uri, String) -> Unit)? = null
    private var pageRandomUiRefreshing = false

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            pendingMediaResult.also { pendingMediaResult = null }?.invoke(uri, mime)
        }.onFailure { toast(getString(R.string.save_failed, it.message ?: "Unknown error")) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        config = ConfigManager.get(this)
        appearanceController = AppearanceUiController(this)
        appearance = appearanceController.appearance
        deviceProfile = appearanceController.deviceProfile
        cardOpacity = config.getInt(BackgroundContract.UI_CARD_OPACITY, 100).coerceIn(0, 100) / 100f
        bottomBarBlurEnabled = config.getBoolean(BackgroundContract.UI_BOTTOM_BAR_BLUR_ENABLED, false)
        navigationStyle = config.getInt("navigation_style",
            if (config.getBoolean(BackgroundContract.UI_FLOATING_BOTTOM_BAR, false)) 1 else 0).coerceIn(0, 3)
        WindowCompat.setDecorFitsSystemWindows(window, false)

    }

    override fun onResume() {
        super.onResume()
        if (pageRandomUiRefreshing) return
        if (!config.getBoolean(BackgroundContract.UI_RANDOM_BG_ENABLED, false)) return
        if (config.getInt(
                BackgroundContract.UI_RANDOM_BG_MODE,
                BackgroundContract.RANDOM_BG_MODE_MANUAL,
            ) != BackgroundContract.RANDOM_BG_MODE_PAGE
        ) return
        if (BackgroundContract.RANDOM_SLOT_UI !in config.refreshableRandomSlots()) return
        pageRandomUiRefreshing = true
        window.decorView.postDelayed({
            RandomBackgroundFetcher.fetchForSlot(this, BackgroundContract.RANDOM_SLOT_UI) {
                runOnUiThread {
                    pageRandomUiRefreshing = false
                }
            }
        }, PAGE_RANDOM_DELAY_MS)
    }

    fun chooseBackground(slot: String, onSelected: (Uri, String) -> Unit) {
        pendingMediaResult = { uri, mime ->
            val videoAllowed = slot == BackgroundContract.DEVICE
            require(mime.startsWith("image/") || videoAllowed && mime.startsWith("video/")) {
                getString(R.string.unsupported_type, mime)
            }
            onSelected(uri, mime)
        }
        val types = if (slot == BackgroundContract.DEVICE) {
            arrayOf("image/*", "video/mp4", "video/webm")
        } else {
            arrayOf("image/*")
        }
        picker.launch(types)
    }

    fun chooseUiBackground(onSelected: (Uri, String) -> Unit) {
        pendingMediaResult = { uri, mime ->
            require(mime.startsWith("image/")) { getString(R.string.unsupported_type, mime) }
            onSelected(uri, mime)
        }
        picker.launch(arrayOf("image/*"))
    }

    private val mediaIo = Dispatchers.IO.limitedParallelism(1)

    private fun changeMedia(message: Int, operation: () -> Unit) {
        lifecycleScope.launch {
            val result = withContext(mediaIo) { runCatching(operation) }
            result.onSuccess {
                revision++
                toast(message)
            }.onFailure { toast(getString(R.string.save_failed, it.message.orEmpty())) }
        }
    }

    fun saveBackground(slot: String, uri: Uri, mime: String) =
        changeMedia(R.string.saved) { config.saveBackground(slot, uri, mime) }

    fun saveUiBackground(uri: Uri, mime: String) =
        changeMedia(R.string.saved) { config.saveUiBackground(uri, mime) }

    fun clearBackground(slot: String) =
        changeMedia(R.string.restore_default) { check(config.clearBackground(slot)) }

    fun clearUiBackground() =
        changeMedia(R.string.restore_default) { check(config.clearUiBackground()) }

    /** 导出当前卡片配置到剪贴板；JSON 结构（version/type/card）见 CardConfigCodec。 */
    fun exportCardConfig(clipboard: ClipboardManager) {
        runCatching {
            val json = CardConfigCodec.encode(appearance)
            clipboard.setPrimaryClip(
                ClipData.newPlainText(getString(R.string.settings_card_material_title), json),
            )
        }.onSuccess {
            toast(R.string.settings_card_export_done)
        }.onFailure {
            toast(getString(R.string.save_failed, it.message ?: "Unknown error"))
        }
    }

    /** 从剪贴板导入卡片配置：version/type 校验通过后只覆盖卡片字段，其余外观配置保持不动。 */
    fun importCardConfig(clipboard: ClipboardManager) {
        val raw = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        if (raw.isBlank()) {
            toast(R.string.settings_card_import_empty)
            return
        }
        runCatching { CardConfigCodec.decode(raw) }
            .onSuccess { incoming ->
                updateAppearance { CardConfigCodec.mergeCard(it, incoming) }
                toast(R.string.settings_card_import_done)
            }
            .onFailure { toast(R.string.settings_card_import_failed) }
    }

    /**
     * 外观图片选择：logo 类槽位允许 SVG / XML（保留高级材质），其余槽位仅图片。
     * 选中后落盘并写库，成功即自增 [appearanceRevision] 刷新表单。
     */
    fun chooseAppearanceImage(slot: String, logo: Boolean, onDone: (Boolean) -> Unit = {}) {
        pendingMediaResult = { uri, _ ->
            val ok = appearanceController.importAppearance(slot, uri)
            if (ok) {
                appearance = appearanceController.appearance
                appearanceRevision++
                toast(R.string.saved)
            } else {
                toast(getString(R.string.save_failed, "import"))
            }
            onDone(ok)
        }
        val types = if (logo) {
            arrayOf("image/*", "image/svg+xml", "text/xml", "application/xml", "*/*")
        } else {
            arrayOf("image/*")
        }
        picker.launch(types)
    }

    fun clearAppearanceImage(slot: String) {
        appearanceController.clearAppearance(slot)
        appearance = appearanceController.appearance
        appearanceRevision++
    }

    /** 某外观槽位当前落盘图片文件（可能不存在），供带预览选图组件渲染缩略图。 */
    fun appearanceImageFile(slot: String) = appearanceController.appearanceFileFor(slot)

    fun updateAppearance(transform: (SettingsAppearanceSettings) -> SettingsAppearanceSettings) {
        appearanceController.updateAppearance(transform)
        appearance = appearanceController.appearance
        appearanceRevision++
    }

    fun updateDeviceProfile(transform: (DeviceProfileSettings) -> DeviceProfileSettings) {
        appearanceController.updateDeviceProfile(transform)
        deviceProfile = appearanceController.deviceProfile
        appearanceRevision++
    }

    fun updateCardOpacity(value: Float) {
        cardOpacity = value.coerceIn(0f, 1f)
        config.edit().putInt(BackgroundContract.UI_CARD_OPACITY, (cardOpacity * 100).toInt()).apply()
    }

    fun updateNavigationStyle(style: Int) {
        navigationStyle = style
        config.edit().putInt("navigation_style", style).apply()
    }

    fun refreshUi() { revision++ }

    fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun toast(resId: Int) = toast(getString(resId))
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object { const val PAGE_RANDOM_DELAY_MS = 350L }
}
