package com.ciallo.hyperbackground.ui.pages.settings

import com.ciallo.hyperbackground.ui.components.PreferenceVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppActionTextButton as TextButton
import com.ciallo.hyperbackground.ui.components.AppDialog
import com.ciallo.hyperbackground.ui.components.AppTextField
import com.ciallo.hyperbackground.ui.components.UiCard
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import com.ciallo.hyperbackground.ui.components.PreferenceSwitch
import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import top.yukonga.miuix.kmp.theme.LocalDismissState

@Composable
internal fun SayingSettingsCard(activity: MainActivity) {
    val config = activity.config
    var enabled by remember {
        mutableStateOf(config.getBoolean(BackgroundContract.UI_SAYING_ENABLED, true))
    }
    var showDialog by remember { mutableStateOf(false) }
    var api by remember { mutableStateOf(config.getString(BackgroundContract.UI_SAYING_API, DEFAULT_API) ?: DEFAULT_API) }
    var key by remember { mutableStateOf(config.getString(BackgroundContract.UI_SAYING_KEY, DEFAULT_KEY) ?: DEFAULT_KEY) }
    UiCard(activity, Modifier.fillMaxWidth()) {
        Column {
            PreferenceSwitch(
                title = stringResource(R.string.saying), icon = MiuixIcons.Symbol.Community.imageVector,
                summary = stringResource(R.string.saying_enabled_summary),
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    config.edit().putBoolean(BackgroundContract.UI_SAYING_ENABLED, it).apply()
                    activity.refreshUi()
                },
            )
            PreferenceVisibility(enabled) {
                SettingsActionWithArrow(
                    title = stringResource(R.string.saying_settings),
                    summary = stringResource(R.string.saying_settings_summary),
                    icon = MiuixIcons.Symbol.Tune.imageVector,
                    onClick = { showDialog = true },
                )
            }
        }
    }
    AppDialog(
        title = stringResource(R.string.saying_settings),
        show = showDialog,
        onDismissRequest = { showDialog = false },
    ) {
        val dismiss = LocalDismissState.current
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InputField(stringResource(R.string.api_address), api) { api = it }
            InputField(stringResource(R.string.response_field), key) { key = it }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.restore_default),
                    onClick = {
                        api = DEFAULT_API
                        key = DEFAULT_KEY
                    },
                )
                TextButton(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.save),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        config.edit()
                            .putString(BackgroundContract.UI_SAYING_API, api.trim().ifBlank { DEFAULT_API })
                            .putString(BackgroundContract.UI_SAYING_KEY, key.trim())
                            .apply()
                        activity.refreshUi()
                        dismiss?.invoke()
                    },
                )
            }
        }
    }
}

@Composable
internal fun InputField(label: String, value: String, onChange: (String) -> Unit) {
    AppTextField(value = value, onValueChange = onChange, label = label,
        modifier = Modifier.fillMaxWidth(), singleLine = true)
}

private const val DEFAULT_API = "https://uapis.cn/api/v1/saying"
private const val DEFAULT_KEY = "text"
