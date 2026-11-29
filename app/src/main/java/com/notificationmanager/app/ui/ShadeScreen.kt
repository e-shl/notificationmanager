package com.notificationmanager.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.notificationmanager.app.R
import com.notificationmanager.app.data.PrefsRepository
import com.notificationmanager.app.engine.HybridNotificationEngine
import com.notificationmanager.app.model.*
import com.notificationmanager.app.service.DaemonNotificationListener
import rikka.shizuku.Shizuku
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun ShadeScreen(
    engine: HybridNotificationEngine,
    onNavigateToRegex: (pkg: String, title: String?, text: String?, defaultAction: RuleAction) -> Unit,
    onOpenSettingsTab: () -> Unit,
    onOpenSnoozedTab: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeList by remember { mutableStateOf<List<ActiveNotificationItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf(engine.getEngineStatus()) }
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }

    fun refresh() {
        scope.launch {
            isLoading = true
            engineStatus = engine.getEngineStatus()
            activeList = engine.getActiveNotifications()
            isLoading = false
        }
    }

    val permVer by engine.permissionVersion.collectAsState()
    LaunchedEffect(permVer) { refresh() }

    val safeGrouped = remember(activeList) {
        activeList.filter { it.group == SuppressionGroup.SYS_SNOOZE }.groupBy { it.packageName }
    }
    val unsafeGrouped = remember(activeList) {
        activeList.filter { it.group == SuppressionGroup.REGEX_CANCEL }.groupBy { it.packageName }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = DesignTokens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.ListSpacing),
        contentPadding = PaddingValues(top = DesignTokens.ScreenPadding, bottom = 16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.shade_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = onOpenSnoozedTab,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Snooze,
                            contentDescription = stringResource(R.string.action_snooze_registry),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { refresh() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        item {
            EngineStatusHeader(status = engineStatus, onOpenSettingsTab = onOpenSettingsTab)
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = DesignTokens.CardShape) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(DesignTokens.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (engineStatus.isShizukuReady) stringResource(R.string.shizuku_status_granted) else stringResource(R.string.shizuku_status_denied),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (engineStatus.isShizukuReady) DesignTokens.StatusSafe else DesignTokens.StatusDanger,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            if (engineStatus.isShizukuReady) {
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
                            text = if (engineStatus.isShizukuReady) stringResource(R.string.action_change) else stringResource(R.string.action_grant),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        if (isLoading) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        item {
            val totalSafe = safeGrouped.values.sumOf { it.size }
            Text(
                text = stringResource(R.string.shade_safe_header, totalSafe, engine.getSnoozePeriodText()),
                style = MaterialTheme.typography.labelLarge,
                color = DesignTokens.StatusSafe,
                fontWeight = FontWeight.Bold
            )
        }

        if (safeGrouped.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.shade_safe_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            safeGrouped.forEach { (pkg, itemsForPkg) ->
                item(key = "safe_$pkg") {
                    val spoilerKey = "safe_$pkg"
                    val isExpanded = expandedMap[spoilerKey] ?: (itemsForPkg.size == 1)
                    AppSpoilerGroup(
                        appMeta = engine.getAppMeta(pkg),
                        items = itemsForPkg,
                        isSafeGroup = true,
                        isExpanded = isExpanded,
                        snoozeDurationText = engine.getSnoozePeriodText(),
                        onToggle = { expandedMap[spoilerKey] = !isExpanded },
                        onSnoozeAllClick = {
                            scope.launch {
                                itemsForPkg.forEach { engine.snoozeForOneYear(it) }
                                refresh()
                            }
                        },
                        onSnoozeClick = { item ->
                            scope.launch {
                                engine.snoozeForOneYear(item)
                                refresh()
                            }
                        },
                        onRegexClick = { t, b -> onNavigateToRegex(pkg, t, b, RuleAction.SNOOZE_100Y) }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            val totalUnsafe = unsafeGrouped.values.sumOf { it.size }
            Text(
                text = stringResource(R.string.shade_unsafe_header, totalUnsafe),
                style = MaterialTheme.typography.labelLarge,
                color = DesignTokens.StatusWarning,
                fontWeight = FontWeight.Bold
            )
        }

        if (unsafeGrouped.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.shade_unsafe_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            unsafeGrouped.forEach { (pkg, itemsForPkg) ->
                item(key = "unsafe_$pkg") {
                    val spoilerKey = "unsafe_$pkg"
                    val isExpanded = expandedMap[spoilerKey] ?: false
                    AppSpoilerGroup(
                        appMeta = engine.getAppMeta(pkg),
                        items = itemsForPkg,
                        isSafeGroup = false,
                        isExpanded = isExpanded,
                        snoozeDurationText = engine.getSnoozePeriodText(),
                        onToggle = { expandedMap[spoilerKey] = !isExpanded },
                        onSnoozeAllClick = {},
                        onSnoozeClick = { item ->
                            scope.launch {
                                engine.snoozeForOneYear(item)
                                refresh()
                            }
                        },
                        onRegexClick = { t, b -> onNavigateToRegex(pkg, t, b, RuleAction.DISMISS) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppSpoilerGroup(
    appMeta: AppMeta,
    items: List<ActiveNotificationItem>,
    isSafeGroup: Boolean,
    isExpanded: Boolean,
    snoozeDurationText: String,
    onToggle: () -> Unit,
    onSnoozeAllClick: () -> Unit,
    onSnoozeClick: (ActiveNotificationItem) -> Unit,
    onRegexClick: (String?, String?) -> Unit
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

                MicroChip(
                    text = "${items.size}",
                    accentColor = if (isSafeGroup) DesignTokens.StatusSafe else DesignTokens.StatusWarning
                )

                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) stringResource(R.string.action_collapse) else stringResource(R.string.action_expand),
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

                    if (isSafeGroup && items.size > 1) {
                        Button(
                            onClick = onSnoozeAllClick,
                            shape = DesignTokens.ButtonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                        ) {
                            Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.snooze_all_app, items.size),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else if (!isSafeGroup) {
                        FilledTonalButton(
                            onClick = { onRegexClick(null, null) },
                            shape = DesignTokens.ButtonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                        ) {
                            Icon(Icons.Default.FilterAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.create_rule_for_app, appMeta.label),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    items.forEachIndexed { idx, item ->
                        NotificationPassportCard(
                            number = idx + 1,
                            item = item,
                            snoozeDurationText = snoozeDurationText,
                            onSnoozeClick = { onSnoozeClick(item) },
                            onRegexClick = {
                                val t = item.title.takeIf { !it.startsWith("(") }.orEmpty().ifBlank { null }
                                val b = item.text.takeIf { !it.startsWith("(") }.orEmpty().ifBlank { null }
                                onRegexClick(t, b)
                            }
                        )
                    }
                }
            }
        }
    }
}
