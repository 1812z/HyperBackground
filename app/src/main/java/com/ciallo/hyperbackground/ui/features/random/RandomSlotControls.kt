package com.ciallo.hyperbackground.ui.features.random

import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import com.ciallo.hyperbackground.ui.components.SettingsItemMargin
import androidx.compose.foundation.layout.size
import com.ciallo.hyperbackground.ui.components.SettingsIcon
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppCard
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.imageVector
import com.ciallo.hyperbackground.ui.components.PreferenceDropdown



@Composable
internal fun RandomSlotControls(activity: MainActivity) {
    val config = activity.config
    // 拨号盘槽位不参与随机背景：它沿用整屏宽度渲染基准，随机图无法正确居中。
    val slotOptions = listOf(
        BackgroundContract.HOME to R.string.background_home,
        BackgroundContract.DEVICE to R.string.background_device,
        BackgroundContract.GLOBAL to R.string.background_global,
        BackgroundContract.CONTACTS to R.string.background_contacts,
        BackgroundContract.MMS to R.string.background_mms,
        BackgroundContract.MMS_CHAT to R.string.background_mms_chat,
        BackgroundContract.RANDOM_SLOT_UI to R.string.module_background,
    )
    // 槽位状态直接从 config 读取，slotRevision 用于修改后强制重组。
    var slotRevision by remember { mutableIntStateOf(0) }
    val slotStates = remember(slotRevision) {
        slotOptions.associate { (slot, _) -> slot to config.randomSlotState(slot) }
    }
    val enabledCount = slotStates.values.count { it != 0 }
    var slotsExpanded by remember { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth()) {
        // 作用范围默认折叠为一行，点击展开各槽位三态选择，避免平铺占用过多纵向空间。
        BasicComponent(
            title = stringResource(R.string.random_slots_title),
            startAction = { SettingsIcon(featureIcon(R.string.random_slots_title)) },
            insideMargin = SettingsItemMargin,
            summary = if (enabledCount == 0) {
                stringResource(R.string.random_slots_none)
            } else {
                stringResource(R.string.random_slots_count, enabledCount)
            },
            endActions = {
                Icon(
                    MiuixIcons.Symbol.ChevronForward.imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (slotsExpanded) 90f else 0f),
                )
            },
            onClick = { slotsExpanded = !slotsExpanded },
        )
        PreferenceVisibility(slotsExpanded) {
            Column {
                val stateOptions = listOf(
                    stringResource(R.string.random_slot_off),
                    stringResource(R.string.random_slot_refresh),
                    stringResource(R.string.random_slot_pinned),
                )
                slotOptions.forEach { (slot, labelRes) ->
                    PreferenceDropdown(
                        title = stringResource(labelRes),
                        icon = featureIcon(labelRes),
                        summary = null,
                        items = stateOptions,
                        selectedIndex = slotStates[slot] ?: 0,
                        onSelectedIndexChange = {
                            config.setRandomSlotState(slot, it)
                            slotRevision++
                            activity.refreshUi()
                        },
                    )
                }
            }
        }
    }
}
