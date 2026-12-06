package com.notificationmanager.app.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.NotificationsPaused
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.R
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.AppMeta
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.notificationmanager.app.model.EngineStatus
import com.notificationmanager.app.model.SuppressionGroup
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DesignTokens {
    val ScreenPadding = 16.dp
    val ListSpacing = 10.dp
    val CardPadding = 14.dp
    val CardShape = RoundedCornerShape(16.dp)
    val ButtonShape = RoundedCornerShape(10.dp)
    val ChipShape = RoundedCornerShape(6.dp)

    val StatusSafe = EmeraldPalette.StatusSafe
    val StatusWarning = EmeraldPalette.StatusWarning
    val StatusDanger = EmeraldPalette.StatusDanger
    val StatusInfo = EmeraldPalette.StatusInfo
    val StatusSleep = EmeraldPalette.StatusSleep
}

@Composable
fun FieldTrailingActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(28.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
fun CardActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = DesignTokens.ButtonShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 34.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CardTonalActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = DesignTokens.ButtonShape,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 34.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AppGroupSpoilerCard(
    appMeta: AppMeta,
    count: Int,
    accentColor: Color,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = DesignTokens.CardShape
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(DesignTokens.CardPadding),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIconBadge(drawable = appMeta.icon, size = 34.dp)

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appMeta.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (appMeta.label != appMeta.packageName) {
                        Text(
                            text = appMeta.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                MicroChip(text = "$count", accentColor = accentColor)

                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(if (isExpanded) R.string.action_collapse else R.string.action_expand),
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = DesignTokens.CardPadding,
                            end = DesignTokens.CardPadding,
                            bottom = DesignTokens.CardPadding
                        ),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.ListSpacing)
                ) {
                    HorizontalDivider()
                    content()
                }
            }
        }
    }
}

