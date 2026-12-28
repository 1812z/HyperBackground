package com.ciallo.hyperbackground.ui.features.random

import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import com.ciallo.hyperbackground.ui.features.featureIcon
import com.ciallo.hyperbackground.background.rotation.RandomPageInterval
import com.ciallo.hyperbackground.ui.components.SettingsItemMargin
import top.yukonga.miuix.kmp.preference.SliderPreference
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.HyperBackgroundApp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.SectionTitle
import com.ciallo.hyperbackground.ui.components.AppCard
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.components.AppActionTextButton as TextButton
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ciallo.hyperbackground.ui.features.FeatureList

@Composable
fun RandomBackgroundPage(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
) {
    val config = activity.config
    var mode by remember {
        mutableIntStateOf(
            config.getInt(BackgroundContract.UI_RANDOM_BG_MODE, BackgroundContract.RANDOM_BG_MODE_MANUAL),
        )
    }
    var intervalIndex by remember {
        mutableIntStateOf(RandomPageInterval.minutes.indexOf(RandomPageInterval.selected(config)))
    }
    var category by remember {
        mutableStateOf(config.getString(BackgroundContract.UI_RANDOM_BG_CATEGORY, "") ?: "")
    }
    var source by remember {
        mutableIntStateOf(
            config.getInt(
                BackgroundContract.UI_RANDOM_BG_SOURCE,
                BackgroundContract.RANDOM_BG_SOURCE_API,
            ),
        )
    }
    val localLibrary = rememberLocalLibrary(activity)

    var showApiDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val modeOptions = listOf(
        stringResource(R.string.random_mode_manual),
        stringResource(R.string.random_mode_boot),
        stringResource(R.string.random_mode_both),
        stringResource(R.string.random_mode_page),
    )
    val sourceOptions = listOf(
        stringResource(R.string.random_source_api),
        stringResource(R.string.random_source_local),
    )

    val categoryOptions = remember {
        listOf(
            "" to R.string.random_cat_random,
            "acg" to R.string.random_cat_acg,
            "landscape" to R.string.random_cat_landscape,
            "anime" to R.string.random_cat_anime,
            "mobile_wallpaper" to R.string.random_cat_mobile_wallpaper,
            "general_anime" to R.string.random_cat_general_anime,
            // 电脑壁纸置末：手机用不到横图，平板用户可能需要。
            "pc_wallpaper" to R.string.random_cat_pc_wallpaper,
        )
    }
    val categoryLabels = categoryOptions.map { stringResource(it.second) }
    val categoryIndex = categoryOptions.indexOfFirst { it.first == category }.coerceAtLeast(0)

    FeatureList(modifier, padding) {
        item {
            SectionTitle(stringResource(R.string.random_trigger))
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceDropdown(
                    title = stringResource(R.string.random_mode),
                    icon = featureIcon(R.string.random_mode),
                    summary = null,
                    items = modeOptions,
                    selectedIndex = mode.coerceIn(modeOptions.indices),
                    onSelectedIndexChange = {
                        mode = it
                        config.edit()
                            .putInt(BackgroundContract.UI_RANDOM_BG_MODE, it)
                            .apply()
                        HyperBackgroundApp.updateBootReceiverState(activity)
                    },
                )
                PreferenceVisibility(mode == BackgroundContract.RANDOM_BG_MODE_PAGE) {
                    val minutes = RandomPageInterval.minutes[intervalIndex]
                    val timeText = if (minutes >= 120) {
                        stringResource(R.string.random_interval_hours, minutes / 60)
                    } else stringResource(R.string.random_interval_minutes, minutes)
                    // Positions are evenly spaced; actual time values use the requested non-linear steps.
                    SliderPreference(
                        title = stringResource(R.string.random_page_interval),
                        value = intervalIndex.toFloat(),
                        valueText = timeText,
                        valueRange = 0f..RandomPageInterval.minutes.lastIndex.toFloat(),
                        steps = RandomPageInterval.minutes.size - 2,
                        showKeyPoints = true,
                        insideMargin = SettingsItemMargin,
                        onValueChange = { intervalIndex = it.roundToInt().coerceIn(RandomPageInterval.minutes.indices) },
                        onValueChangeFinished = {
                            config.edit().putInt(BackgroundContract.UI_RANDOM_BG_PAGE_INTERVAL_MINUTES,
                                RandomPageInterval.minutes[intervalIndex]).apply()
                        },
                    )
                }
            }
        }
        item {
            PreferenceVisibility(mode == BackgroundContract.RANDOM_BG_MODE_PAGE) {
                AppCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.random_mode_page_hint),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        item {
            SectionTitle(stringResource(R.string.random_source_title))
            AppCard(Modifier.fillMaxWidth()) {
                PreferenceDropdown(
                    title = stringResource(R.string.random_source_type),
                    icon = featureIcon(R.string.random_source_type),
                    summary = null,
                    items = sourceOptions,
                    selectedIndex = source.coerceIn(sourceOptions.indices),
                    onSelectedIndexChange = {
                        source = it
                        config.edit()
                            .putInt(BackgroundContract.UI_RANDOM_BG_SOURCE, it)
                            .apply()
                    },
                )
                PreferenceVisibility(source == BackgroundContract.RANDOM_BG_SOURCE_API) {
                    Column {
                        SettingsActionWithArrow(
                            title = stringResource(R.string.api_address),
                            summary = config.getString(
                                BackgroundContract.UI_RANDOM_BG_API,
                                RandomBackgroundFetcher.DEFAULT_API,
                            ) ?: RandomBackgroundFetcher.DEFAULT_API,
                            icon = featureIcon(R.string.api_address),
                            onClick = { showApiDialog = true },
                        )
                        PreferenceDropdown(
                            title = stringResource(R.string.random_category),
                            icon = featureIcon(R.string.random_category),
                            summary = null,
                            items = categoryLabels,
                            selectedIndex = categoryIndex,
                            onSelectedIndexChange = { idx ->
                                category = categoryOptions[idx].first
                                config.edit()
                                    .putString(
                                        BackgroundContract.UI_RANDOM_BG_CATEGORY,
                                        categoryOptions[idx].first,
                                    )
                                    .apply()
                            },
                        )
                    }
                }
                PreferenceVisibility(source == BackgroundContract.RANDOM_BG_SOURCE_LOCAL) {
                    LocalLibraryControls(localLibrary)
                }
            }
        }
        item {
            SectionTitle(stringResource(R.string.random_slots_title))
            RandomSlotControls(activity)
        }
        item {
            TextButton(
                text = if (busy) {
                    stringResource(R.string.random_fetching)
                } else {
                    stringResource(R.string.random_fetch)
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                enabled = !busy && !localLibrary.busy,
                onClick = {
                    busy = true
                    fetchAll(activity) { busy = false }
                },
            )
        }
    }

    if (showApiDialog) {
        RandomApiDialog(
            initial = config.getString(BackgroundContract.UI_RANDOM_BG_API, RandomBackgroundFetcher.DEFAULT_API)
                ?: RandomBackgroundFetcher.DEFAULT_API,
            onDismiss = { showApiDialog = false },
            onSave = { url ->
                config.edit()
                    .putString(BackgroundContract.UI_RANDOM_BG_API, url.trim().ifBlank { RandomBackgroundFetcher.DEFAULT_API })
                    .apply()
                showApiDialog = false
            },
        )
    }
    LocalLibraryDialogs(activity, localLibrary)
}
