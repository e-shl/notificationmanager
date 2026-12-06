package com.notificationmanager.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.data.NotificationStateStore
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.RuleDraftSeed
import com.notificationmanager.app.ui.AppIconBadge
import com.notificationmanager.app.ui.DesignTokens
import com.notificationmanager.app.ui.EmeraldDarkColorScheme
import com.notificationmanager.app.ui.FiltersScreen
import com.notificationmanager.app.ui.RegexQuickKeyboardRow
import com.notificationmanager.app.ui.ShadeScreen
import com.notificationmanager.app.ui.SnoozeRegistryScreen
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private lateinit var repository: AppRepository
    private lateinit var engine: NotificationEngine
    private lateinit var stateStore: NotificationStateStore

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        if (::engine.isInitialized) engine.notifyPermissionChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = AppRepository.getInstance(applicationContext)
        engine = NotificationEngine(applicationContext, repository)
        stateStore = NotificationStateStore(engine, repository)
        engine.restoreDaemonStateIfNeeded()
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        setContent {
            MaterialTheme(colorScheme = EmeraldDarkColorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NotificationManagerApp(engine = engine, repository = repository, stateStore = stateStore)
                }
            }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationManagerApp(
    engine: NotificationEngine,
    repository: AppRepository,
    stateStore: NotificationStateStore
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var targetRuleSeed by remember { mutableStateOf<RuleDraftSeed?>(null) }
    var navTriggerId by remember { mutableIntStateOf(0) }
    var highlightRuleFromLog by remember { mutableStateOf<String?>(null) }
    var activeRegexInserter by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val rootView = LocalView.current
    var isKeyboardOpen by remember { mutableStateOf(false) }
    DisposableEffect(rootView) {
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val insets = ViewCompat.getRootWindowInsets(rootView)
            isKeyboardOpen = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        rootView.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { rootView.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }

    val logs by repository.auditLogsFlow.collectAsState()
    val rules by repository.rulesFlow.collectAsState()
    val density = LocalDensity.current
    val minHeightPx = with(density) { 28.dp.toPx() }
    val maxHeightPx = with(density) { 380.dp.toPx() }
    val sheetHeightPx = remember { Animatable(minHeightPx) }
    val sheetScope = rememberCoroutineScope()
    var isNavHiddenByScroll by remember { mutableStateOf(false) }

    val scrollHideConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val isExpanded = sheetHeightPx.value > minHeightPx + 10f
                if (!isExpanded) {
                    if (available.y < -12f) {
                        isNavHiddenByScroll = true
                    } else if (available.y > 12f) {
                        isNavHiddenByScroll = false
                    }
                }
                return Offset.Zero
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollHideConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        },
        bottomBar = {
            val currentInserter = activeRegexInserter
            if (selectedTab == 2 && isKeyboardOpen && currentInserter != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
                ) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            RegexQuickKeyboardRow(onInsertToken = currentInserter)
                        }
                    }
                }
            } else if (!isKeyboardOpen && !isNavHiddenByScroll) {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.NotificationsActive, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.tab_shade),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.Snooze, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.tab_snoozed),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Security, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.tab_filters),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> ShadeScreen(
                        engine = engine,
                        repository = repository,
                        stateStore = stateStore,
                        onNavigateToRegex = { seed ->
                            targetRuleSeed = seed
                            navTriggerId++
                            selectedTab = 2
                        },
                        onOpenSettingsTab = { selectedTab = 2 },
                        onOpenSnoozedTab = { selectedTab = 1 }
                    )
                    1 -> SnoozeRegistryScreen(
                        engine = engine,
                        repository = repository,
                        stateStore = stateStore,
                        onNavigateToRegex = { seed ->
                            targetRuleSeed = seed
                            navTriggerId++
                            selectedTab = 2
                        },
                        onOpenSettingsTab = { selectedTab = 2 },
                        onOpenShadeTab = { selectedTab = 0 }
                    )
                    2 -> FiltersScreen(
                        engine = engine,
                        repository = repository,
                        draftSeed = targetRuleSeed,
                        triggerId = navTriggerId,
                        externalHighlightRuleId = highlightRuleFromLog,
                        onOpenShadeTab = { selectedTab = 0 },
                        onRegexInserterChanged = { activeRegexInserter = it }
                    )
                }
            }

            val isSheetExpanded = sheetHeightPx.value > minHeightPx + 10f
            val currentSheetHeightDp = with(density) { sheetHeightPx.value.toDp() }
            val sheetShape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(currentSheetHeightDp)
                    .clip(sheetShape)
                    .background(NavigationBarDefaults.containerColor)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta ->
                                    sheetScope.launch {
                                        val target = (sheetHeightPx.value - delta).coerceIn(minHeightPx, maxHeightPx)
                                        sheetHeightPx.snapTo(target)
                                    }
                                },
                                onDragStopped = { velocity ->
                                    val mid = (minHeightPx + maxHeightPx) * 0.4f
                                    val expand = velocity < -300f || (velocity <= 300f && sheetHeightPx.value > mid)
                                    sheetScope.launch {
                                        sheetHeightPx.animateTo(if (expand) maxHeightPx else minHeightPx, tween(200))
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        HorizontalDivider(modifier = Modifier.align(Alignment.TopCenter), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Box(modifier = Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant))
                            if (logs.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (logs.size > 99) "99+" else logs.size.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                    if (isSheetExpanded) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = DesignTokens.ScreenPadding).padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.audit_log_header, logs.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                TextButton(onClick = { repository.clearAuditLogs(); highlightRuleFromLog = null }) { Text(stringResource(R.string.action_clear)) }
                            }
                            if (logs.isEmpty()) {
                                Text(stringResource(R.string.audit_log_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                            } else {
                                val dismissRules = remember(rules) { rules.filter { it.action == RuleAction.DISMISS } }
                                val snoozeRules = remember(rules) { rules.filter { it.action == RuleAction.SNOOZE_100Y } }
                                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(logs) { entry ->
                                        val logAccent = when (entry.type) {
                                            "DISMISS" -> DesignTokens.StatusDanger
                                            "SNOOZE_RULE", "SNOOZE" -> DesignTokens.StatusSleep
                                            "ALLOW" -> DesignTokens.StatusSafe
                                            "TEST", "WAKE" -> DesignTokens.StatusInfo
                                            else -> when {
                                                entry.message.contains("УДАЛЕНО") || entry.message.contains("ОТФИЛЬТРОВАНО") || entry.message.contains("DISMISSED") || entry.message.contains("FILTERED") -> DesignTokens.StatusDanger
                                                entry.message.contains("УСЫПЛЕНО ПРАВИЛОМ") || entry.message.contains("УСЫПЛЕНО") || entry.message.contains("SNOOZED") -> DesignTokens.StatusSleep
                                                entry.message.contains("ПРОПУЩЕНО") || entry.message.contains("PASSED") -> DesignTokens.StatusSafe
                                                entry.message.contains("[ТЕСТ]") || entry.message.contains("РАЗБУЖЕНО") || entry.message.contains("[TEST]") || entry.message.contains("WOKEN") -> DesignTokens.StatusInfo
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        }
                                        val targetRuleId = entry.ruleId ?: run {
                                            val dismissMatch = Regex("""(?:Фильтр|Удаление|Filter) #(\d+)""").find(entry.message)
                                            val snoozeMatch = Regex("""(?:Усыпление|Скрытие|Snooze) #(\d+)""").find(entry.message)
                                            when {
                                                dismissMatch != null -> dismissRules.getOrNull((dismissMatch.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) - 1)?.id
                                                snoozeMatch != null -> snoozeRules.getOrNull((snoozeMatch.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) - 1)?.id
                                                else -> null
                                            }
                                        }
                                        val logPkg = remember(entry.message, entry.seed) {
                                            entry.seed?.packageName?.takeIf { it.isNotBlank() }
                                                ?: entry.message.substringAfter("] [", "").substringBefore(":").substringBefore("]")
                                        }
                                        val logAppMeta = remember(logPkg) {
                                            if (logPkg.isNotEmpty()) engine.getAppMeta(logPkg) else null
                                        }
                                        val draftSeedForLog = remember(entry, logPkg) {
                                            entry.seed ?: if (logPkg.isNotEmpty()) RuleDraftSeed(packageName = logPkg) else null
                                        }
                                        Surface(
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                if (targetRuleId != null) {
                                                    highlightRuleFromLog = targetRuleId
                                                    selectedTab = 2
                                                    sheetScope.launch { sheetHeightPx.animateTo(minHeightPx, tween(200)) }
                                                }
                                            },
                                            shape = DesignTokens.ChipShape,
                                            color = logAccent.copy(alpha = 0.08f),
                                            border = BorderStroke(1.dp, logAccent.copy(alpha = 0.3f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (logAppMeta != null) {
                                                    AppIconBadge(drawable = logAppMeta.icon, size = 22.dp)
                                                }
                                                Text(
                                                    text = entry.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = logAccent,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (draftSeedForLog != null) {
                                                    IconButton(
                                                        onClick = {
                                                            targetRuleSeed = draftSeedForLog
                                                            navTriggerId++
                                                            selectedTab = 2
                                                            sheetScope.launch { sheetHeightPx.animateTo(minHeightPx, tween(200)) }
                                                        },
                                                        modifier = Modifier.size(30.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.AddCircleOutline,
                                                            contentDescription = stringResource(R.string.to_rule_builder),
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