@Composable
fun AppIconBadge(drawable: Drawable?, size: Dp = 32.dp) {
    val bitmap: ImageBitmap? = remember(drawable) {
        drawable?.let {
            runCatching {
                val w = it.intrinsicWidth.takeIf { width -> width > 0 } ?: 64
                val h = it.intrinsicHeight.takeIf { height -> height > 0 } ?: 64
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                it.setBounds(0, 0, canvas.width, canvas.height)
                it.draw(canvas)
                bmp.asImageBitmap()
            }.getOrNull()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(DesignTokens.ChipShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(DesignTokens.ChipShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Android,
                contentDescription = null,
                modifier = Modifier.size(size * 0.6f),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
fun MicroChip(
    text: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    monospace: Boolean = false
) {
    Surface(
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        shape = DesignTokens.ChipShape
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.Medium,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun EngineStatusHeader(
    status: EngineStatus,
    engine: NotificationEngine? = null,
    repository: AppRepository? = null,
    onOpenSettingsTab: (() -> Unit)? = null,
    onOpenShadeTab: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val effectiveRepo = remember(repository) { repository ?: AppRepository.getInstance(context) }
    val effectiveEngine = remember(engine, effectiveRepo) { engine ?: NotificationEngine(context, effectiveRepo) }
    val isExpanded by effectiveRepo.permissionsSpoilerExpandedFlow.collectAsState()
    var isSwitchBusy by remember { mutableStateOf(false) }
    var localDaemonEnabled by remember(status.isDaemonEnabled) { mutableStateOf(status.isDaemonEnabled) }
    val effectiveStatus = remember(status, localDaemonEnabled) {
        status.copy(isDaemonEnabled = localDaemonEnabled)
    }
    val daemonRamText = remember(status.isDaemonActive) {
        if (!status.isDaemonActive) "~12"
        else {
            val targetProcess = context.packageName
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val pid = am?.runningAppProcesses?.firstOrNull { it.processName == targetProcess }?.pid
            val pssKb = if (pid != null && pid > 0) {
                am.getProcessMemoryInfo(intArrayOf(pid)).firstOrNull()?.totalPss ?: 0
            } else 0
            if (pssKb > 0) "${(pssKb / 1024).coerceAtLeast(1)}" else "~12"
        }
    }
    val notifAccent = when {
        !effectiveStatus.isDaemonEnabled -> DesignTokens.StatusWarning
        !effectiveStatus.isNotifAccessGranted -> DesignTokens.StatusDanger
        else -> DesignTokens.StatusSafe
    }
    val shizukuAccent = if (effectiveStatus.isShizukuReady) DesignTokens.StatusInfo else DesignTokens.StatusDanger
    val hasCriticalMissing = !effectiveStatus.isNotifAccessGranted || !effectiveStatus.isShizukuReady
    val hasWarningMissing = !effectiveStatus.isDaemonEnabled || !effectiveStatus.isBatteryUnrestricted
    val spoilerAccent = when {
        hasCriticalMissing -> DesignTokens.StatusDanger
        hasWarningMissing -> DesignTokens.StatusWarning
        else -> DesignTokens.StatusSafe
    }
    val spoilerTitleRes = when {
        hasCriticalMissing -> R.string.perm_spoiler_error
        hasWarningMissing -> R.string.perm_spoiler_warn
        else -> R.string.perm_spoiler_ok
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesignTokens.CardShape,
        color = spoilerAccent.copy(alpha = if (hasCriticalMissing || hasWarningMissing) 0.14f else 0.08f),
        border = BorderStroke(
            width = if (hasCriticalMissing || hasWarningMissing) 1.5.dp else 1.dp,
            color = spoilerAccent.copy(alpha = if (hasCriticalMissing || hasWarningMissing) 0.7f else 0.4f)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { effectiveRepo.setPermissionsSpoilerExpanded(!isExpanded) }
                    .padding(horizontal = DesignTokens.CardPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = when {
                        hasCriticalMissing -> Icons.Default.ErrorOutline
                        hasWarningMissing -> Icons.Default.WarningAmber
                        else -> Icons.Default.VerifiedUser
                    },
                    contentDescription = null,
                    tint = spoilerAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(spoilerTitleRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = spoilerAccent,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(if (isExpanded) R.string.action_collapse else R.string.action_expand),
                    tint = spoilerAccent,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = DesignTokens.CardPadding,
                            end = DesignTokens.CardPadding,
                            bottom = DesignTokens.CardPadding
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesignTokens.CardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = DesignTokens.CardPadding, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.daemon_switch_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (effectiveStatus.isDaemonEnabled)
                            stringResource(R.string.daemon_switch_on)
                        else
                            stringResource(R.string.daemon_switch_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = localDaemonEnabled,
                    enabled = !isSwitchBusy,
                    onCheckedChange = { checked ->
                        isSwitchBusy = true
                        localDaemonEnabled = checked
                        effectiveEngine.setDaemonComponentEnabled(checked)
                        effectiveEngine.notifyPermissionChanged()
                        scope.launch {
                            delay(300)
                            effectiveEngine.notifyPermissionChanged()
                            delay(700)
                            effectiveEngine.notifyPermissionChanged()
                            isSwitchBusy = false
                        }
                    }
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onOpenSettingsTab != null) Modifier.clickable { onOpenSettingsTab() } else Modifier),
            shape = DesignTokens.CardShape,
            color = notifAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, notifAccent.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = DesignTokens.CardPadding, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = when {
                        !effectiveStatus.isDaemonEnabled -> Icons.Default.NotificationsPaused
                        !effectiveStatus.isNotifAccessGranted -> Icons.Default.NotificationsOff
                        else -> Icons.Default.NotificationsActive
                    },
                    contentDescription = null,
                    tint = notifAccent,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            !effectiveStatus.isDaemonEnabled -> stringResource(R.string.perm_notif_paused_title)
                            !effectiveStatus.isNotifAccessGranted -> stringResource(R.string.notif_access_denied)
                            else -> stringResource(R.string.notif_access_granted)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = notifAccent
                    )
                    Text(
                        text = when {
                            !effectiveStatus.isDaemonEnabled && effectiveStatus.isNotifAccessGranted -> stringResource(R.string.perm_notif_paused_sub)
                            !effectiveStatus.isDaemonEnabled -> stringResource(R.string.perm_notif_paused_no_access_sub)
                            !effectiveStatus.isNotifAccessGranted -> stringResource(R.string.perm_notif_inactive_sub)
                            else -> stringResource(R.string.perm_notif_active_sub, daemonRamText)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (effectiveStatus.isDaemonEnabled) {
                    FilledTonalButton(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        shape = DesignTokens.ButtonShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
                    ) {
                        Text(
                            text = if (effectiveStatus.isNotifAccessGranted)
                                stringResource(R.string.action_change)
                            else
                                stringResource(R.string.action_grant),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onOpenShadeTab != null) Modifier.clickable { onOpenShadeTab() } else Modifier),
            shape = DesignTokens.CardShape,
            color = shizukuAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, shizukuAccent.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = DesignTokens.CardPadding, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (effectiveStatus.isShizukuReady) Icons.Default.VerifiedUser else Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = shizukuAccent,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (effectiveStatus.isShizukuReady) stringResource(R.string.shizuku_status_granted) else stringResource(R.string.shizuku_status_denied),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = shizukuAccent
                    )
                    Text(
                        text = if (effectiveStatus.isShizukuReady) stringResource(R.string.perm_shizuku_active_sub) else stringResource(R.string.perm_shizuku_inactive_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = {
                        if (effectiveStatus.isShizukuReady) {
                            val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                            if (launch != null) context.startActivity(launch)
                        } else {
                            val ping = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                            if (ping) {
                                runCatching { Shizuku.requestPermission(1001) }.onFailure {
                                    Toast.makeText(context, context.getString(R.string.shizuku_not_running_toast), Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                Toast.makeText(context, context.getString(R.string.shizuku_not_running_toast), Toast.LENGTH_SHORT).show()
                                val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                                if (launch != null) {
                                    context.startActivity(launch)
                                } else {
                                    Toast.makeText(context, context.getString(R.string.shizuku_not_installed_toast), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    shape = DesignTokens.ButtonShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
                ) {
                    Text(
                        text = if (effectiveStatus.isShizukuReady) stringResource(R.string.action_change) else stringResource(R.string.action_grant),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        if (effectiveStatus.isDaemonEnabled && !effectiveStatus.isBatteryUnrestricted) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesignTokens.CardShape,
                color = DesignTokens.StatusWarning.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DesignTokens.StatusWarning.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = DesignTokens.CardPadding, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryAlert,
                        contentDescription = null,
                        tint = DesignTokens.StatusWarning,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.battery_warning_text),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(intent) }.onFailure {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                )
                            }
                        },
                        shape = DesignTokens.ButtonShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 28.dp)
                    ) {
                        Text(stringResource(R.string.action_allow), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
                }
            }
        }
    }
}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationPassportCard(
    number: Int,
    item: ActiveNotificationItem,
    snoozeDurationText: String,
    onSnoozeClick: () -> Unit,
    onRegexClick: () -> Unit,
    onRemoveHistoryClick: (() -> Unit)? = null
) {
    val isSafe = item.group == SuppressionGroup.SYS_SNOOZE
    val borderAccent = when {
        item.isOnlyInHistory -> MaterialTheme.colorScheme.outline
        isSafe -> DesignTokens.StatusSleep
        else -> DesignTokens.StatusWarning
    }
    var showRawKey by remember(item.key) { mutableStateOf(false) }
    var showForceSnoozeDialog by remember(item.key) { mutableStateOf(false) }
    val timeText = remember(item.timestamp) {
        if (item.timestamp > 0L) {
            SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(item.timestamp))
        } else ""
    }

    if (showForceSnoozeDialog) {
        AlertDialog(
            onDismissRequest = { showForceSnoozeDialog = false },
            icon = { Icon(Icons.Default.WarningAmber, contentDescription = null, tint = DesignTokens.StatusWarning) },
            title = { Text(stringResource(R.string.force_snooze_dialog_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.force_snooze_dialog_body, snoozeDurationText), style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                Button(
                    onClick = { showForceSnoozeDialog = false; onSnoozeClick() },
                    colors = ButtonDefaults.buttonColors(containerColor = DesignTokens.StatusWarning, contentColor = Color.Black),
                    shape = DesignTokens.ButtonShape
                ) {
                    Text(stringResource(R.string.action_force_snooze_confirm, snoozeDurationText), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showForceSnoozeDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesignTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (item.isOnlyInHistory) 0.42f else 0.72f),
        border = BorderStroke(1.dp, borderAccent.copy(alpha = 0.65f))
    ) {
        Column(modifier = Modifier.padding(DesignTokens.CardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FlowRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MicroChip(text = "#$number • ID:${item.shortId}", accentColor = DesignTokens.StatusInfo, monospace = true)
                    if (item.isOnlyInHistory) {
                        MicroChip(
                            text = stringResource(R.string.badge_history_only),
                            accentColor = MaterialTheme.colorScheme.tertiary
                        )
                        if (timeText.isNotEmpty()) {
                            MicroChip(
                                text = timeText,
                                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                monospace = true
                            )
                        }
                    }
                    item.flagChips.forEach { flag ->
                        val isChannel = flag.startsWith("ch:")
                        val chipText = if (isChannel) stringResource(R.string.label_channel_fmt, flag.removePrefix("ch:")) else flag
                        val chipColor = when {
                            isChannel -> MaterialTheme.colorScheme.secondary
                            flag == "SYS_UI" || flag == "SYS_DND" -> DesignTokens.StatusSleep
                            flag == "NONE" -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> DesignTokens.StatusSleep
                        }
                        MicroChip(text = chipText, accentColor = chipColor, monospace = true)
                    }
                    val hasCategory = item.category.isNotBlank() && item.category != "\u2014" && item.category != "-" && item.category.lowercase() != "none"
                    if (hasCategory) {
                        MicroChip(
                            text = stringResource(R.string.label_category_fmt, item.category),
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            monospace = true
                        )
                    }
                    if (!isSafe && !item.isOnlyInHistory) MicroChip(text = "Snooze ⚠", accentColor = DesignTokens.StatusWarning)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showRawKey = !showRawKey }, modifier = Modifier.size(26.dp)) {
                        Icon(
                            if (showRawKey) Icons.Default.KeyOff else Icons.Default.Key,
                            contentDescription = stringResource(R.string.action_show_raw_key),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.isOnlyInHistory && onRemoveHistoryClick != null) {
                        IconButton(onClick = onRemoveHistoryClick, modifier = Modifier.size(26.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_remove_history_item),
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(visible = showRawKey) {
                Surface(shape = DesignTokens.ChipShape, color = MaterialTheme.colorScheme.surface) {
                    Text(stringResource(R.string.label_key_fmt, item.key), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(item.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }

            if (item.isOnlyInHistory) {
                CardTonalActionButton(
                    text = stringResource(R.string.to_rule_builder),
                    icon = Icons.Default.FilterAlt,
                    onClick = onRegexClick
                )
            } else if (isSafe) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CardActionButton(
                        text = stringResource(R.string.snooze_for_duration, snoozeDurationText),
                        icon = Icons.Default.Snooze,
                        onClick = onSnoozeClick
                    )
                    CardTonalActionButton(
                        text = stringResource(R.string.to_rule_builder),
                        icon = Icons.Default.FilterAlt,
                        onClick = onRegexClick
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { showForceSnoozeDialog = true },
                        shape = DesignTokens.ButtonShape,
                        border = BorderStroke(1.dp, DesignTokens.StatusWarning.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                    ) {
                        Icon(
                            Icons.Default.Snooze,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = DesignTokens.StatusWarning
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_force_snooze),
                            style = MaterialTheme.typography.labelMedium,
                            color = DesignTokens.StatusWarning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    CardTonalActionButton(
                        text = stringResource(R.string.to_rule_builder),
                        icon = Icons.Default.FilterAlt,
                        onClick = onRegexClick
                    )
                }
            }
        }
    }
}

