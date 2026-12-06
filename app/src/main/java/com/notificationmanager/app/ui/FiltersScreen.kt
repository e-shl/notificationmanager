package com.notificationmanager.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FiltersScreen(
    engine: NotificationEngine,
    repository: AppRepository,
    draftSeed: RuleDraftSeed? = null,
    triggerId: Int = 0,
    externalHighlightRuleId: String? = null,
    onOpenShadeTab: () -> Unit = {},
    onRegexInserterChanged: (((String) -> Unit)?) -> Unit = {}
) {
    DisposableEffect(Unit) {
        onDispose { onRegexInserterChanged(null) }
    }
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
    val auditLogs by repository.auditLogsFlow.collectAsState()
    val ruleHitCounts = remember(auditLogs) {
        auditLogs.filter { it.ruleId != null && it.type in setOf("DISMISS", "SNOOZE_RULE", "ALLOW") }
            .groupingBy { it.ruleId!! }
            .eachCount()
    }
    var ruleSearchQuery by remember { mutableStateOf("") }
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

    fun tfv(s: String) = TextFieldValue(s, TextRange(s.length))

    var pkgInput by remember { mutableStateOf(draftSeed?.packageName?.ifBlank { "*" } ?: "*") }
    var whiteInput by remember { mutableStateOf(tfv("")) }
    var useSingleField by remember { mutableStateOf(true) }
    var blackInput by remember { mutableStateOf(tfv("")) }
    var titleRegexInput by remember { mutableStateOf(tfv("")) }
    var textRegexInput by remember { mutableStateOf(tfv("")) }
    var channelRegexInput by remember { mutableStateOf("") }
    var keyRegexInput by remember { mutableStateOf("") }
    var categoryRegexInput by remember { mutableStateOf("") }
    var combineMode by remember { mutableStateOf(CombineMode.AND) }
    var ruleAction by remember { mutableStateOf(draftSeed?.defaultAction ?: RuleAction.DISMISS) }
    var sandboxTitle by remember { mutableStateOf("") }
    var sandboxText by remember { mutableStateOf("") }
    var activeSeed by remember { mutableStateOf<RuleDraftSeed?>(draftSeed) }

    fun toSmartRegex(raw: String): String {
        val escaped = raw.trim().replace(Regex("""([\\.*+?^$()|\[\]{}])""")) { """\${it.value}""" }
        return escaped
            .replace(Regex("""\d+(?:[.,]\d+)?"""), Regex.escapeReplacement("""\d+([.,]\d+)?"""))
            .replace(Regex("""\s+"""), Regex.escapeReplacement("""\s+"""))
    }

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
            engine.sendSystemTestNotification(pkgInput, whiteInput.text, blackInput.text.ifBlank { textRegexInput.text }, sandboxText)
            testScope.launch { delay(450) }
        }
    }

    LaunchedEffect(triggerId) {
        val seed = draftSeed
        if (triggerId > 0 && seed != null) {
            activeSeed = seed
            pkgInput = seed.packageName.ifBlank { "*" }
            whiteInput = tfv("")
            ruleAction = seed.defaultAction
            val cleanTitle = seed.title.take(80)
            val cleanText = seed.text.take(80)
            val cleanChannel = seed.channelId.take(80)
            sandboxTitle = cleanTitle
            sandboxText = cleanText
            keyRegexInput = ""
            categoryRegexInput = ""
            channelRegexInput = if (cleanTitle.isBlank() && cleanText.isBlank() && cleanChannel.isNotBlank()) {
                toSmartRegex(cleanChannel)
            } else {
                ""
            }
            if (cleanTitle.isNotBlank() || cleanText.isNotBlank()) {
                useSingleField = false
                titleRegexInput = tfv(toSmartRegex(cleanTitle))
                textRegexInput = tfv(toSmartRegex(cleanText))
                combineMode = CombineMode.AND
                blackInput = tfv("")
            } else {
                useSingleField = true
                blackInput = tfv("")
                titleRegexInput = tfv("")
                textRegexInput = tfv("")
            }
        }
    }

    val previewResult = remember(
        sandboxTitle, sandboxText, pkgInput, whiteInput.text,
        useSingleField, blackInput.text, titleRegexInput.text, textRegexInput.text, combineMode, channelRegexInput, keyRegexInput, categoryRegexInput, activeSeed, rules
    ) {
        engine.evaluateRegexPreview(
            sampleTitle = sandboxTitle,
            sampleText = sandboxText,
            targetPackage = pkgInput,
            draftWhiteRegex = whiteInput.text,
            draftUseSingleField = useSingleField,
            draftBlackRegex = blackInput.text,
            draftTitleRegex = titleRegexInput.text,
            draftTextRegex = textRegexInput.text,
            draftCombineMode = combineMode,
            sampleChannelId = activeSeed?.channelId.orEmpty(),
            draftChannelRegex = channelRegexInput,
            sampleKey = activeSeed?.key.orEmpty(),
            draftKeyRegex = keyRegexInput,
            sampleCategory = activeSeed?.category.orEmpty(),
            draftCategoryRegex = categoryRegexInput
        )
    }

    val filteredRules = remember(rules, ruleSearchQuery) {
        val q = ruleSearchQuery.trim().lowercase()
        if (q.isEmpty()) rules
        else rules.filter { r ->
            val appName = engine.getAppMeta(r.packageName).label.lowercase()
            r.packageName.lowercase().contains(q) ||
                appName.contains(q) ||
                r.whiteListRegex.lowercase().contains(q) ||
                r.blackListRegex.lowercase().contains(q) ||
                r.titleRegex.lowercase().contains(q) ||
                r.textRegex.lowercase().contains(q) ||
                r.channelIdRegex.lowercase().contains(q) ||
                r.keyRegex.lowercase().contains(q) ||
                r.categoryRegex.lowercase().contains(q)
        }
    }
    val dismissRules = remember(filteredRules) { filteredRules.filter { it.action == RuleAction.DISMISS } }
    val snoozeRules = remember(filteredRules) { filteredRules.filter { it.action == RuleAction.SNOOZE_100Y } }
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
            EngineStatusHeader(status = engineStatus, engine = engine, repository = repository, onOpenShadeTab = onOpenShadeTab)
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
                    val isBuilderDirty = pkgInput != "*" ||
                        whiteInput.text.isNotEmpty() ||
                        !useSingleField ||
                        blackInput.text.isNotEmpty() ||
                        titleRegexInput.text.isNotEmpty() ||
                        textRegexInput.text.isNotEmpty() ||
                        channelRegexInput.isNotEmpty() ||
                        keyRegexInput.isNotEmpty() ||
                        categoryRegexInput.isNotEmpty() ||
                        combineMode != CombineMode.AND ||
                        ruleAction != RuleAction.DISMISS ||
                        activeSeed != null ||
                        sandboxTitle.isNotEmpty() ||
                        sandboxText.isNotEmpty()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.rule_builder_title),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (isBuilderDirty) {
                            TextButton(
                                onClick = {
                                    pkgInput = "*"
                                    whiteInput = tfv("")
                                    useSingleField = true
                                    blackInput = tfv("")
                                    titleRegexInput = tfv("")
                                    textRegexInput = tfv("")
                                    channelRegexInput = ""
                                    keyRegexInput = ""
                                    categoryRegexInput = ""
                                    combineMode = CombineMode.AND
                                    ruleAction = RuleAction.DISMISS
                                    activeSeed = null
                                    sandboxTitle = ""
                                    sandboxText = ""
                                    onRegexInserterChanged(null)
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 28.dp)
                            ) {
                                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_reset_builder), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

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

                    activeSeed?.let { seed ->
                        val seedTitleRx = remember(seed) { toSmartRegex(seed.title.take(80)) }
                        val seedTextRx = remember(seed) { toSmartRegex(seed.text.take(80)) }
                        val seedChannelRx = remember(seed) { toSmartRegex(seed.channelId.take(80)) }
                        val seedKeyRx = remember(seed) {
                            seed.key.trim().replace(Regex("""([\\.*+?^$()|\[\]{}])""")) { """\${it.value}""" }
                        }
                        val seedCategoryRx = remember(seed) {
                            val cleanCat = seed.category.takeIf { it.isNotBlank() && it != "\u2014" && it != "-" && it.lowercase() != "none" }.orEmpty()
                            toSmartRegex(cleanCat.take(80))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.preset_criteria_header),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (seed.packageName.isNotBlank()) {
                                    val pkgSelected = pkgInput.trim() == seed.packageName
                                    FilterChip(
                                        selected = pkgSelected,
                                        onClick = { pkgInput = if (pkgSelected) "*" else seed.packageName },
                                        label = { Text(stringResource(R.string.preset_pkg, seed.packageName), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                                if (seedChannelRx.isNotBlank()) {
                                    val chSelected = channelRegexInput == seedChannelRx
                                    FilterChip(
                                        selected = chSelected,
                                        onClick = { channelRegexInput = if (chSelected) "" else seedChannelRx },
                                        label = { Text(stringResource(R.string.preset_channel, seed.channelId), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                                if (seedKeyRx.isNotBlank()) {
                                    val keySelected = keyRegexInput == seedKeyRx
                                    FilterChip(
                                        selected = keySelected,
                                        onClick = { keyRegexInput = if (keySelected) "" else seedKeyRx },
                                        label = { Text(stringResource(R.string.preset_key, seed.key), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                                if (seedCategoryRx.isNotBlank()) {
                                    val catSelected = categoryRegexInput == seedCategoryRx
                                    FilterChip(
                                        selected = catSelected,
                                        onClick = { categoryRegexInput = if (catSelected) "" else seedCategoryRx },
                                        label = { Text(stringResource(R.string.preset_category, seed.category), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                                if (seedTitleRx.isNotBlank()) {
                                    val titleSelected = if (useSingleField) blackInput.text.contains(seedTitleRx) else titleRegexInput.text == seedTitleRx
                                    FilterChip(
                                        selected = titleSelected,
                                        onClick = {
                                            if (useSingleField) blackInput = tfv(if (titleSelected) "" else seedTitleRx)
                                            else titleRegexInput = tfv(if (titleSelected) "" else seedTitleRx)
                                        },
                                        label = { Text(stringResource(R.string.preset_title), style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                                if (seedTextRx.isNotBlank()) {
                                    val textSelected = if (useSingleField) blackInput.text.contains(seedTextRx) else textRegexInput.text == seedTextRx
                                    FilterChip(
                                        selected = textSelected,
                                        onClick = {
                                            if (useSingleField) blackInput = tfv(if (textSelected) "" else seedTextRx)
                                            else textRegexInput = tfv(if (textSelected) "" else seedTextRx)
                                        },
                                        label = { Text(stringResource(R.string.preset_text), style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = pkgInput,
                        onValueChange = { pkgInput = it },
                        label = { Text(stringResource(R.string.label_package)) },
                        trailingIcon = if (pkgInput != "*") {
                            {
                                FieldTrailingActionIcon(
                                    icon = Icons.Default.Star,
                                    contentDescription = stringResource(R.string.action_all_apps_star_desc),
                                    onClick = { pkgInput = "*" }
                                )
                            }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onRegexInserterChanged(null) },
                        singleLine = true
                    )
                    RegexOutlinedTextField(
                        value = whiteInput,
                        onValueChange = { whiteInput = it },
                        labelText = stringResource(R.string.label_whitelist),
                        placeholderText = stringResource(R.string.hint_whitelist),
                        onRegexInserterChanged = onRegexInserterChanged,
                        labelStyle = MaterialTheme.typography.bodyLarge,
                        textStyle = MaterialTheme.typography.bodyLarge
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
                        snoozeDurationText = snoozePeriodText,
                        channelRegex = channelRegexInput,
                        onClearChannelRegex = { channelRegexInput = "" },
                        keyRegex = keyRegexInput,
                        onClearKeyRegex = { keyRegexInput = "" },
                        categoryRegex = categoryRegexInput,
                        onClearCategoryRegex = { categoryRegexInput = "" },
                        onRegexInserterChanged = onRegexInserterChanged
                    )

                    val canAdd = channelRegexInput.isNotBlank() || keyRegexInput.isNotBlank() || categoryRegexInput.isNotBlank() ||
                        (if (useSingleField) blackInput.text.isNotBlank() else (titleRegexInput.text.isNotBlank() || textRegexInput.text.isNotBlank()))

                    CardActionButton(
                        text = stringResource(R.string.action_add_rule),
                        icon = Icons.Default.Add,
                        enabled = canAdd,
                        onClick = {
                            if (canAdd) {
                                val candidate = RegexRule(
                                    id = UUID.randomUUID().toString(),
                                    packageName = pkgInput.trim().ifEmpty { "*" },
                                    whiteListRegex = whiteInput.text.trim(),
                                    blackListRegex = blackInput.text.trim(),
                                    action = ruleAction,
                                    useSingleField = useSingleField,
                                    titleRegex = titleRegexInput.text.trim(),
                                    textRegex = textRegexInput.text.trim(),
                                    combineMode = combineMode,
                                    channelIdRegex = channelRegexInput.trim(),
                                    keyRegex = keyRegexInput.trim(),
                                    categoryRegex = categoryRegexInput.trim()
                                )
                                val existingDup = rules.firstOrNull { r ->
                                    r.packageName == candidate.packageName &&
                                        r.action == candidate.action &&
                                        r.useSingleField == candidate.useSingleField &&
                                        r.whiteListRegex == candidate.whiteListRegex &&
                                        r.blackListRegex == candidate.blackListRegex &&
                                        r.titleRegex == candidate.titleRegex &&
                                        r.textRegex == candidate.textRegex &&
                                        r.combineMode == candidate.combineMode &&
                                        r.channelIdRegex == candidate.channelIdRegex &&
                                        r.keyRegex == candidate.keyRegex &&
                                        r.categoryRegex == candidate.categoryRegex
                                }
                                if (existingDup != null) {
                                    highlightedRuleId = existingDup.id
                                    Toast.makeText(context, context.getString(R.string.rule_already_exists), Toast.LENGTH_SHORT).show()
                                } else {
                                    repository.addOrUpdateRule(candidate)
                                    DaemonNotificationListener.instance?.sweepActiveNotifications()
                                    whiteInput = tfv("")
                                    blackInput = tfv("")
                                    titleRegexInput = tfv("")
                                    textRegexInput = tfv("")
                                    channelRegexInput = ""
                                    keyRegexInput = ""
                                    categoryRegexInput = ""
                                }
                            }
                        }
                    )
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) onRegexInserterChanged(null) },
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onRegexInserterChanged(null) }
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
                                val testDraft = if (useSingleField) blackInput.text else textRegexInput.text.ifBlank { titleRegexInput.text }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    engine.sendSystemTestNotification(pkgInput, whiteInput.text, testDraft, sandboxText)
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.active_rules_header, filteredRules.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (rules.isNotEmpty()) {
                    OutlinedTextField(
                        value = ruleSearchQuery,
                        onValueChange = { ruleSearchQuery = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.hint_search_rules),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (ruleSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { ruleSearchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_clear), modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onRegexInserterChanged(null) }
                    )
                }
            }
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
                    hitCount = ruleHitCounts[rule.id] ?: 0,
                    isHighlighted = highlightedRuleId == rule.id,
                    onRegexInserterChanged = onRegexInserterChanged,
                    onToggleEnabled = { enabled ->
                        repository.addOrUpdateRule(rule.copy(enabled = enabled))
                        if (enabled) {
                            DaemonNotificationListener.instance?.sweepActiveNotifications()
                        }
                    },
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
                    hitCount = ruleHitCounts[rule.id] ?: 0,
                    isHighlighted = highlightedRuleId == rule.id,
                    onRegexInserterChanged = onRegexInserterChanged,
                    onToggleEnabled = { enabled ->
                        testScope.launch {
                            repository.addOrUpdateRule(rule.copy(enabled = enabled))
                            if (!enabled) {
                                engine.wakeSnoozedMatchingRule(rule)
                            } else {
                                DaemonNotificationListener.instance?.sweepActiveNotifications()
                            }
                        }
                    },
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
    hitCount: Int = 0,
    isHighlighted: Boolean,
    onRegexInserterChanged: (((String) -> Unit)?) -> Unit = {},
    onToggleEnabled: (Boolean) -> Unit,
    onSave: (RegexRule) -> Unit,
    onDelete: () -> Unit
) {
    fun tfv(s: String) = TextFieldValue(s, TextRange(s.length))

    var editPkg by remember(rule.id, rule.packageName) { mutableStateOf(rule.packageName) }
    var editWhite by remember(rule.id, rule.whiteListRegex) { mutableStateOf(tfv(rule.whiteListRegex)) }
    var editSingle by remember(rule.id, rule.useSingleField) { mutableStateOf(rule.useSingleField) }
    var editBlack by remember(rule.id, rule.blackListRegex) { mutableStateOf(tfv(rule.blackListRegex)) }
    var editTitle by remember(rule.id, rule.titleRegex) { mutableStateOf(tfv(rule.titleRegex)) }
    var editText by remember(rule.id, rule.textRegex) { mutableStateOf(tfv(rule.textRegex)) }
    var editCombine by remember(rule.id, rule.combineMode) { mutableStateOf(rule.combineMode) }
    var editAction by remember(rule.id, rule.action) { mutableStateOf(rule.action) }
    var editChannel by remember(rule.id, rule.channelIdRegex) { mutableStateOf(rule.channelIdRegex) }
    var editKey by remember(rule.id, rule.keyRegex) { mutableStateOf(rule.keyRegex) }
    var editCategory by remember(rule.id, rule.categoryRegex) { mutableStateOf(rule.categoryRegex) }

    val hasChanges = editPkg.trim() != rule.packageName ||
            editWhite.text.trim() != rule.whiteListRegex ||
            editSingle != rule.useSingleField ||
            editBlack.text.trim() != rule.blackListRegex ||
            editTitle.text.trim() != rule.titleRegex ||
            editText.text.trim() != rule.textRegex ||
            editCombine != rule.combineMode ||
            editAction != rule.action ||
            editChannel.trim() != rule.channelIdRegex ||
            editKey.trim() != rule.keyRegex ||
            editCategory.trim() != rule.categoryRegex

    val canSave = editChannel.isNotBlank() || editKey.isNotBlank() || editCategory.isNotBlank() ||
        (if (editSingle) editBlack.text.isNotBlank() else (editTitle.text.isNotBlank() || editText.text.isNotBlank()))

    val groupAccent = if (!rule.enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else if (rule.action == RuleAction.DISMISS) {
        DesignTokens.StatusWarning
    } else {
        DesignTokens.StatusSleep
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (rule.enabled) 1f else 0.62f),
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
                    if (hitCount > 0) {
                        MicroChip(
                            text = stringResource(R.string.rule_hit_count_badge, hitCount),
                            accentColor = DesignTokens.StatusInfo,
                            monospace = true
                        )
                    }
                    Text(
                        text = appMeta.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier
                            .scale(0.75f)
                            .height(26.dp)
                    )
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
            }

            OutlinedTextField(
                value = editPkg,
                onValueChange = { editPkg = it },
                label = { Text(stringResource(R.string.label_package_short), style = MaterialTheme.typography.labelSmall) },
                trailingIcon = if (editPkg != "*") {
                    {
                        FieldTrailingActionIcon(
                            icon = Icons.Default.Star,
                            contentDescription = stringResource(R.string.action_all_apps_star_desc),
                            onClick = { editPkg = "*" }
                        )
                    }
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) onRegexInserterChanged(null) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall
            )

            RegexOutlinedTextField(
                value = editWhite,
                onValueChange = { editWhite = it },
                labelText = stringResource(R.string.label_whitelist_short),
                onRegexInserterChanged = onRegexInserterChanged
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
                snoozeDurationText = snoozeDurationText,
                channelRegex = editChannel,
                onClearChannelRegex = { editChannel = "" },
                keyRegex = editKey,
                onClearKeyRegex = { editKey = "" },
                categoryRegex = editCategory,
                onClearCategoryRegex = { editCategory = "" },
                onRegexInserterChanged = onRegexInserterChanged
            )

            if (hasChanges && canSave) {
                CardActionButton(
                    text = stringResource(R.string.action_save_changes),
                    icon = Icons.Default.Check,
                    onClick = {
                        onSave(
                            rule.copy(
                                packageName = editPkg.trim().ifEmpty { "*" },
                                whiteListRegex = editWhite.text.trim(),
                                useSingleField = editSingle,
                                blackListRegex = editBlack.text.trim(),
                                titleRegex = editTitle.text.trim(),
                                textRegex = editText.text.trim(),
                                combineMode = editCombine,
                                action = editAction,
                                channelIdRegex = editChannel.trim(),
                                keyRegex = editKey.trim(),
                                categoryRegex = editCategory.trim()
                            )
                        )
                    }
                )
            }
        }
    }
}
