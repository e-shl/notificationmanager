package com.notificationmanager.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.notificationmanager.app.R
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.AppMeta
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.RuleDraftSeed
import com.notificationmanager.app.model.SuppressionGroup
import kotlinx.coroutines.launch

@Composable
fun ShadeScreen(
    engine: NotificationEngine,
    repository: AppRepository,
    onNavigateToRegex: (RuleDraftSeed) -> Unit,
    onOpenSettingsTab: () -> Unit,
    onOpenSnoozedTab: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var activeList by remember { mutableStateOf<List<ActiveNotificationItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showHistoryOnly by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf(engine.getEngineStatus()) }
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }
    val historyEntries by repository.historyFlow.collectAsState()

    val emptyTitle = stringResource(R.string.notif_empty_title)
    val emptyText = stringResource(R.string.notif_empty_text)

    fun refresh() {
        scope.launch {
            isLoading = true
            engineStatus = engine.getEngineStatus()
            activeList = engine.getActiveNotifications()
            isLoading = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permVer by engine.permissionVersion.collectAsState()
    LaunchedEffect(permVer) { refresh() }

    val activeKeys = remember(activeList) { activeList.mapTo(HashSet()) { it.key } }
    val historyOnlyItems = remember(historyEntries, activeKeys, emptyTitle, emptyText) {
        historyEntries
            .filter { it.key !in activeKeys }
            .map { NotificationClassifier.classifyFromHistory(it, emptyTitle, emptyText) }
    }

    val displayedItems = remember(activeList, historyOnlyItems, showHistoryOnly) {
        if (showHistoryOnly) activeList + historyOnlyItems else activeList
    }

    val safeGrouped = remember(displayedItems) {
        displayedItems.filter { it.group == SuppressionGroup.SYS_SNOOZE }.groupBy { it.packageName }
    }
    val unsafeGrouped = remember(displayedItems) {
        displayedItems.filter { it.group == SuppressionGroup.REGEX_CANCEL }.groupBy { it.packageName }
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
            EngineStatusHeader(status = engineStatus, engine = engine, repository = repository, onOpenSettingsTab = onOpenSettingsTab)
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = showHistoryOnly,
                    onClick = { showHistoryOnly = !showHistoryOnly },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.filter_history_only, historyOnlyItems.size),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
                if (historyEntries.isNotEmpty()) {
                    IconButton(
                        onClick = { repository.clearHistory() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = stringResource(R.string.action_clear_history),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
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
                color = DesignTokens.StatusSleep,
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
                    val activeItemsForPkg = itemsForPkg.filterNot { it.isOnlyInHistory }
                    AppSpoilerGroup(
                        appMeta = engine.getAppMeta(pkg),
                        items = itemsForPkg,
                        activeCount = activeItemsForPkg.size,
                        isSafeGroup = true,
                        isExpanded = isExpanded,
                        snoozeDurationText = engine.getSnoozePeriodText(),
                        onToggle = { expandedMap[spoilerKey] = !isExpanded },
                        onSnoozeAllClick = {
                            scope.launch {
                                activeItemsForPkg.forEach { engine.snoozeForOneYear(it) }
                                refresh()
                            }
                        },
                        onSnoozeClick = { item ->
                            scope.launch {
                                engine.snoozeForOneYear(item)
                                refresh()
                            }
                        },
                        onRegexClick = { t, b, ch, k, cat ->
                            onNavigateToRegex(RuleDraftSeed(pkg, t.orEmpty(), b.orEmpty(), ch.orEmpty(), k.orEmpty(), cat.orEmpty(), RuleAction.SNOOZE_100Y))
                        },
                        onRemoveHistoryClick = { item -> repository.removeHistoryEntry(item.key) }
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
                        activeCount = itemsForPkg.count { !it.isOnlyInHistory },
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
                        onRegexClick = { t, b, ch, k, cat ->
                            onNavigateToRegex(RuleDraftSeed(pkg, t.orEmpty(), b.orEmpty(), ch.orEmpty(), k.orEmpty(), cat.orEmpty(), RuleAction.DISMISS))
                        },
                        onRemoveHistoryClick = { item -> repository.removeHistoryEntry(item.key) }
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
    activeCount: Int,
    isSafeGroup: Boolean,
    isExpanded: Boolean,
    snoozeDurationText: String,
    onToggle: () -> Unit,
    onSnoozeAllClick: () -> Unit,
    onSnoozeClick: (ActiveNotificationItem) -> Unit,
    onRegexClick: (String?, String?, String?, String?, String?) -> Unit,
    onRemoveHistoryClick: (ActiveNotificationItem) -> Unit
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
                    accentColor = if (isSafeGroup) DesignTokens.StatusSleep else DesignTokens.StatusWarning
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

                    if (isSafeGroup && activeCount > 1) {
                        Button(
                            onClick = onSnoozeAllClick,
                            shape = DesignTokens.ButtonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                        ) {
                            Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.snooze_all_app, activeCount),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else if (!isSafeGroup) {
                        FilledTonalButton(
                            onClick = { onRegexClick(null, null, null, null, null) },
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
                                val ch = item.channelId.ifBlank { null }
                                val k = item.key.ifBlank { null }
                                val cat = item.category.takeIf { it.isNotBlank() && it != "\u2014" && it != "-" && it.lowercase() != "none" }
                                onRegexClick(t, b, ch, k, cat)
                            },
                            onRemoveHistoryClick = { onRemoveHistoryClick(item) }
                        )
                    }
                }
            }
        }
    }
}