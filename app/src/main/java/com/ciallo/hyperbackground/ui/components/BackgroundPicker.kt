package com.ciallo.hyperbackground.ui.components

import androidx.compose.runtime.LaunchedEffect
import com.ciallo.hyperbackground.ui.features.featureIcon
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import java.io.File
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch

@Composable
fun BackgroundPickerPreference(
    activity: MainActivity,
    slot: String? = null,
    title: String? = null,
    summary: String? = null,
    // Dialpad blur is configured separately. Its image-specific framing uses additionalParameters.
    showBlurControls: Boolean = true,
    showPicker: Boolean = true,
    showParameters: Boolean = true,
    additionalParameters: (@Composable () -> Unit)? = null,
) {
    val config = activity.config
    val revision = activity.revision
    val currentFile = remember(slot, revision, showPicker) {
        if (showPicker) {
            if (slot == null) config.uiBackgroundFile else config.backgroundFile(slot)
        } else {
            if (slot == null) config.currentUiBackgroundFile() else config.currentBackgroundFile(slot)
        }
    }
    val hasBackground = remember(currentFile, revision, showPicker) { currentFile.isFile }
    val currentMime = remember(slot, revision, showPicker) {
        if (showPicker) {
            if (slot == null) config.getString(BackgroundContract.UI_BG_MIME, "image/*")
            else config.backgroundMime(slot)
        } else {
            if (slot == null) config.currentUiBackgroundMime() else config.currentBackgroundMime(slot)
        }
    }
    var showDialog by remember { mutableStateOf(false) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedMime by remember { mutableStateOf<String?>(null) }
    val opacityKey = if (slot == null) BackgroundContract.UI_BG_OPACITY else BackgroundContract.OPACITY_PREFIX + slot
    val blurKey = if (slot == null) BackgroundContract.UI_BG_BLUR_ENABLED else BackgroundContract.BLUR_ENABLED_PREFIX + slot
    val radiusKey = if (slot == null) BackgroundContract.UI_BG_BLUR_RADIUS else BackgroundContract.BLUR_RADIUS_PREFIX + slot
    // The app's own wallpaper has no brightness setting; system app slots do.
    val brightnessKey = if (slot == null) null else BackgroundContract.BRIGHTNESS_PREFIX + slot
    var opacity by remember(opacityKey, revision) {
        mutableFloatStateOf(config.getInt(opacityKey, 100).coerceIn(0, 100).toFloat())
    }
    var blur by remember(blurKey, revision) {
        mutableStateOf(config.getBoolean(blurKey, false))
    }
    var radius by remember(radiusKey, revision) {
        mutableFloatStateOf(config.getInt(radiusKey, 20).coerceIn(0, 80).toFloat())
    }
    var brightness by remember(brightnessKey, revision) {
        mutableFloatStateOf(
            config.getInt(brightnessKey ?: opacityKey, BackgroundContract.BRIGHTNESS_DEFAULT)
                .coerceIn(BackgroundContract.BRIGHTNESS_MIN, BackgroundContract.BRIGHTNESS_MAX).toFloat()
        )
    }

    val entryTitle = title ?: stringResource(R.string.bg_parameters)
    val entrySummary = summary ?: stringResource(R.string.set_background_summary)
    val chooseMedia: () -> Unit = {
        if (slot == null) {
            activity.chooseUiBackground { uri, mime ->
                selectedUri = uri
                selectedMime = mime
            }
        } else {
            activity.chooseBackground(slot) { uri, mime ->
                selectedUri = uri
                selectedMime = mime
            }
        }
    }

    LaunchedEffect(showPicker) {
        if (!showPicker) {
            showDialog = false
            selectedUri = null
            selectedMime = null
        }
    }
    PreferenceVisibility(showPicker) {
        SettingsActionWithArrow(
            title = entryTitle,
            icon = featureIcon(R.string.bg_title),
            summary = entrySummary,
            onClick = { showDialog = true },
        )
    }
    // The stored effective file, not the transient picker URI, controls expansion; failed or
    // cancelled imports leave the previous state unchanged. Fixed random backgrounds remain valid.
    PreferenceVisibility(showParameters && hasBackground) {
        SliderPreference(
            label = stringResource(R.string.opacity),
            value = opacity,
            range = 0f..100f,
            suffix = "%",
            defaultValue = 100f,
            onValueChange = { opacity = it },
            onValueChangeFinished = {
                config.edit().putInt(opacityKey, it.toInt()).apply()
                activity.refreshUi()
            },
        )
        if (showBlurControls) {
            PreferenceSwitch(
                title = stringResource(R.string.background_blur),
                icon = featureIcon(R.string.background_blur),
                summary = stringResource(R.string.background_blur_summary),
                checked = blur,
                onCheckedChange = {
                    blur = it
                    config.edit().putBoolean(blurKey, it).apply()
                    activity.refreshUi()
                },
            )
            PreferenceVisibility(blur) {
                SliderPreference(
                    label = stringResource(R.string.blur_strength),
                    value = radius,
                    range = 0f..80f,
                    defaultValue = 20f,
                    onValueChange = { radius = it },
                    onValueChangeFinished = {
                        config.edit().putInt(radiusKey, it.toInt()).apply()
                        activity.refreshUi()
                    },
                )
            }
        }
        if (brightnessKey != null) {
            SliderPreference(
                label = stringResource(R.string.background_brightness),
                value = brightness,
                range = BackgroundContract.BRIGHTNESS_MIN.toFloat()..BackgroundContract.BRIGHTNESS_MAX.toFloat(),
                suffix = "%",
                defaultValue = BackgroundContract.BRIGHTNESS_DEFAULT.toFloat(),
                onValueChange = { brightness = it },
                onValueChangeFinished = {
                    config.edit().putInt(brightnessKey, it.toInt()).apply()
                    activity.refreshUi()
                },
            )
        }
        additionalParameters?.invoke()
    }
    WindowDialog(
        title = entryTitle,
        summary = stringResource(R.string.background_dialog_summary),
        show = showDialog && showPicker,
        onDismissRequest = {
            showDialog = false
            selectedUri = null
            selectedMime = null
        },
    ) {
        val dismiss = LocalDismissState.current
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BackgroundPreview(
                activity = activity,
                file = currentFile,
                uri = selectedUri,
                mime = selectedMime ?: currentMime,
                onClick = chooseMedia,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(R.string.restore_default),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (slot == null) activity.clearUiBackground() else activity.clearBackground(slot)
                        val editor = config.edit().putInt(opacityKey, 100)
                        if (showBlurControls) editor.putBoolean(blurKey, false).putInt(radiusKey, 20)
                        if (brightnessKey != null) editor.putInt(brightnessKey, BackgroundContract.BRIGHTNESS_DEFAULT)
                        editor.apply()
                        activity.refreshUi()
                        dismiss?.invoke()
                    },
                )
                TextButton(
                    text = stringResource(if (selectedUri == null) R.string.choose_media else R.string.save),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        val uri = selectedUri
                        val mime = selectedMime
                        if (uri != null && mime != null) {
                            if (slot == null) activity.saveUiBackground(uri, mime)
                            else activity.saveBackground(slot, uri, mime)
                            dismiss?.invoke()
                        } else {
                            chooseMedia()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BackgroundPreview(
    activity: MainActivity,
    file: File,
    uri: Uri?,
    mime: String?,
    onClick: () -> Unit,
) {
    // 预览高度按屏幕高度取比例：小屏自动缩小，避免预览把弹窗撑爆（宽度由 0.72 比例反推）。
    // 注意不要写回「固定宽度 + heightIn + aspectRatio」的组合——AspectRatio 在约束不满足时会
    // 以 enforceConstraints=false 兜底返回 maxWidth 推导的高度，heightIn 形同虚设。
    val previewHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.34f).coerceIn(150.dp, 260.dp)
    val preview = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(
        null, file, file.lastModified(), uri, mime,
    ) {
        value = null
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                if (uri == null && !file.isFile) return@runCatching null
                if (mime?.startsWith("video/") == true) {
                    MediaMetadataRetriever().use { retriever ->
                        if (uri != null) retriever.setDataSource(activity, uri)
                        else retriever.setDataSource(file.absolutePath)
                        retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 960)
                    }
                } else {
                    val source = if (uri != null) ImageDecoder.createSource(activity.contentResolver, uri)
                        else ImageDecoder.createSource(file)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val scale = minOf(1f, 960f / maxOf(info.size.width, info.size.height))
                        decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1),
                            (info.size.height * scale).toInt().coerceAtLeast(1))
                    }
                }
            }.getOrNull()
        }
    }
    val bitmap = preview.value
    Box(
        modifier = Modifier
            .height(previewHeight)
            .aspectRatio(0.72f, matchHeightConstraintsFirst = true)
            .clip(RoundedCornerShape(20.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = stringResource(R.string.choose_media),
                modifier = Modifier.padding(24.dp),
                color = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * 外观槽位的「带预览」选图行：结构与 [BackgroundPickerPreference] 一致（BasicComponent 入口 + 预览对话框），
 * 但数据源接外观子系统（[MainActivity.appearanceImageFile] / [MainActivity.chooseAppearanceImage] /
 * [MainActivity.clearAppearanceImage]）。对话框仅保留「预览 + 点击换图 + 清除」，不含不透明度/模糊
 * （外观各槽位的缩放/偏移参数在页面里单独调节）。
 *
 * @param slot 外观图片槽位（APPEARANCE_SLOT_*）。
 * @param logo 是否为 LOGO 类槽位；为真时允许导入 SVG/XML（此时预览无法解码，显示占位文字）。
 */
@Composable
fun AppearancePickerPreference(
    activity: MainActivity,
    slot: String,
    title: String,
    summary: String,
    logo: Boolean = false,
) {
    var showDialog by remember { mutableStateOf(false) }
    // 以 appearanceRevision 作为刷新键：导入/清除写库后自增，触发预览重新读取落盘文件。
    val currentFile = remember(activity.appearanceRevision, showDialog) { activity.appearanceImageFile(slot) }

    SettingsActionWithArrow(
        title = title,
        summary = summary,
        icon = featureIcon(R.string.bg_title),
        onClick = { showDialog = true },
    )

    WindowDialog(
        title = title,
        summary = stringResource(R.string.background_dialog_summary),
        show = showDialog,
        onDismissRequest = { showDialog = false },
    ) {
        val dismiss = LocalDismissState.current
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BackgroundPreview(
                    activity = activity,
                    file = currentFile,
                    uri = null,
                    mime = "image/*",
                    onClick = { activity.chooseAppearanceImage(slot, logo) { dismiss?.invoke() } },
                )

            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(R.string.restore_default),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        activity.clearAppearanceImage(slot)
                        dismiss?.invoke()
                    },
                )
                TextButton(
                    text = stringResource(R.string.choose_media),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = { activity.chooseAppearanceImage(slot, logo) { dismiss?.invoke() } },
                )
            }
        }
    }
}
