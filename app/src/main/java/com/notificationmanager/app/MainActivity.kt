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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.data.PrefsRepository
import com.notificationmanager.app.engine.HybridNotificationEngine
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.ui.DaemonAndAuditScreen
import com.notificationmanager.app.ui.DesignTokens
import com.notificationmanager.app.ui.ShadeScreen
import com.notificationmanager.app.ui.SnoozeRegistryScreen
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private lateinit var repository: PrefsRepository
    private lateinit var engine: HybridNotificationEngine

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> if (::engine.isInitialized) engine.notifyPermissionChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = PrefsRepository(applicationContext)
        engine = HybridNotificationEngine(applicationContext, repository)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)

        val emeraldDarkColors = darkColorScheme(
            primary = Color(0xFF66BB6A),
            onPrimary = Color(0xFF0A3818),
            primaryContainer = Color(0xFF1B3A26),
            onPrimaryContainer = Color(0xFFC8E6C9),
            secondary = Color(0xFF9CCC9C),
            onSecondary = Color(0xFF16331B),
            secondaryContainer = Color(0xFF223026),
            onSecondaryContainer = Color(0xFFD5E8D7),
            tertiary = Color(0xFF4DB6AC),
            background = Color(0xFF101311),
            onBackground = Color(0xFFE1E5E2),
            surface = Color(0xFF101311),
            onSurface = Color(0xFFE1E5E2),
            surfaceVariant = Color(0xFF202822),
            onSurfaceVariant = Color(0xFFB4C0B7),
            surfaceContainerLowest = Color(0xFF0C0F0D),
            surfaceContainerLow = Color(0xFF151916),
            surfaceContainer = Color(0xFF191F1B),
            surfaceContainerHigh = Color(0xFF202722),
            surfaceContainerHighest = Color(0xFF28312B),
            outline = Color(0xFF77857B),
            outlineVariant = Color(0xFF333E36)
        )

        setContent {
            MaterialTheme(colorScheme = emeraldDarkColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NotificationManagerApp(engine = engine, repository = repository)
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
    engine: HybridNotificationEngine,
    repository: PrefsRepository
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var targetRegexPackage by remember { mutableStateOf<String?>(null) }
    var targetRegexTitle by remember { mutableStateOf<String?>(null) }
    var targetRegexText by remember { mutableStateOf<String?>(null) }
    var targetDefaultAction by remember { mutableStateOf(RuleAction.DISMISS) }
    var navTriggerId by remember { mutableIntStateOf(0) }
    var highlightRuleFromLog by remember { mutableStateOf<String?>(null) }

    val logs by repository.auditLogsFlow.collectAsState()
    val rules by repository.rulesFlow.collectAsState()
    val density = LocalDensity.current
    val minHeightPx = with(density) { 28.dp.toPx() }
    val maxHeightPx = with(density) { 380.dp.toPx() }
    val sheetHeightPx = remember { Animatable(minHeightPx) }
    val sheetScope = rememberCoroutineScope()

    Scaffold(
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
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            Box(modifier = Modifier.fillMaxSize().padding(bottom = 28.dp)) {
            when (selectedTab) {
                0 -> ShadeScreen(
                    engine = engine,
                    onNavigateToRegex = { pkg, sampleTitle, sampleText, defaultAction ->
                        targetRegexPackage = pkg
                        targetRegexTitle = sampleTitle
                        targetRegexText = sampleText
                        targetDefaultAction = defaultAction
                        navTriggerId++
                        selectedTab = 2
                    },
                    onOpenSettingsTab = { selectedTab = 2 },
                    onOpenSnoozedTab = { selectedTab = 1 }
                )
                1 -> SnoozeRegistryScreen(
                    engine = engine,
                    repository = repository,
                    onOpenSettingsTab = { selectedTab = 2 },
                    onOpenShadeTab = { selectedTab = 0 }
                )
                2 -> DaemonAndAuditScreen(
                    engine = engine,
                    repository = repository,
                    preselectedPackage = targetRegexPackage,
                    preselectedTitle = targetRegexTitle,
                    preselectedText = targetRegexText,
                    preselectedAction = targetDefaultAction,
                    triggerId = navTriggerId,
                    externalHighlightRuleId = highlightRuleFromLog,
                    onOpenShadeTab = { selectedTab = 0 }
                )
            }
            }

            val currentSheetHeightDp = with(density) { sheetHeightPx.value.toDp() }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(currentSheetHeightDp),
                shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                color = NavigationBarDefaults.containerColor,
                tonalElevation = NavigationBarDefaults.Elevation,
                shadowElevation = 8.dp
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
                    if (sheetHeightPx.value > minHeightPx + 10f) {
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
                                        val logAccent = when {
                                            entry.message.contains("УДАЛЕНО") || entry.message.contains("ОТФИЛЬТРОВАНО") -> DesignTokens.StatusDanger
                                            entry.message.contains("УСЫПЛЕНО ПРАВИЛОМ") -> DesignTokens.StatusInfo
                                            entry.message.contains("УСЫПЛЕНО") -> DesignTokens.StatusWarning
                                            entry.message.contains("ПРОПУЩЕНО") -> DesignTokens.StatusSafe
                                            entry.message.contains("[ТЕСТ]") || entry.message.contains("РАЗБУЖЕНО") -> DesignTokens.StatusInfo
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        val dismissMatch = Regex("""(?:Фильтр|Удаление) #(\d+)""").find(entry.message)
                                        val snoozeMatch = Regex("""(?:Усыпление|Скрытие) #(\d+)""").find(entry.message)
                                        val targetRule = when {
                                            dismissMatch != null -> dismissRules.getOrNull((dismissMatch.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) - 1)
                                            snoozeMatch != null -> snoozeRules.getOrNull((snoozeMatch.groupValues.getOrNull(1)?.toIntOrNull() ?: 0) - 1)
                                            else -> null
                                        }
                                        Surface(
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                if (targetRule != null) {
                                                    highlightRuleFromLog = targetRule.id
                                                    selectedTab = 2
                                                    sheetScope.launch { sheetHeightPx.animateTo(minHeightPx, tween(200)) }
                                                }
                                            },
                                            shape = DesignTokens.ChipShape,
                                            color = logAccent.copy(alpha = 0.08f),
                                            border = BorderStroke(1.dp, logAccent.copy(alpha = 0.3f))
                                        ) {
                                            Text(entry.message, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = logAccent, modifier = Modifier.padding(10.dp))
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
