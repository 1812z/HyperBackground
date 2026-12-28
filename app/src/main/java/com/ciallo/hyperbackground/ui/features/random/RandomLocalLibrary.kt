package com.ciallo.hyperbackground.ui.features.random

import com.ciallo.hyperbackground.ui.components.SettingsActionWithArrow
import com.ciallo.hyperbackground.ui.features.featureIcon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.ciallo.hyperbackground.background.rotation.LocalRandomBackgroundStore
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import top.yukonga.miuix.kmp.icon.symbol.*
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LocalLibraryState(initialCount: Int) {
    var count by mutableIntStateOf(initialCount)
    var busy by mutableStateOf(false)
    var showClearDialog by mutableStateOf(false)
    var showManager by mutableStateOf(false)
    var launchPicker: () -> Unit = {}
}

@Composable
internal fun rememberLocalLibrary(activity: MainActivity): LocalLibraryState {
    val context = activity.applicationContext
    val state = remember(activity) { LocalLibraryState(LocalRandomBackgroundStore.imageCount(context)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            state.busy = true
            activity.lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        LocalRandomBackgroundStore.importImages(context, uris)
                    }
                    state.count = LocalRandomBackgroundStore.imageCount(context)
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.random_local_import_result, result.imported, result.duplicates, result.failed),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                } finally {
                    state.busy = false
                }
            }
        }
    }
    SideEffect { state.launchPicker = { picker.launch(arrayOf("image/*")) } }
    return state
}

@Composable
internal fun LocalLibraryControls(state: LocalLibraryState) {
    Column {
        SettingsActionWithArrow(
            title = if (state.busy) {
                stringResource(R.string.random_local_importing)
            } else {
                stringResource(R.string.random_local_import)
            },
            summary = stringResource(R.string.random_local_count, state.count),
            enabled = !state.busy,
            icon = featureIcon(R.string.random_local_manage),
            onClick = { state.launchPicker() },
        )
        SettingsActionWithArrow(
            title = stringResource(R.string.random_local_manage),
            summary = stringResource(R.string.random_local_manage_entry, state.count),
            enabled = state.count > 0 && !state.busy,
            icon = featureIcon(R.string.random_local_manage),
            onClick = { state.showManager = true },
        )
        SettingsActionWithArrow(
            title = stringResource(R.string.random_local_clear),
            summary = stringResource(R.string.random_local_clear_summary),
            enabled = state.count > 0 && !state.busy,
            icon = featureIcon(R.string.random_local_clear),
            onClick = { state.showClearDialog = true },
        )
    }
}

@Composable
internal fun LocalLibraryDialogs(activity: MainActivity, state: LocalLibraryState) {
    if (state.showClearDialog) {
        LocalLibraryClearDialog(
            onDismiss = { state.showClearDialog = false },
            onConfirm = {
                state.showClearDialog = false
                state.busy = true
                val context = activity.applicationContext
                activity.lifecycleScope.launch {
                    try {
                        val cleared = withContext(Dispatchers.IO) { LocalRandomBackgroundStore.clear(context) }
                        state.count = LocalRandomBackgroundStore.imageCount(context)
                        android.widget.Toast.makeText(
                            context,
                            if (cleared) R.string.random_local_cleared else R.string.random_local_clear_failed,
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    } finally {
                        state.busy = false
                    }
                }
            },
        )
    }
    if (state.showManager) {
        LocalLibraryManagerDialog(
            activity = activity,
            onDismiss = { state.showManager = false },
            onCountChanged = { state.count = it },
        )
    }
}
