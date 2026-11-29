package com.notificationmanager.app.engine

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import com.notificationmanager.app.R
import com.notificationmanager.app.data.PrefsRepository
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.AppMeta
import com.notificationmanager.app.model.EngineStatus
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.PreviewVerdict
import com.notificationmanager.app.model.RegexPreviewResult
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.SnoozedNotificationItem
import com.notificationmanager.app.model.SuppressionGroup
import com.notificationmanager.app.service.DaemonNotificationListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

class HybridNotificationEngine(
    private val context: Context,
    private val repository: PrefsRepository
) {
    private val _permissionVersion = MutableStateFlow(0)
    val permissionVersion: StateFlow<Int> = _permissionVersion.asStateFlow()

    fun notifyPermissionChanged() { _permissionVersion.value += 1 }

    init { DaemonNotificationListener.onConnectionChanged = { notifyPermissionChanged() } }

    companion object {
        const val SNOOZE_YEARS = 100
        const val ONE_YEAR_MS = SNOOZE_YEARS * 31536000000L
        const val WAKE_UP_MS = 1L
        private val SYSTEM_LISTENER_WHITELIST = setOf("android", "com.google.android.ext.services", "a2")
    }

    fun getSnoozePeriodText(): String = when {
        SNOOZE_YEARS % 100 in 11..14 -> context.getString(R.string.period_years_many, SNOOZE_YEARS)
        SNOOZE_YEARS % 10 == 1 -> context.getString(R.string.period_years_1, SNOOZE_YEARS)
        SNOOZE_YEARS % 10 in 2..4 -> context.getString(R.string.period_years_2_4, SNOOZE_YEARS)
        else -> context.getString(R.string.period_years_many, SNOOZE_YEARS)
    }

    private val appMetaCache = ConcurrentHashMap<String, AppMeta>()

    fun getAppMeta(packageName: String): AppMeta {
        if (packageName.isBlank() || packageName == "*") {
            return AppMeta("*", context.getString(R.string.all_apps_label), null)
        }
        return appMetaCache.getOrPut(packageName) {
            runCatching {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(packageName, 0)
                val label = pm.getApplicationLabel(info).toString()
                val icon = runCatching { pm.getApplicationIcon(info) }.getOrNull()
                AppMeta(packageName, label, icon)
            }.getOrDefault(AppMeta(packageName, packageName, null))
        }
    }

    fun getDaemonProcessRamMb(): Int? {
        val targetProcess = "${context.packageName}:daemon"
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val pid = am?.runningAppProcesses?.firstOrNull { it.processName == targetProcess }?.pid
        if (pid != null && pid > 0) {
            val memInfo = am.getProcessMemoryInfo(intArrayOf(pid)).firstOrNull()
            val totalPssKb = memInfo?.totalPss ?: 0
            if (totalPssKb > 0) return (totalPssKb / 1024).coerceAtLeast(1)
        }
        if (isShizukuAvailable()) {
            val dump = runShizukuShell("dumpsys meminfo $targetProcess")
            val m = Regex("""TOTAL PSS:\s+(\d+)""").find(dump)
                ?: Regex("""TOTAL\s+(\d+)""").find(dump)
            val kb = m?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            if (kb > 0) return (kb / 1024).coerceAtLeast(1)
        }
        return null
    }

    fun getEngineStatus(): EngineStatus {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        return EngineStatus(
            isDaemonEnabled = isDaemonComponentEnabled(),
            isNotifAccessGranted = isDaemonPermissionGranted(),
            isShizukuReady = isShizukuAvailable(),
            isBatteryUnrestricted = batteryOk
        )
    }

    fun isShizukuAvailable(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun isDaemonComponentEnabled(): Boolean =
        context.packageManager.getComponentEnabledSetting(
            ComponentName(context, DaemonNotificationListener::class.java)
        ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun isDaemonPermissionGranted(): Boolean {
        val cn = ComponentName(context, DaemonNotificationListener::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm != null) return nm.isNotificationListenerAccessGranted(cn)
        }
        return Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            .orEmpty().contains(cn.flattenToShortString())
    }

    fun setDaemonComponentEnabled(enabled: Boolean) {
        val cn = ComponentName(context, DaemonNotificationListener::class.java)
        val newState = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(cn, newState, PackageManager.DONT_KILL_APP)
    }

    fun evaluateRegexPreview(
        sampleTitle: String,
        sampleText: String,
        targetPackage: String,
        draftWhiteRegex: String,
        draftUseSingleField: Boolean,
        draftBlackRegex: String,
        draftTitleRegex: String,
        draftTextRegex: String,
        draftCombineMode: CombineMode
    ): RegexPreviewResult {
        val cleanTitle = sampleTitle.trim()
        val cleanText = sampleText.trim()
        val combined = "$cleanTitle $cleanText".trim()
        val pkg = targetPackage.trim().ifEmpty { "*" }
        if (combined.isEmpty()) {
            return RegexPreviewResult(
                verdict = PreviewVerdict.PASSED_NO_MATCH,
                matchedRuleIndex = null,
                matchedToken = null,
                description = context.getString(R.string.preview_empty)
            )
        }

        if (draftWhiteRegex.isNotBlank()) {
            val whiteMatch = runCatching {
                Regex(draftWhiteRegex, RegexOption.IGNORE_CASE).find(combined)
            }.getOrNull()
            if (whiteMatch != null) {
                return RegexPreviewResult(
                    verdict = PreviewVerdict.ALLOWED_BY_DRAFT_WHITE,
                    matchedRuleIndex = null,
                    matchedToken = whiteMatch.value,
                    description = context.getString(R.string.preview_allowed_draft, whiteMatch.value)
                )
            }
        }

        val draftRule = RegexRule(
            id = "draft",
            packageName = pkg,
            whiteListRegex = draftWhiteRegex,
            blackListRegex = draftBlackRegex,
            useSingleField = draftUseSingleField,
            titleRegex = draftTitleRegex,
            textRegex = draftTextRegex,
            combineMode = draftCombineMode
        )
        val draftToken = draftRule.findBlockedMatch(cleanTitle, cleanText)
        if (draftToken != null) {
            return RegexPreviewResult(
                verdict = PreviewVerdict.DELETED_BY_DRAFT,
                matchedRuleIndex = null,
                matchedToken = draftToken,
                description = context.getString(R.string.preview_deleted_draft, draftToken)
            )
        }

        val rules = repository.getRules()
        var dismissIndex = 0
        var snoozeIndex = 0
        for (rule in rules) {
            val groupNum = if (rule.action == RuleAction.DISMISS) ++dismissIndex else ++snoozeIndex
            if (!rule.enabled) continue
            if (rule.packageName != "*" && pkg != "*" && rule.packageName != pkg) continue

            if (rule.whiteListRegex.isNotBlank()) {
                val wMatch = runCatching {
                    Regex(rule.whiteListRegex, RegexOption.IGNORE_CASE).find(combined)
                }.getOrNull()
                if (wMatch != null) {
                    return RegexPreviewResult(
                        verdict = PreviewVerdict.ALLOWED_BY_RULE_WHITE,
                        matchedRuleIndex = groupNum,
                        matchedToken = wMatch.value,
                        description = context.getString(R.string.preview_allowed_rule, groupNum, wMatch.value)
                    )
                }
            }
            val bToken = rule.findBlockedMatch(cleanTitle, cleanText)
            if (bToken != null) {
                return RegexPreviewResult(
                    verdict = PreviewVerdict.DELETED_BY_RULE,
                    matchedRuleIndex = groupNum,
                    matchedToken = bToken,
                    description = context.getString(R.string.preview_deleted_rule, groupNum, bToken)
                )
            }
        }

        return RegexPreviewResult(
            verdict = PreviewVerdict.PASSED_NO_MATCH,
            matchedRuleIndex = null,
            matchedToken = null,
            description = context.getString(R.string.preview_no_match)
        )
    }

    suspend fun deleteRuleAndWakeSnoozed(rule: RegexRule): Int {
        repository.deleteRule(rule.id)
        if (rule.action != RuleAction.SNOOZE_100Y) return 0
        val snoozed = getSnoozedNotifications()
        var woken = 0
        for (item in snoozed) {
            if (rule.packageName == "*" || rule.packageName == item.packageName) {
                if (wakeUpNotification(item.key)) woken++
            }
        }
        return woken
    }

    suspend fun getThirdPartyNotificationListeners(): List<String> = withContext(Dispatchers.IO) {
        val found = linkedSetOf<String>()
        if (isShizukuAvailable()) {
            val dump = runShizukuShell("dumpsys notification --noredact")
            var inListeners = false
            for (rawLine in dump.lines()) {
                val line = rawLine.trim()
                if (line.startsWith("Live notification listeners")) {
                    inListeners = true
                    continue
                }
                if (inListeners) {
                    if (line.startsWith("Snoozed notifications") || line.isEmpty()) break
                    val m = Regex("""ComponentInfo\{([^/]+)/([^}]+)\}""").find(line)
                    val pkg = m?.groupValues?.getOrNull(1).orEmpty()
                    val cls = m?.groupValues?.getOrNull(2).orEmpty()
                    if (pkg.isNotEmpty() && pkg != context.packageName && pkg !in SYSTEM_LISTENER_WHITELIST && !pkg.startsWith("com.android.")) {
                        found.add("$pkg ($cls)")
                    }
                }
            }
        }
        val raw = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        if (raw.isNotBlank()) {
            raw.split(":").forEach { entry ->
                val pkg = entry.substringBefore("/").trim()
                val cls = entry.substringAfter("/", "").trim()
                if (pkg.isNotEmpty() && pkg != context.packageName && pkg !in SYSTEM_LISTENER_WHITELIST && !pkg.startsWith("com.android.")) {
                    val formatted = if (cls.isNotEmpty()) "$pkg ($cls)" else pkg
                    if (found.none { it.startsWith("$pkg ") }) found.add(formatted)
                }
            }
        }
        found.toList()
    }

    suspend fun getActiveNotifications(): List<ActiveNotificationItem> = withContext(Dispatchers.IO) {
        val listener = DaemonNotificationListener.instance
        if (listener != null) {
            return@withContext runCatching {
                val rankingMap = runCatching { listener.currentRanking }.getOrNull()
                listener.activeNotifications
                    .filter {
                        it.packageName != context.packageName &&
                                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                                it.notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) != true
                    }
                    .map { NotificationClassifier.classifyFromSbn(it, rankingMap) }
            }.getOrDefault(emptyList())
        }
        if (!isShizukuAvailable()) return@withContext emptyList()
        DumpsysNotificationParser.parseActive(runShizukuShell("dumpsys notification --noredact"), context.packageName)
    }

    suspend fun getSnoozedNotifications(): List<SnoozedNotificationItem> = withContext(Dispatchers.IO) {
        if (isShizukuAvailable()) {
            val fromDump = DumpsysNotificationParser.parseSnoozed(runShizukuShell("dumpsys notification --noredact"))
            if (fromDump.isNotEmpty()) return@withContext fromDump
        }
        val listener = DaemonNotificationListener.instance
        if (listener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return@withContext runCatching {
                listener.snoozedNotifications.map {
                    SnoozedNotificationItem(it.key, it.packageName, NotificationClassifier.extractShortId(it.key), 0L)
                }
            }.getOrDefault(emptyList())
        }
        emptyList()
    }

    fun isForceSnoozedKey(key: String): Boolean = repository.isForceSnoozedKey(key)

    private fun markForceSnoozedKey(key: String, forced: Boolean) = repository.markForceSnoozedKey(key, forced)

    suspend fun snoozeForOneYear(item: ActiveNotificationItem): Boolean = withContext(Dispatchers.IO) {
        val period = getSnoozePeriodText()
        val isForced = item.group != SuppressionGroup.SYS_SNOOZE
        markForceSnoozedKey(item.key, isForced)
        val listener = DaemonNotificationListener.instance
        if (listener != null) {
            listener.snoozeNotification(item.key, ONE_YEAR_MS)
            val resId = if (isForced) R.string.log_force_snoozed else R.string.log_snoozed
            repository.appendAuditLog(context.getString(resId, item.packageName, item.shortId, period))
            return@withContext true
        }
        if (!isShizukuAvailable()) return@withContext false
        val escapedKey = item.key.replace("'", "'\\''")
        runShizukuShell("cmd notification snooze --for $ONE_YEAR_MS '$escapedKey'")
        val resId = if (isForced) R.string.log_force_snoozed_shizuku else R.string.log_snoozed_shizuku
        repository.appendAuditLog(context.getString(resId, item.packageName, item.shortId, period))
        true
    }

    fun sendSystemTestNotification(
        draftPkg: String,
        draftWhite: String,
        draftBlack: String,
        customSampleText: String = ""
    ) {
        val rules = repository.getRules()
        val targetPkg = draftPkg.trim().ifEmpty { rules.firstOrNull()?.packageName ?: "*" }
        val rawSource = customSampleText.trim()
            .ifEmpty { draftBlack.trim() }
            .ifEmpty { rules.firstOrNull()?.blackListRegex.orEmpty() }
        val sampleText = rawSource
            .split("|").firstOrNull().orEmpty()
            .replace("""\""", "")
            .ifBlank { context.getString(R.string.test_notif_default_text) }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "test_filter_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Test Filter", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val extras = Bundle().apply {
            putBoolean("is_test", true)
            putString("test_pkg", targetPkg)
            putString("draft_white", draftWhite.trim())
            putString("draft_black", draftBlack.trim())
        }
        val notif = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.test_notif_title, targetPkg))
            .setContentText(sampleText)
            .addExtras(extras)
            .build()
        nm.notify(99999, notif)
    }

    suspend fun wakeUpNotification(key: String): Boolean = withContext(Dispatchers.IO) {
        val shortId = NotificationClassifier.extractShortId(key)
        val pkg = key.split("|").getOrElse(1) { "unknown" }
        val listener = DaemonNotificationListener.instance
        if (listener != null) {
            markForceSnoozedKey(key, false)
            listener.snoozeNotification(key, WAKE_UP_MS)
            repository.appendAuditLog(context.getString(R.string.log_woken, pkg, shortId))
            return@withContext true
        }
        if (!isShizukuAvailable()) return@withContext false
        val escapedKey = key.replace("'", "'\\''")
        markForceSnoozedKey(key, false)
        runShizukuShell("cmd notification snooze --for $WAKE_UP_MS '$escapedKey'")
        repository.appendAuditLog(context.getString(R.string.log_woken_shizuku, pkg, shortId))
        true
    }

    private fun runShizukuShell(command: String): String = try {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        process.waitFor()
        output
    } catch (_: Throwable) { "" }
}
