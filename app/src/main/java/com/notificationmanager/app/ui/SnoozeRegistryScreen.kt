package com.notificationmanager.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.notificationmanager.app.R
import com.notificationmanager.app.data.BackupManager
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.engine.NotificationListenerEntry
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.RuleDraftSeed
import com.notificationmanager.app.model.SnoozedBackupEntry
import com.notificationmanager.app.model.SnoozedNotificationItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnoozeRegistryScreen(
    engine: NotificationEngine,
    repository: AppRepository,
    onNavigateToRegex: (RuleDraftSeed) -> Unit = {},
    onOpenSettingsTab: () -> Unit,
    onOpenShadeTab: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val backupManager = remember(repository) { BackupManager(repository) }
    val scope = rememberCoroutineScope()
    var snoozedList by remember { mutableStateOf<List<SnoozedNotificationItem>>(emptyList()) }
    var allListeners by remember { mutableStateOf<List<NotificationListenerEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var engineStatus by remember { mutableStateOf(engine.getEngineStatus()) }

    var pendingMissingQueue by remember { mutableStateOf<List<SnoozedBackupEntry>>(emptyList()) }
    var createdRulesCount by remember { mutableIntStateOf(0) }

    val rules by repository.rulesFlow.collectAsState()
    val trustedPackages by repository.trustedListenersFlow.collectAsState()
    val snoozeRules = remember(rules) { rules.filter { it.action == RuleAction.SNOOZE_100Y && it.enabled } }
    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()) }

    fun refresh() {
        scope.launch {
            isLoading = true
            engineStatus = engine.getEngineStatus()
            allListeners = engine.getAllNotificationListeners()
            snoozedList = engine.getSnoozedNotifications()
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

    fun processSnoozedRestore(rawJson: String) {
        scope.launch {
            val result = runCatching { backupManager.importUnifiedJson(rawJson) }.getOrNull()
            if (result == null) {
                Toast.makeText(context, context.getString(R.string.backup_invalid_json), Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (result.rulesImported > 0 || result.rulesSkippedDuplicates > 0) {
                Toast.makeText(
                    context,
                    context.getString(R.string.backup_import_result, result.rulesImported, result.rulesSkippedDuplicates),
                    Toast.LENGTH_SHORT
                ).show()
            }
            val activeNow = engine.getActiveNotifications()
            val missing = mutableListOf<SnoozedBackupEntry>()
            for (entry in result.snoozedEntries) {
                val rule = backupManager.findMatchingSnoozeRule(entry)
                if (rule == null) {
                    missing.add(entry)
                } else {
                    activeNow.filter {
                        it.packageName == entry.packageName &&
                                (entry.title.isBlank() || it.title.contains(entry.title, ignoreCase = true))
                    }.forEach { engine.snoozeForOneYear(it) }
                }
            }
            createdRulesCount = 0
            if (missing.isNotEmpty()) {
                pendingMissingQueue = missing
            } else {
                if (result.snoozedEntries.isNotEmpty()) {
                    Toast.makeText(context, context.getString(R.string.snooze_restore_done, 0), Toast.LENGTH_SHORT).show()
                }
                refresh()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = backupManager.exportUnifiedJson(snoozedList, engine.getActiveNotifications())
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    Toast.makeText(context, context.getString(R.string.backup_exported_ok), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull().orEmpty()
            if (raw.isNotBlank()) processSnoozedRestore(raw)
        }
    }

    val currentMissing = pendingMissingQueue.firstOrNull()
    if (currentMissing != null) {
        val meta = engine.getAppMeta(currentMissing.packageName)
        AlertDialog(
            onDismissRequest = {
                val next = pendingMissingQueue.drop(1)
                pendingMissingQueue = next
                if (next.isEmpty()) {
                    Toast.makeText(context, context.getString(R.string.snooze_restore_done, createdRulesCount), Toast.LENGTH_SHORT).show()
                    refresh()
                }
            },
            title = { Text(stringResource(R.string.snooze_restore_missing_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    stringResource(
                        R.string.snooze_restore_missing_body,
                        currentMissing.title.ifBlank { meta.label },
                        currentMissing.packageName
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        backupManager.createRuleFromSnoozedEntry(currentMissing)
                        createdRulesCount++
                        scope.launch {
                            engine.getActiveNotifications().filter {
                                it.packageName == currentMissing.packageName &&
                                        (currentMissing.title.isBlank() || it.title.contains(currentMissing.title, ignoreCase = true))
                            }.forEach { engine.snoozeForOneYear(it) }
                            val next = pendingMissingQueue.drop(1)
                            pendingMissingQueue = next
                            if (next.isEmpty()) {
                                Toast.makeText(context, context.getString(R.string.snooze_restore_done, createdRulesCount), Toast.LENGTH_SHORT).show()
                                refresh()
                            }
                        }
                    },
                    shape = DesignTokens.ButtonShape
                ) {
                    Text(stringResource(R.string.action_create_rule_sig))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val next = pendingMissingQueue.drop(1)
                        pendingMissingQueue = next
                        if (next.isEmpty()) {
                            Toast.makeText(context, context.getString(R.string.snooze_restore_done, createdRulesCount), Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_skip))
                }
            }
        )
    }

    val permVer by engine.permissionVersion.collectAsState()
    LaunchedEffect(permVer) { refresh() }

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
                    text = stringResource(R.string.snoozed_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                    BackupOverflowMenu(
                        onExportFile = { exportLauncher.launch("notification_manager_backup.json") },
                        onImportFile = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        onCopyClipboard = {
                            scope.launch {
                                val json = backupManager.exportUnifiedJson(snoozedList, engine.getActiveNotifications())
                                clipboard.setText(AnnotatedString(json))
                                Toast.makeText(context, context.getString(R.string.backup_copied_ok), Toast.LENGTH_SHORT).show()
                            }
                        },
                        onPasteClipboard = {
                            val raw = clipboard.getText()?.text.orEmpty()
                            if (raw.isNotBlank()) processSnoozedRestore(raw)
                        }
                    )
                }
            }
        }

        item {
            EngineStatusHeader(status = engineStatus, engine = engine, repository = repository, onOpenSettingsTab = onOpenSettingsTab, onOpenShadeTab = onOpenShadeTab)
        }

        if (isLoading) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        item {
            ListenersSpoilerCard(
                allListeners = allListeners,
                trustedPackages = trustedPackages,
                onSetTrusted = { pkg, trusted -> repository.setListenerTrusted(pkg, trusted) }
            )
        }

        item {
            Text(
                text = stringResource(R.string.snoozed_timeline_header, snoozedList.size),
                style = MaterialTheme.typography.labelLarge,
                color = DesignTokens.StatusSleep,
                fontWeight = FontWeight.Bold
            )
        }

        if (snoozedList.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.snoozed_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(snoozedList, key = { it.key }) { item ->
                val meta = engine.getAppMeta(item.packageName)
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DesignTokens.CardShape
                ) {
                    Column(
                        modifier = Modifier.padding(DesignTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppIconBadge(drawable = meta.icon, size = 32.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = meta.label,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${item.packageName} • ID:${item.shortId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val isForced = remember(item.key) { engine.isForceSnoozedKey(item.key) }
                            MicroChip(
                                text = stringResource(if (isForced) R.string.badge_force_sleeping else R.string.badge_sleeping),
                                accentColor = if (isForced) DesignTokens.StatusWarning else DesignTokens.StatusSleep
                            )
                        }

                        val matchedRuleIdx = remember(item.packageName, snoozeRules) {
                            snoozeRules.indexOfFirst { it.packageName == "*" || it.packageName == item.packageName }
                        }
                        val matchedRule = snoozeRules.getOrNull(matchedRuleIdx)

                        val hasCategory = item.category.isNotBlank() &&
                            item.category != "\u2014" &&
                            item.category != "-" &&
                            item.category.lowercase() != "none"

                        if (item.untilMillis > 0L || matchedRule != null || item.channelId.isNotBlank() || hasCategory) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (item.channelId.isNotBlank()) {
                                    MicroChip(
                                        text = stringResource(R.string.label_channel_fmt, item.channelId),
                                        accentColor = MaterialTheme.colorScheme.secondary,
                                        monospace = true
                                    )
                                }
                                if (hasCategory) {
                                    MicroChip(
                                        text = stringResource(R.string.label_category_fmt, item.category),
                                        accentColor = MaterialTheme.colorScheme.tertiary,
                                        monospace = true
                                    )
                                }
                                if (matchedRule != null) {
                                    Surface(
                                        shape = DesignTokens.ChipShape,
                                        color = DesignTokens.StatusSleep.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, DesignTokens.StatusSleep.copy(alpha = 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Shield,
                                                contentDescription = null,
                                                tint = DesignTokens.StatusSleep,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "#${matchedRuleIdx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                color = DesignTokens.StatusSleep
                                            )
                                        }
                                    }
                                }
                                if (item.untilMillis > 0L) {
                                    MicroChip(
                                        text = stringResource(R.string.wakeup_time, dateFormat.format(Date(item.untilMillis))),
                                        accentColor = DesignTokens.StatusSafe,
                                        monospace = true
                                    )
                                }
                            }
                        }

                        if (item.title.isNotBlank() || item.text.isNotBlank()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (item.title.isNotBlank()) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (item.text.isNotBlank()) {
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3
                                    )
                                }
                            }
                        }

                        Text(
                            text = stringResource(R.string.label_key_fmt, item.key),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FilledTonalButton(
                            onClick = {
                                onNavigateToRegex(
                                    RuleDraftSeed(
                                        packageName = item.packageName,
                                        title = item.title,
                                        text = item.text,
                                        channelId = item.channelId,
                                        key = item.key,
                                        category = item.category.takeIf { hasCategory }.orEmpty(),
                                        defaultAction = RuleAction.SNOOZE_100Y
                                    )
                                )
                            },
                            shape = DesignTokens.ButtonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                        ) {
                            Icon(Icons.Default.FilterAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.to_rule_builder),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        if (matchedRule != null) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val woken = engine.deleteRuleAndWakeSnoozed(matchedRule)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.rule_deleted_woken, woken),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        refresh()
                                    }
                                },
                                shape = DesignTokens.ButtonShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_delete_rule_and_wake, matchedRuleIdx + 1),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        engine.wakeUpNotification(item.key)
                                        refresh()
                                    }
                                },
                                shape = DesignTokens.ButtonShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                            ) {
                                Icon(Icons.Default.AlarmOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_wakeup), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListenersSpoilerCard(
    allListeners: List<NotificationListenerEntry>,
    trustedPackages: Set<String>,
    onSetTrusted: (String, Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val untrusted = remember(allListeners, trustedPackages) { allListeners.filter { !it.isSystem && it.packageName !in trustedPackages } }
    val trusted = remember(allListeners, trustedPackages) { allListeners.filter { !it.isSystem && it.packageName in trustedPackages } }
    val system = remember(allListeners) { allListeners.filter { it.isSystem } }
    val spoilerCount = trusted.size + system.size
    val accent = if (untrusted.isEmpty()) DesignTokens.StatusSafe else DesignTokens.StatusWarning
    val sysColor = MaterialTheme.colorScheme.tertiary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesignTokens.CardShape,
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(DesignTokens.CardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Radar, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.third_party_listeners, untrusted.size), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            }
            if (untrusted.isEmpty()) {
                Text(stringResource(R.string.third_party_listeners_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                untrusted.forEach { item ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("• ${item.formatDisplay()}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = DesignTokens.StatusWarning, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onSetTrusted(item.packageName, true) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = stringResource(R.string.action_trust_listener), tint = DesignTokens.StatusSafe, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (spoilerCount > 0) {
                HorizontalDivider(color = accent.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.listeners_spoiler_toggle, spoilerCount), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
                if (expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (trusted.isNotEmpty()) {
                            Text(stringResource(R.string.trusted_listeners_sub, trusted.size), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = DesignTokens.StatusSafe)
                            trusted.forEach { item ->
                                val line = remember(item) { "• ${item.formatDisplay()}" }
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = DesignTokens.StatusSafe, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onSetTrusted(item.packageName, false) }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.RemoveCircleOutline, contentDescription = stringResource(R.string.action_untrust_listener), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        if (system.isNotEmpty()) {
                            Text(stringResource(R.string.system_listeners_sub, system.size), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = sysColor, modifier = Modifier.padding(top = if (trusted.isNotEmpty()) 4.dp else 0.dp))
                            system.forEach { item ->
                                val line = remember(item) { "• ${item.formatDisplay()}" }
                                Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = sysColor)
                            }
                        }
                    }
                }
            }
        }
    }
}