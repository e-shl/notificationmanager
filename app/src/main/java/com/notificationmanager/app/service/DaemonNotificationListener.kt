package com.notificationmanager.app.service

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.notificationmanager.app.R
import com.notificationmanager.app.data.AppMetaCache
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.engine.RuleEvaluator
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.NotificationHistoryEntry
import com.notificationmanager.app.model.RuleAction
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap

class DaemonNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: DaemonNotificationListener? = null
        var onConnectionChanged: (() -> Unit)? = null
    }

    private lateinit var repository: AppRepository
    private lateinit var appMetaCache: AppMetaCache
    private val recentProcessedEvents = ConcurrentHashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val delayedSweepRunnable = Runnable { sweepActiveNotifications() }

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository.getInstance(applicationContext)
        appMetaCache = AppMetaCache(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        onConnectionChanged?.invoke()
        sweepActiveNotifications()
        mainHandler.removeCallbacks(delayedSweepRunnable)
        mainHandler.postDelayed(delayedSweepRunnable, 3000L)
        mainHandler.postDelayed(delayedSweepRunnable, 8000L)
    }

    override fun onListenerDisconnected() {
        mainHandler.removeCallbacks(delayedSweepRunnable)
        if (instance === this) instance = null
        onConnectionChanged?.invoke()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        processSingleSbn(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        repository.updateHistoryStatus(sbn.key, "REMOVED")
    }

    fun sweepActiveNotifications(excludeKey: String? = null) {
        val currentList = runCatching { activeNotifications }.getOrNull() ?: return
        for (item in currentList) {
            if (item.packageName != packageName) {
                appMetaCache.refreshFromSbn(this, item)
            }
            if (item.key != excludeKey) processSingleSbn(item)
        }
    }

    private fun processSingleSbn(sbn: StatusBarNotification) {
        val notif = sbn.notification ?: return
        val extras = notif.extras
        val isTest = extras?.getBoolean("is_test", false) == true
        val eventSignature = "${sbn.key}|${sbn.postTime}"
        val now = System.currentTimeMillis()
        val prevTime = recentProcessedEvents.put(eventSignature, now)
        if (prevTime != null && (isTest || (now - prevTime) < 2500L)) return
        if (recentProcessedEvents.size > 200) {
            recentProcessedEvents.entries.removeIf { !it.key.contains("|$packageName|") && (now - it.value) > 5000L }
        }
        if (sbn.packageName == packageName && !isTest) return
        if (!isTest && (notif.category == Notification.CATEGORY_TRANSPORT || extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true)) return

        val effectivePkg = if (isTest) extras?.getString("test_pkg")?.ifBlank { "*" } ?: "*" else sbn.packageName
        val (title, text) = NotificationClassifier.extractTitleAndText(extras)
        val fullText = "$title $text".trim()
        val shortId = NotificationClassifier.extractShortId(sbn.key)
        val prefix = if (isTest) getString(R.string.log_prefix_test) else ""

        var channelId = ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val ranking = Ranking()
                if (currentRanking.getRanking(sbn.key, ranking)) {
                    channelId = ranking.channel?.id.orEmpty()
                }
            }
        }
        val auditSeed = com.notificationmanager.app.model.RuleDraftSeed(
            packageName = effectivePkg,
            title = title,
            text = text,
            channelId = channelId,
            key = sbn.key,
            category = notif.category.orEmpty()
        )

        if (!isTest) {
            appMetaCache.refreshFromSbn(this, sbn)
            repository.recordHistoryEntry(
                NotificationHistoryEntry(
                    key = sbn.key,
                    packageName = sbn.packageName,
                    shortId = shortId,
                    title = title,
                    text = text,
                    flags = notif.flags,
                    category = notif.category ?: "none",
                    channelId = channelId,
                    timestamp = sbn.postTime,
                    status = ""
                )
            )
        }

        if (isTest && handleTestDraft(sbn.key, effectivePkg, shortId, prefix, fullText, extras)) return

        when (val outcome = RuleEvaluator.matchAgainstRules(repository.getRules(), effectivePkg, title, text, channelId, sbn.key, notif.category.orEmpty())) {
            is com.notificationmanager.app.engine.RuleMatchOutcome.AllowedByWhite -> {
                if (!isTest) repository.updateHistoryStatus(sbn.key, "ALLOWED")
                if (isTest) {
                    val label = formatRuleLabel(outcome.rule.action, outcome.groupNumber)
                    repository.appendAuditLog(
                        prefix + getString(R.string.log_rule_allowed, effectivePkg, shortId, label, outcome.token),
                        "ALLOW",
                        outcome.rule.id,
                        auditSeed
                    )
                }
            }
            is com.notificationmanager.app.engine.RuleMatchOutcome.BlockedByRule -> {
                val label = formatRuleLabel(outcome.rule.action, outcome.groupNumber)
                if (outcome.rule.action == RuleAction.SNOOZE_100Y) {
                    if (!isTest) repository.updateHistoryStatus(sbn.key, "SNOOZED")
                    snoozeNotification(sbn.key, NotificationEngine.SNOOZE_100Y_MS)
                    repository.appendAuditLog(
                        prefix + getString(R.string.log_rule_snoozed, effectivePkg, shortId, label, outcome.token),
                        "SNOOZE_RULE",
                        outcome.rule.id,
                        auditSeed
                    )
                } else {
                    if (!isTest) repository.updateHistoryStatus(sbn.key, "DISMISSED")
                    cancelNotification(sbn.key)
                    repository.appendAuditLog(
                        prefix + getString(R.string.log_rule_dismissed, effectivePkg, shortId, label, outcome.token),
                        "DISMISS",
                        outcome.rule.id,
                        auditSeed
                    )
                }
            }
            com.notificationmanager.app.engine.RuleMatchOutcome.NoMatch -> {
                if (isTest) {
                    repository.recordHistoryEntry(
                        NotificationHistoryEntry(
                            key = sbn.key,
                            packageName = effectivePkg,
                            shortId = shortId,
                            title = title,
                            text = text,
                            flags = notif.flags,
                            category = notif.category ?: "none",
                            channelId = channelId,
                            timestamp = sbn.postTime,
                            status = ""
                        )
                    )
                    repository.appendAuditLog(prefix + getString(R.string.log_test_no_match, effectivePkg, shortId), "TEST", null, auditSeed)
                }
            }
        }
    }

    private fun handleTestDraft(
        key: String,
        pkg: String,
        shortId: String,
        prefix: String,
        fullText: String,
        extras: android.os.Bundle?
    ): Boolean {
        val draftWhite = extras?.getString("draft_white").orEmpty()
        val draftBlack = extras?.getString("draft_black").orEmpty()
        if (draftWhite.isNotBlank()) {
            val wMatch = runCatching { Regex(draftWhite, RegexOption.IGNORE_CASE).find(fullText) }.getOrNull()
            if (wMatch != null) {
                repository.appendAuditLog(prefix + getString(R.string.log_test_allowed_draft, pkg, shortId, wMatch.value), "ALLOW")
                return true
            }
        }
        if (draftBlack.isNotBlank()) {
            val bMatch = runCatching { Regex(draftBlack, RegexOption.IGNORE_CASE).find(fullText) }.getOrNull()
            if (bMatch != null) {
                cancelNotification(key)
                repository.appendAuditLog(prefix + getString(R.string.log_test_deleted_draft, pkg, shortId, bMatch.value), "DISMISS")
                return true
            }
        }
        return false
    }

    private fun formatRuleLabel(action: RuleAction, number: Int): String =
        if (action == RuleAction.DISMISS) getString(R.string.log_rule_label_dismiss, number)
        else getString(R.string.log_rule_label_snooze, number)
}
