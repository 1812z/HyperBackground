package com.ciallo.hyperbackground.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme



@Composable
internal fun PreferenceTitleWithBadge(
    title: String,
    summary: String?,
    enabled: Boolean,
    titleBadge: (@Composable () -> Unit)?,
    singleLine: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.onBackground else colors.disabledOnSecondaryVariant,
            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
            overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
        )
        titleBadge?.invoke()
    }
    if (summary != null) {
        Text(
            text = summary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = if (enabled) colors.onSurfaceVariantSummary else colors.disabledOnSecondaryVariant,
        )
    }
}
