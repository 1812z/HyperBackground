package com.ciallo.hyperbackground.ui.features.random

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.rotation.RandomBackgroundFetcher
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import com.ciallo.hyperbackground.ui.components.AppActionTextButton as TextButton
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ciallo.hyperbackground.ui.components.AppDialog



@Composable
internal fun LocalLibraryClearDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppDialog(
        title = stringResource(R.string.random_local_clear),
        summary = stringResource(R.string.random_local_clear_confirm),
        show = true,
        onDismissRequest = onDismiss,
    ) {
        val dismiss = LocalDismissState.current
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            )
            TextButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.confirm),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    onConfirm()
                    dismiss?.invoke()
                },
            )
        }
    }
}

@Composable
internal fun RandomApiDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var url by remember { mutableStateOf(initial) }
    AppDialog(
        title = stringResource(R.string.random_api_title),
        show = true,
        onDismissRequest = onDismiss,
    ) {
        val dismiss = LocalDismissState.current
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.random_api_dialog_summary),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            RandomInputField(stringResource(R.string.api_address), url) { url = it }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.restore_default),
                    onClick = { url = RandomBackgroundFetcher.DEFAULT_API },
                )
                TextButton(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.save),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        onSave(url)
                        dismiss?.invoke()
                    },
                )
            }
        }
    }
}

@Composable
private fun RandomInputField(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
            )
        }
    }
}
