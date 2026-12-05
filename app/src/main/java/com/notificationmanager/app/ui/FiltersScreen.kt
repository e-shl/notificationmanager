package com.notificationmanager.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.notificationmanager.app.R
import com.notificationmanager.app.data.BackupManager
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.model.*
import com.notificationmanager.app.service.DaemonNotificationListener
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun FiltersScreen(
    engine: NotificationEngine,
    repository: AppRepository,
    preselectedPackage: String?,
    preselectedTitle: String?,
    preselectedText: String?,
    preselectedAction: RuleAction = RuleAction.DISMISS,
    triggerId: Int = 0,
    externalHighlightRuleId: String? = null,
    onOpenShadeTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val backupManager = remember(repository) { BackupManager(repository) }
    val snoozePeriodText = remember { engine.getSnoozePeriodText() }

    val permVer by engine.permissionVersion.collectAsState()
    var engineStatus by remember(permVer) { mutableStateOf(engine.getEngineStatus()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                engineStatus = engine.getEngineStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val rules by repository.rulesFlow.collectAsState()
    val historyEntries by repository.historyFlow.collectAsState()
    val hasTestInHistory = remember(historyEntries) {
        historyEntries.any { it.key.contains("|${context.packageName}|") }
    }
    var highlightedRuleId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(externalHighlightRuleId) {
        if (externalHighlightRuleId != null) highlightedRuleId = externalHighlightRuleId
    }
    val testScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(highlightedRuleId) {
        val targetId = highlightedRuleId ?: return@LaunchedEffect
        val targetKey = if (rules.any { it.id == targetId && it.action == RuleAction.DISMISS }) {
            "d_$targetId"
        } else {
            "s_$targetId"
        }
        val idx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == targetKey }?.index
        if (idx == null) {
            val dIdx = rules.filter { it.action == RuleAction.DISMISS }.indexOfFirst { it.id == targetId }
            val sIdx = rules.filter { it.action == RuleAction.SNOOZE_100Y }.indexOfFirst { it.id == targetId }
            val estimatedItem = when {
                dIdx >= 0 -> 6 + dIdx
                sIdx >= 0 -> 7 + rules.count { it.action == RuleAction.DISMISS }.coerceAtLeast(1) + sIdx
                else -> -1
            }
            if (estimatedItem >= 0) {
                runCatching { listState.animateScrollToItem(estimatedItem) }
            }
        }
    }

    var pkgInput by remember { mutableStateOf(preselectedPackage ?: "*") }
    var whiteInput by remember { mutableStateOf("") }
    var useSingleField by remember { mutableStateOf(true) }
    var blackInput by remember { mutableStateOf("") }
    var titleRegexInput by remember { mutableStateOf("") }
    var textRegexInput by remember { mutableStateOf("") }
    var combineMode by remember { mutableStateOf(CombineMode.AND) }
    var ruleAction by remember { mutableStateOf(preselectedAction) }
    var sandboxTitle by remember { mutableStateOf("") }
    var sandboxText by remember { mutableStateOf("") }

    fun handleRuleImport(rawJson: String) {
        testScope.launch {
            val res = runCatching { backupManager.importUnifiedJson(rawJson) }.getOrNull()
            if (res == null) {
                Toast.makeText(context, context.getString(R.string.backup_invalid_json), Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (res.rulesImported > 0 || res.rulesSkippedDuplicates > 0 || res.snoozedEntries.isEmpty()) {
                Toast.makeText(
                    context,
                    context.getString(R.string.backup_import_result, res.rulesImported, res.rulesSkippedDuplicates),
                    Toast.LENGTH_SHORT
                ).show()
            }
            if (res.rulesImported > 0) {
                DaemonNotificationListener.instance?.sweepActiveNotifications()
            }
            if (res.snoozedEntries.isNotEmpty()) {
                val activeNow = engine.getActiveNotifications()
                var created = 0
                for (entry in res.snoozedEntries) {
                    val rule = backupManager.findMatchingSnoozeRule(entry) ?: run {
                        created++
                        backupManager.createRuleFromSnoozedEntry(entry)
                    }
                    activeNow.filter {
                        it.packageName == entry.packageName &&
                            (entry.title.isBlank() || it.title.contains(entry.title, ignoreCase = true))
                    }.forEach { engine.snoozeForOneYear(it) }
                }
                Toast.makeText(context, context.getString(R.string.snooze_restore_done, created), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportRulesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            testScope.launch {
                val json = backupManager.exportUnifiedJson(engine.getSnoozedNotifications(), engine.getActiveNotifications())
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    Toast.makeText(context, context.getString(R.string.backup_exported_ok), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importRulesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull().orEmpty()
            if (raw.isNotBlank()) handleRuleImport(raw)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            engine.sendSystemTestNotification(pkgInput, whiteInput, blackInput.ifBlank { textRegexInput }, sandboxText)
            testScope.launch { delay(450) }
        }
    }

    LaunchedEffect(triggerId) {
        if (triggerId > 0) {
            pkgInput = preselectedPackage ?: "*"
            whiteInput = ""
            ruleAction = preselectedAction
            val cleanTitle = preselectedTitle?.take(80).orEmpty()
            val cleanText = preselectedText?.take(80).orEmpty()
            sandboxTitle = cleanTitle
            sandboxText = cleanText
            if (cleanTitle.isNotBlank() || cleanText.isNotBlank()) {
                fun toSmartRegex(raw: String): String {
                    val escaped = raw.replace(Regex("""([\\.*+?^$()|\[\]{}])""")) { """\${it.value}""" }
                    return escaped
                        .replace(Regex("""\d+(?:[.,]\d+)?"""), Regex.escapeReplacement("""\d+([.,]\d+)?"""))
                        .replace(Regex("""\s+"""), Regex.escapeReplacement("""\s+"""))
                }
                useSingleField = false
                titleRegexInput = toSmartRegex(cleanTitle)
                textRegexInput = toSmartRegex(cleanText)
                combineMode = CombineMode.AND
                blackInput = ""
            } else {
                useSingleField = true
                blackInput = ""
                titleRegexInput = ""
                textRegexInput = ""
            }
        }
    }

    val previewResult = remember(
        sandboxTitle, sandboxText, pkgInput, whiteInput,
        useSingleField, blackInput, titleRegexInput, textRegexInput, combineMode, rules
    ) {
        engine.evaluateRegexPreview(
            sampleTitle = sandboxTitle,
            sampleText = sandboxText,
            targetPackage = pkgInput,
            draftWhiteRegex = whiteInput,
            draftUseSingleField = useSingleField,
            draftBlackRegex = blackInput,
            draftTitleRegex = titleRegexInput,
            draftTextRegex = textRegexInput,
            draftCombineMode = combineMode
        )
    }

    val dismissRules = remember(rules) { rules.filter { it.action == RuleAction.DISMISS } }
    val snoozeRules = remember(rules) { rules.filter { it.action == RuleAction.SNOOZE_100Y } }
    LazyColumn(
        state = listState,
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
                    text = stringResource(R.string.filters_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                BackupOverflowMenu(
                    onExportFile = { exportRulesLauncher.launch("notification_manager_backup.json") },
                    onImportFile = { importRulesLauncher.launch(arrayOf("application/json", "*/*")) },
                    onCopyClipboard = {
                        testScope.launch {
                            val json = backupManager.exportUnifiedJson(engine.getSnoozedNotifications(), engine.getActiveNotifications())
                            clipboard.setText(AnnotatedString(json))
                            Toast.makeText(context, context.getString(R.string.backup_copied_ok), Toast.LENGTH_SHORT).show()
                        }
                    },
                    onPasteClipboard = {
                        val raw = clipboard.getText()?.text.orEmpty()
                        if (raw.isNotBlank()) handleRuleImport(raw)
                    }
                )
            }
        }

        item {
            EngineStatusHeader(status = engineStatus, onOpenShadeTab = onOpenShadeTab)
        }

        item {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = DesignTokens.CardShape
            ) {
                Column(
                    modifier = Modifier.padding(DesignTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.daemon_switch_title), fontWeight = FontWeight.Bold)
                            Text(
                                text = if (engineStatus.isDaemonEnabled)
                                    stringResource(R.string.daemon_switch_on)
                                else
                                    stringResource(R.string.daemon_switch_off),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        var isSwitchBusy by remember { mutableStateOf(false) }
                        Switch(
                            checked = engineStatus.isDaemonEnabled,
                            enabled = !isSwitchBusy,
                            onCheckedChange = { checked ->
                                isSwitchBusy = true
                                engine.setDaemonComponentEnabled(checked)
                                engineStatus = engine.getEngineStatus().copy(isDaemonEnabled = checked)
                                engine.notifyPermissionChanged()
                                testScope.launch {
                                    delay(300)
                                    engineStatus = engine.getEngineStatus()
                                    engine.notifyPermissionChanged()
                                    delay(700)
                                    engineStatus = engine.getEngineStatus()
                                    engine.notifyPermissionChanged()
                                    isSwitchBusy = false
                                }
                            }
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (engineStatus.isNotifAccessGranted)
                                stringResource(R.string.notif_access_granted)
                            else
                                stringResource(R.string.notif_access_denied),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (engineStatus.isNotifAccessGranted) DesignTokens.StatusSafe else DesignTokens.StatusDanger,
                            modifier = Modifier.weight(1f)
                        )
                        if (engineStatus.isDaemonEnabled) {
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                },
                                shape = DesignTokens.ButtonShape,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
                            ) {
                                Text(
                                    text = if (engineStatus.isNotifAccessGranted)
                                        stringResource(R.string.action_change)
                                    else
                                        stringResource(R.string.action_grant),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = DesignTokens.CardShape
            ) {
                Column(
                    modifier = Modifier.padding(DesignTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.rule_builder_title), fontWeight = FontWeight.Bold)

                    val targetMeta = engine.getAppMeta(pkgInput)
                    Surface(
                        shape = DesignTokens.ChipShape,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppIconBadge(drawable = targetMeta.icon, size = 24.dp)
                            Text(
                                text = stringResource(R.string.rule_formula_preview, targetMeta.label),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    OutlinedTextField(
                        value = pkgInput,
                        onValueChange = { pkgInput = it },
                        label = { Text(stringResource(R.string.label_package)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = whiteInput,
                        onValueChange = { whiteInput = it },
                        label = { Text(stringResource(R.string.label_whitelist)) },
                        placeholder = {
                            Text(stringResource(R.string.hint_whitelist), style = MaterialTheme.typography.bodySmall)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    RuleFieldsSection(
                        useSingleField = useSingleField,
                        onUseSingleFieldChange = { useSingleField = it },
                        blackRegex = blackInput,
                        onBlackRegexChange = { blackInput = it },
                        titleRegex = titleRegexInput,
                        onTitleRegexChange = { titleRegexInput = it },
                        textRegex = textRegexInput,
                        onTextRegexChange = { textRegexInput = it },
                        combineMode = combineMode,
                        onCombineModeChange = { combineMode = it },
                        action = ruleAction,
                        onActionChange = { ruleAction = it },
                        snoozeDurationText = snoozePeriodText
                    )

                    val canAdd = if (useSingleField) blackInput.isNotBlank()
                    else (titleRegexInput.isNotBlank() || textRegexInput.isNotBlank())

                    Button(
                        onClick = {
                            if (canAdd) {
                                val candidate = RegexRule(
                                    id = UUID.randomUUID().toString(),
                                    packageName = pkgInput.trim().ifEmpty { "*" },
                                    whiteListRegex = whiteInput.trim(),
                                    blackListRegex = blackInput.trim(),
                                    action = ruleAction,
                                    useSingleField = useSingleField,
                                    titleRegex = titleRegexInput.trim(),
                                    textRegex = textRegexInput.trim(),
                                    combineMode = combineMode
                                )
                                val existingDup = rules.firstOrNull { r ->
                                    r.packageName == candidate.packageName &&
                                        r.action == candidate.action &&
                                        r.useSingleField == candidate.useSingleField &&
                                        r.whiteListRegex == candidate.whiteListRegex &&
                                        r.blackListRegex == candidate.blackListRegex &&
                                        r.titleRegex == candidate.titleRegex &&
                                        r.textRegex == candidate.textRegex &&
                                        r.combineMode == candidate.combineMode
                                }
                                if (existingDup != null) {
                                    highlightedRuleId = existingDup.id
                                    Toast.makeText(context, context.getString(R.string.rule_already_exists), Toast.LENGTH_SHORT).show()
                                } else {
                                    repository.addOrUpdateRule(candidate)
                                    DaemonNotificationListener.instance?.sweepActiveNotifications()
                                    whiteInput = ""
                                    blackInput = ""
                                    titleRegexInput = ""
                                    textRegexInput = ""
                                }
                            }
                        },
                        enabled = canAdd,
                        shape = DesignTokens.ButtonShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_add_rule), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        item {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = DesignTokens.CardShape
            ) {
                Column(
                    modifier = Modifier.padding(DesignTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = DesignTokens.StatusInfo,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.sandbox_title),
                            fontWeight = FontWeight.Bold,
                            color = DesignTokens.StatusInfo
                        )
                    }

                    if (!useSingleField) {
                        OutlinedTextField(
                            value = sandboxTitle,
                            onValueChange = { sandboxTitle = it },
                            label = { Text(stringResource(R.string.label_title_regex), style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    OutlinedTextField(
                        value = sandboxText,
                        onValueChange = { sandboxText = it },
                        label = { Text(stringResource(R.string.label_sandbox_text)) },
                        placeholder = {
                            Text(stringResource(R.string.hint_sandbox_text), style = MaterialTheme.typography.bodySmall)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    val verdictColor = when (previewResult.verdict) {
                        PreviewVerdict.DELETED_BY_DRAFT,
                        PreviewVerdict.DELETED_BY_RULE -> DesignTokens.StatusDanger
                        PreviewVerdict.ALLOWED_BY_DRAFT_WHITE,
                        PreviewVerdict.ALLOWED_BY_RULE_WHITE -> DesignTokens.StatusSafe
                        PreviewVerdict.PASSED_NO_MATCH -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Surface(
                        shape = DesignTokens.ChipShape,
                        color = verdictColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = previewResult.description,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = verdictColor,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val testDraft = if (useSingleField) blackInput else textRegexInput.ifBlank { titleRegexInput }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    engine.sendSystemTestNotification(pkgInput, whiteInput, testDraft, sandboxText)
                                    testScope.launch { delay(450) }
                                }
                            },
                            shape = DesignTokens.ButtonShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 34.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_test_system_push),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = {
                                val removed = repository.clearTestHistory(context.packageName)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.test_history_cleared, removed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            enabled = hasTestInHistory,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear_test_history),
                                tint = if (hasTestInHistory) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.active_rules_header, rules.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            Text(
                text = stringResource(R.string.group_dismiss_header, dismissRules.size),
                style = MaterialTheme.typography.labelLarge,
                color = DesignTokens.StatusWarning,
                fontWeight = FontWeight.Bold
            )
        }

        if (dismissRules.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.group_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(dismissRules.size, key = { "d_${dismissRules[it].id}" }) { index ->
                val rule = dismissRules[index]
                EditableRuleCard(
                    ruleNumber = index + 1,
                    rule = rule,
                    appMeta = engine.getAppMeta(rule.packageName),
                    snoozeDurationText = snoozePeriodText,
                    isHighlighted = highlightedRuleId == rule.id,
                    onSave = { updated ->
                        repository.addOrUpdateRule(updated)
                        DaemonNotificationListener.instance?.sweepActiveNotifications()
                        highlightedRuleId = null
                    },
                    onDelete = {
                        repository.deleteRule(rule.id)
                        DaemonNotificationListener.instance?.sweepActiveNotifications()
                        if (highlightedRuleId == rule.id) highlightedRuleId = null
                    }
                )
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.group_snooze_header, snoozeRules.size),
                style = MaterialTheme.typography.labelLarge,
                color = DesignTokens.StatusSleep,
                fontWeight = FontWeight.Bold
            )
        }

        if (snoozeRules.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.group_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(snoozeRules.size, key = { "s_${snoozeRules[it].id}" }) { index ->
                val rule = snoozeRules[index]
                EditableRuleCard(
                    ruleNumber = index + 1,
                    rule = rule,
                    appMeta = engine.getAppMeta(rule.packageName),
                    snoozeDurationText = snoozePeriodText,
                    isHighlighted = highlightedRuleId == rule.id,
                    onSave = { updated ->
                        testScope.launch {
                            repository.addOrUpdateRule(updated)
                            if (rule.action == RuleAction.SNOOZE_100Y && updated.action != RuleAction.SNOOZE_100Y) {
                                engine.wakeSnoozedMatchingRule(rule)
                            }
                            DaemonNotificationListener.instance?.sweepActiveNotifications()
                        }
                        highlightedRuleId = null
                    },
                    onDelete = {
                        testScope.launch {
                            val woken = engine.deleteRuleAndWakeSnoozed(rule)
                            Toast.makeText(
                                context,
                                context.getString(R.string.rule_deleted_woken, woken),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        if (highlightedRuleId == rule.id) highlightedRuleId = null
                    }
                )
            }
        }

    }
}
@Composable
private fun EditableRuleCard(
    ruleNumber: Int,
    rule: RegexRule,
    appMeta: AppMeta,
    snoozeDurationText: String,
    isHighlighted: Boolean,
    onSave: (RegexRule) -> Unit,
    onDelete: () -> Unit
) {
    var editPkg by remember(rule.id, rule.packageName) { mutableStateOf(rule.packageName) }
    var editWhite by remember(rule.id, rule.whiteListRegex) { mutableStateOf(rule.whiteListRegex) }
    var editSingle by remember(rule.id, rule.useSingleField) { mutableStateOf(rule.useSingleField) }
    var editBlack by remember(rule.id, rule.blackListRegex) { mutableStateOf(rule.blackListRegex) }
    var editTitle by remember(rule.id, rule.titleRegex) { mutableStateOf(rule.titleRegex) }
    var editText by remember(rule.id, rule.textRegex) { mutableStateOf(rule.textRegex) }
    var editCombine by remember(rule.id, rule.combineMode) { mutableStateOf(rule.combineMode) }
    var editAction by remember(rule.id, rule.action) { mutableStateOf(rule.action) }

    val hasChanges = editPkg.trim() != rule.packageName ||
            editWhite.trim() != rule.whiteListRegex ||
            editSingle != rule.useSingleField ||
            editBlack.trim() != rule.blackListRegex ||
            editTitle.trim() != rule.titleRegex ||
            editText.trim() != rule.textRegex ||
            editCombine != rule.combineMode ||
            editAction != rule.action

    val canSave = if (editSingle) editBlack.isNotBlank()
    else (editTitle.isNotBlank() || editText.isNotBlank())

    val groupAccent = if (rule.action == RuleAction.DISMISS) DesignTokens.StatusWarning else DesignTokens.StatusSleep

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesignTokens.CardShape,
        color = if (isHighlighted)
            DesignTokens.StatusInfo.copy(alpha = 0.14f)
        else
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.dp,
            color = if (isHighlighted) DesignTokens.StatusInfo else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(DesignTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIconBadge(drawable = appMeta.icon, size = 24.dp)
                    MicroChip(text = "#$ruleNumber", accentColor = groupAccent, monospace = true)
                    Text(
                        text = appMeta.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete_rule),
                        modifier = Modifier.size(18.dp),
                        tint = DesignTokens.StatusDanger
                    )
                }
            }

            OutlinedTextField(
                value = editPkg,
                onValueChange = { editPkg = it },
                label = { Text(stringResource(R.string.label_package_short), style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall
            )

            OutlinedTextField(
                value = editWhite,
                onValueChange = { editWhite = it },
                label = { Text(stringResource(R.string.label_whitelist_short), style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )

            RuleFieldsSection(
                useSingleField = editSingle,
                onUseSingleFieldChange = { editSingle = it },
                blackRegex = editBlack,
                onBlackRegexChange = { editBlack = it },
                titleRegex = editTitle,
                onTitleRegexChange = { editTitle = it },
                textRegex = editText,
                onTextRegexChange = { editText = it },
                combineMode = editCombine,
                onCombineModeChange = { editCombine = it },
                action = editAction,
                onActionChange = { editAction = it },
                snoozeDurationText = snoozeDurationText
            )

            if (hasChanges && canSave) {
                Button(
                    onClick = {
                        onSave(
                            rule.copy(
                                packageName = editPkg.trim().ifEmpty { "*" },
                                whiteListRegex = editWhite.trim(),
                                useSingleField = editSingle,
                                blackListRegex = editBlack.trim(),
                                titleRegex = editTitle.trim(),
                                textRegex = editText.trim(),
                                combineMode = editCombine,
                                action = editAction
                            )
                        )
                    },
                    shape = DesignTokens.ButtonShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save_changes), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
