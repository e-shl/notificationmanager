package com.notificationmanager.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.notificationmanager.app.data.PrefsRepository
import com.notificationmanager.app.engine.HybridNotificationEngine
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.RuleAction

class DaemonNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: DaemonNotificationListener? = null
        var onConnectionChanged: (() -> Unit)? = null
    }

    private lateinit var repository: PrefsRepository

    override fun onCreate() {
        super.onCreate()
        repository = PrefsRepository(applicationContext)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        onConnectionChanged?.invoke()
        sweepActiveNotifications()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        onConnectionChanged?.invoke()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        processSingleSbn(sbn)
        sweepActiveNotifications(excludeKey = sbn.key)
    }

    fun sweepActiveNotifications(excludeKey: String? = null) { val currentList = runCatching { activeNotifications }.getOrNull() ?: return; for (item in currentList) { if (item.key != excludeKey) processSingleSbn(item) } }

    private fun processSingleSbn(sbn: StatusBarNotification) {
        val extras = sbn.notification?.extras
        val isTest = extras?.getBoolean("is_test", false) == true
        if (sbn.packageName == packageName && !isTest) return
        if (!isTest && (sbn.notification?.category == Notification.CATEGORY_TRANSPORT || extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true)) return

        val effectivePkg = if (isTest) extras?.getString("test_pkg")?.ifBlank { "*" } ?: "*" else sbn.packageName
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val fullText = "$title $text".trim()
        val shortId = NotificationClassifier.extractShortId(sbn.key)
        val prefix = if (isTest) "[\u0422\u0415\u0421\u0422] " else ""

        if (isTest) {
            val draftWhite = extras?.getString("draft_white").orEmpty()
            val draftBlack = extras?.getString("draft_black").orEmpty()
            if (draftWhite.isNotBlank() || draftBlack.isNotBlank()) {
                if (draftWhite.isNotBlank()) {
                    val wMatch = runCatching { Regex(draftWhite, RegexOption.IGNORE_CASE).find(fullText) }.getOrNull()
                    if (wMatch != null) {
                        repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> \u041F\u0420\u041E\u041F\u0423\u0429\u0415\u041D\u041E (\u0427\u0435\u0440\u043D\u043E\u0432\u0438\u043A, \u0438\u0441\u043A\u043B\u044E\u0447\u0435\u043D\u0438\u0435: \u00AB${wMatch.value}\u00BB)")
                        return
                    }
                }
                if (draftBlack.isNotBlank()) {
                    val bMatch = runCatching { Regex(draftBlack, RegexOption.IGNORE_CASE).find(fullText) }.getOrNull()
                    if (bMatch != null) {
                        cancelNotification(sbn.key)
                        repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> \u0423\u0414\u0410\u041B\u0415\u041D\u041E (\u0427\u0435\u0440\u043D\u043E\u0432\u0438\u043A \u0438\u0437 \u0444\u043E\u0440\u043C\u044B, \u0441\u043E\u0432\u043F\u0430\u043B\u043E: \u00AB${bMatch.value}\u00BB)")
                        return
                    }
                }
            }
        }

        val rules = repository.getRules()
        var dismissIndex = 0
        var snoozeIndex = 0
        for (rule in rules) {
            val groupNum = if (rule.action == RuleAction.DISMISS) ++dismissIndex else ++snoozeIndex
            val groupLabel = if (rule.action == RuleAction.DISMISS) "Фильтр #$groupNum" else "Усыпление #$groupNum"
            if (!rule.enabled) continue
            if (rule.packageName != "*" && rule.packageName != effectivePkg) continue

            if (rule.whiteListRegex.isNotBlank()) {
                val whiteMatch = runCatching {
                    Regex(rule.whiteListRegex, RegexOption.IGNORE_CASE).find(fullText)
                }.getOrNull()
                if (whiteMatch != null) {
                    if (isTest) {
                        repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> ПРОПУЩЕНО ($groupLabel, исключение: «${whiteMatch.value}»)")
                    }
                    return
                }
            }

            val blockedToken = rule.findBlockedMatch(title, text)
            if (blockedToken != null) {
                if (rule.action == RuleAction.SNOOZE_100Y) {
                    snoozeNotification(sbn.key, HybridNotificationEngine.ONE_YEAR_MS)
                    repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> УСЫПЛЕНО ПРАВИЛОМ ($groupLabel, совпало: «$blockedToken»)")
                } else {
                    cancelNotification(sbn.key)
                    repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> ОТФИЛЬТРОВАНО ПРАВИЛОМ ($groupLabel, совпало: «$blockedToken»)")
                }
                return
            }
        }

        if (isTest) {
            repository.appendAuditLog("$prefix[$effectivePkg:$shortId] -> \u041D\u0415 \u0421\u0420\u0410\u0411\u041E\u0422\u0410\u041B\u041E (\u0441\u043E\u0432\u043F\u0430\u0434\u0435\u043D\u0438\u0439 \u043D\u0435 \u043D\u0430\u0439\u0434\u0435\u043D\u043E)")
        }
    }
}