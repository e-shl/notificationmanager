package com.notificationmanager.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.R
import rikka.shizuku.Shizuku

@Composable
fun ShizukuStatusCard(isShizukuReady: Boolean) {
    val context = LocalContext.current
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = DesignTokens.CardShape) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(DesignTokens.CardPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isShizukuReady) {
                    stringResource(R.string.shizuku_status_granted)
                } else {
                    stringResource(R.string.shizuku_status_denied)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isShizukuReady) DesignTokens.StatusSafe else DesignTokens.StatusDanger,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = {
                    if (isShizukuReady) {
                        val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                        if (launch != null) context.startActivity(launch)
                    } else {
                        val ping = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                        if (ping) {
                            runCatching { Shizuku.requestPermission(1001) }
                        } else {
                            val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                            if (launch != null) context.startActivity(launch)
                            else runCatching { Shizuku.requestPermission(1001) }
                        }
                    }
                },
                shape = DesignTokens.ButtonShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
            ) {
                Text(
                    text = if (isShizukuReady) stringResource(R.string.action_change) else stringResource(R.string.action_grant),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
