package com.ciallo.hyperbackground.ui.pages.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.MainActivity
import com.ciallo.hyperbackground.ui.components.AppActionTextButton as TextButton
import com.ciallo.hyperbackground.ui.components.AppDialog
import com.ciallo.hyperbackground.util.RootShell
import kotlin.concurrent.thread
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.theme.LocalDismissState

@Composable
fun RestartScopesDialog(
    activity: MainActivity,
    targets: List<String>,
    show: Boolean,
    onDismissRequest: () -> Unit,
) {
    AppDialog(
        title = stringResource(R.string.restart_scope),
        summary = stringResource(R.string.restart_scope_confirm, targets.size),
        show = show,
        onDismissRequest = onDismissRequest,
    ) {
        val dismiss = LocalDismissState.current
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.cancel),
                onClick = { dismiss?.invoke() },
            )
            TextButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.confirm),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = {
                    dismiss?.invoke()
                    restartScopes(activity, targets)
                },
            )
        }
    }
}

private fun restartScopes(activity: MainActivity, packages: List<String>) {
    android.widget.Toast.makeText(activity, R.string.root_requested, android.widget.Toast.LENGTH_SHORT).show()
    thread {
        val success = packages.map { runCatching { RootShell.run("am force-stop $it").success }.getOrDefault(false) }.all { it }
        // com.android.phone 是常驻电话进程，am force-stop 有时无法彻底结束，
        // 追加一次按进程名 kill 兜底，确保它被真正重启以重新加载配置。
        // 只在电话进程确实在重启名单里时才兜底，避免杀掉用户已关闭的作用域。
        if (BackgroundContract.PACKAGE_PHONE in packages) {
            runCatching { RootShell.run("pkill -9 -f ${BackgroundContract.PACKAGE_PHONE}") }
        }
        activity.runOnUiThread {
            android.widget.Toast.makeText(
                activity,
                if (success) R.string.scope_restarted else R.string.root_unavailable,
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
}
