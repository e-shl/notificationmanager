package com.notificationmanager.app.engine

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
import com.notificationmanager.app.data.AppMetaCache
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.AppMeta
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.EngineStatus
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.NotificationHistoryEntry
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


class NotificationEngine(
    private val context: Context,
    private val repository: AppRepository
) {
    private val _permissionVersion = MutableStateFlow(0)
    val permissionVersion: StateFlow<Int> = _permissionVersion.asStateFlow()

    fun notifyPermissionChanged() { _permissionVersion.value += 1 }

    init { DaemonNotificationListener.onConnectionChanged = { notifyPermissionChanged() } }

    companion object {
        const val SNOOZE_YEARS = 100
        const val SNOOZE_100Y_MS = SNOOZE_YEARS * 31536000000L
        const val WAKE_UP_MS = 1L
    }

    fun getSnoozePeriodText(): String = when {
        SNOOZE_YEARS % 100 in 11..14 -> context.getString(R.string.period_years_many, SNOOZE_YEARS)
        SNOOZE_YEARS % 10 == 1 -> context.getString(R.string.period_years_1, SNOOZE_YEARS)
        SNOOZE_YEARS % 10 in 2..4 -> context.getString(R.string.period_years_2_4, SNOOZE_YEARS)
        else -> context.getString(R.string.period_years_many, SNOOZE_YEARS)
    }

    private val appMetaCache = AppMetaCache(context)

    fun getAppMeta(packageName: String): AppMeta = appMetaCache.resolve(packageName)

    fun getEngineStatus(): EngineStatus {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        return EngineStatus(
            isDaemonEnabled = isDaemonComponentEnabled(),
            isNotifAccessGranted = isDaemonPermissionGranted(),
            isShizukuReady = ShizukuBridge.isAvailable(),
            isBatteryUnrestricted = batteryOk
        )
    }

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
        repository.setDaemonUserEnabled(enabled)
        val cn = ComponentName(context, DaemonNotificationListener::class.java)
        val newState = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(cn, newState, PackageManager.DONT_KILL_APP)
    }

    fun restoreDaemonStateIfNeeded() {
        if (repository.isDaemonUserEnabled() && !isDaemonComponentEnabled()) {
            setDaemonComponentEnabled(true)
        }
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
        draftCombineMode: CombineMode,
        sampleChannelId: String = "",
        draftChannelRegex: String = "",
        sampleKey: String = "",
        draftKeyRegex: String = "",
        sampleCategory: String = "",
        draftCategoryRegex: String = ""
    ): RegexPreviewResult = RuleEvaluator.evaluatePreview(
        context = context,
        rules = repository.getRules(),
        sampleTitle = sampleTitle,
        sampleText = sampleText,
        targetPackage = targetPackage,
        draftWhiteRegex = draftWhiteRegex,
        draftUseSingleField = draftUseSingleField,
        draftBlackRegex = draftBlackRegex,
        draftTitleRegex = draftTitleRegex,
        draftTextRegex = draftTextRegex,
        draftCombineMode = draftCombineMode,
        sampleChannelId = sampleChannelId,
        draftChannelRegex = draftChannelRegex,
        sampleKey = sampleKey,
        draftKeyRegex = draftKeyRegex,
        sampleCategory = sampleCategory,
        draftCategoryRegex = draftCategoryRegex
    )

    suspend fun wakeSnoozedMatchingRule(rule: RegexRule): Int {
        if (rule.action != RuleAction.SNOOZE_100Y) return 0
        val snoozed = getSnoozedNotifications()
        val historyByKey = repository.getHistory().associateBy { it.key }
        var woken = 0
        for (item in snoozed) {
            if (rule.packageName != "*" && rule.packageName != item.packageName) continue
            val snap = historyByKey[item.key]
            val title = item.title.ifBlank { snap?.title.orEmpty() }
            val text = item.text.ifBlank { snap?.text.orEmpty() }
            val ch = item.channelId.ifBlank { snap?.channelId.orEmpty() }
            val matchesPattern = if (snap != null || title.isNotEmpty() || text.isNotEmpty() || ch.isNotEmpty()) {
                rule.findBlockedMatch(title, text, ch) != null
            } else {
                true
            }
            if (matchesPattern && wakeUpNotification(item.key)) woken++
        }
        return woken
    }

    suspend fun deleteRuleAndWakeSnoozed(rule: RegexRule): Int {
        repository.deleteRule(rule.id)
        return wakeSnoozedMatchingRule(rule)
    }

    suspend fun getAllNotificationListeners(): List<NotificationListenerEntry> = withContext(Dispatchers.IO) {
        ShizukuBridge.getAllListeners(context)
    }

    suspend fun getActiveNotifications(): List<ActiveNotificationItem> = withContext(Dispatchers.IO) {
        val emptyTitle = context.getString(R.string.notif_empty_title)
        val emptyText = context.getString(R.string.notif_empty_text)
        val listener = DaemonNotificationListener.instance
        val items = if (listener != null) {
            runCatching {
                val rankingMap = runCatching { listener.currentRanking }.getOrNull()
                listener.activeNotifications
                    .filter {
                        it.packageName != context.packageName &&
                                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                                it.notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) != true
                    }
                    .map { NotificationClassifier.classifyFromSbn(it, rankingMap, emptyTitle, emptyText) }
            }.getOrDefault(emptyList())
        } else if (ShizukuBridge.isAvailable()) {
            DumpsysNotificationParser.parseActive(
                ShizukuBridge.runShell("dumpsys notification --noredact"),
                context.packageName,
                emptyTitle,
                emptyText
            )
        } else {
            emptyList()
        }

        if (items.isNotEmpty()) {
            val now = System.currentTimeMillis()
            repository.syncActiveBatchToHistory(
                items.map { item ->
                    NotificationHistoryEntry(
                        key = item.key,
                        packageName = item.packageName,
                        shortId = item.shortId,
                        title = if (item.title == emptyTitle) "" else item.title,
                        text = if (item.text == emptyText) "" else item.text,
                        flags = 0,
                        category = item.category,
                        channelId = item.channelId,
                        timestamp = if (item.timestamp > 0L) item.timestamp else now,
                        status = ""
                    )
                }
            )
        }
        items
    }

    suspend fun getSnoozedNotifications(): List<SnoozedNotificationItem> = withContext(Dispatchers.IO) {
        val rawList = if (ShizukuBridge.isAvailable()) {
            DumpsysNotificationParser.parseSnoozed(ShizukuBridge.runShell("dumpsys notification --noredact"))
        } else {
            emptyList()
        }.ifEmpty {
            val listener = DaemonNotificationListener.instance
            if (listener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    listener.snoozedNotifications.map {
                        SnoozedNotificationItem(
                            key = it.key,
                            packageName = it.packageName,
                            shortId = NotificationClassifier.extractShortId(it.key),
                            untilMillis = 0L,
                            category = it.notification?.category.orEmpty()
                        )
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }
        if (rawList.isEmpty()) return@withContext emptyList()
        val historyByKey = repository.getHistory().associateBy { it.key }
        rawList.map { item ->
            val snap = historyByKey[item.key]
            if (snap != null) {
                item.copy(
                    title = item.title.ifBlank { snap.title },
                    text = item.text.ifBlank { snap.text },
                    channelId = item.channelId.ifBlank { snap.channelId },
                    category = item.category.ifBlank { snap.category }
                )
            } else {
                item
            }
        }
    }

    fun isForceSnoozedKey(key: String): Boolean = repository.isForceSnoozedKey(key)

    suspend fun snoozeForOneYear(item: ActiveNotificationItem): Boolean = withContext(Dispatchers.IO) {
        val period = getSnoozePeriodText()
        val isForced = item.group != SuppressionGroup.SYS_SNOOZE
        repository.markForceSnoozedKey(item.key, isForced)
        repository.updateHistoryStatus(item.key, "SNOOZED")
        val listener = DaemonNotificationListener.instance
        if (listener != null) {
            listener.snoozeNotification(item.key, SNOOZE_100Y_MS)
            val resId = if (isForced) R.string.log_force_snoozed else R.string.log_snoozed
            repository.appendAuditLog(context.getString(resId, item.packageName, item.shortId, period), "SNOOZE")
            return@withContext true
        }
        if (!ShizukuBridge.isAvailable()) return@withContext false
        val escapedKey = item.key.replace("'", "'\\''")
        ShizukuBridge.runShell("cmd notification snooze --for $SNOOZE_100Y_MS '$escapedKey'")
        val resId = if (isForced) R.string.log_force_snoozed_shizuku else R.string.log_snoozed_shizuku
        repository.appendAuditLog(context.getString(resId, item.packageName, item.shortId, period), "SNOOZE")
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
        nm.notify((System.currentTimeMillis() and 0x7FFFFFFF).toInt(), notif)
    }

    suspend fun wakeUpNotification(key: String): Boolean = withContext(Dispatchers.IO) {
        val shortId = NotificationClassifier.extractShortId(key)
        val pkg = key.split("|").getOrElse(1) { "unknown" }
        val listener = DaemonNotificationListener.instance
        if (listener != null) {
            repository.markForceSnoozedKey(key, false)
            listener.snoozeNotification(key, WAKE_UP_MS)
            repository.appendAuditLog(context.getString(R.string.log_woken, pkg, shortId), "WAKE")
            return@withContext true
        }
        if (!ShizukuBridge.isAvailable()) return@withContext false
        val escapedKey = key.replace("'", "'\\''")
        repository.markForceSnoozedKey(key, false)
        ShizukuBridge.runShell("cmd notification snooze --for $WAKE_UP_MS '$escapedKey'")
        repository.appendAuditLog(context.getString(R.string.log_woken_shizuku, pkg, shortId), "WAKE")
        true
    }
}
