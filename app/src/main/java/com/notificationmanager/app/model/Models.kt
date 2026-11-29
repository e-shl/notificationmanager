package com.notificationmanager.app.model

import android.app.Notification
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

enum class SuppressionGroup {
    SYS_SNOOZE,    // Безопасные постоянные плашки (VPN, фоновые службы, SYS_UI)
    REGEX_CANCEL   // Разовые пуши, банки, мессенджеры (Snooze жёстко заблокирован)
}

data class EngineStatus(
    val isDaemonEnabled: Boolean,
    val isNotifAccessGranted: Boolean,
    val isShizukuReady: Boolean,
    val isBatteryUnrestricted: Boolean
) {
    val isDaemonActive: Boolean get() = isDaemonEnabled && isNotifAccessGranted
    val hasAnyAccess: Boolean get() = isDaemonActive || isShizukuReady
}

data class AppMeta(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

data class RegexPreviewResult(
    val verdict: PreviewVerdict,
    val matchedRuleIndex: Int?,
    val matchedToken: String?,
    val description: String
)

enum class PreviewVerdict {
    DELETED_BY_DRAFT,
    ALLOWED_BY_DRAFT_WHITE,
    DELETED_BY_RULE,
    ALLOWED_BY_RULE_WHITE,
    PASSED_NO_MATCH
}

data class ActiveNotificationItem(
    val key: String,
    val packageName: String,
    val shortId: String,
    val title: String,
    val text: String,
    val flagsText: String,
    val flagChips: List<String>,
    val channelId: String,
    val category: String,
    val group: SuppressionGroup
)

data class SnoozedNotificationItem(
    val key: String,
    val packageName: String,
    val shortId: String,
    val untilMillis: Long
)

enum class RuleAction {
    DISMISS,
    SNOOZE_100Y
}

enum class CombineMode {
    AND,
    OR
}

data class RegexRule(
    val id: String,
    val packageName: String,
    val whiteListRegex: String,
    val blackListRegex: String,
    val enabled: Boolean = true,
    val action: RuleAction = RuleAction.DISMISS,
    val useSingleField: Boolean = true,
    val titleRegex: String = "",
    val textRegex: String = "",
    val combineMode: CombineMode = CombineMode.AND
) {
    fun findBlockedMatch(title: String, text: String): String? {
        if (useSingleField) {
            if (blackListRegex.isBlank()) return null
            val full = "$title $text".trim()
            return runCatching { Regex(blackListRegex, RegexOption.IGNORE_CASE).find(full)?.value }.getOrNull()
        }
        val hasTitle = titleRegex.isNotBlank()
        val hasText = textRegex.isNotBlank()
        if (!hasTitle && !hasText) return null

        val tMatch = if (hasTitle) {
            runCatching { Regex(titleRegex, RegexOption.IGNORE_CASE).find(title)?.value }.getOrNull()
        } else null
        val bMatch = if (hasText) {
            runCatching { Regex(textRegex, RegexOption.IGNORE_CASE).find(text)?.value }.getOrNull()
        } else null

        return when {
            hasTitle && hasText -> {
                if (combineMode == CombineMode.AND) {
                    if (tMatch != null && bMatch != null) "$tMatch + $bMatch" else null
                } else {
                    tMatch ?: bMatch
                }
            }
            hasTitle -> tMatch
            else -> bMatch
        }
    }
}

data class RuleImportResult(
    val imported: Int,
    val skippedDuplicates: Int
)

data class SnoozedBackupEntry(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val linkedRuleId: String?
)

data class AuditLogEntry(
    val timestamp: Long,
    val message: String
)

object NotificationClassifier {

    private val UNSAFE_CATEGORIES = setOf(
        Notification.CATEGORY_CALL,
        Notification.CATEGORY_ALARM,
        Notification.CATEGORY_ERROR,
        Notification.CATEGORY_MESSAGE
    )

    fun extractShortId(key: String): String {
        val parts = key.split("|")
        return if (parts.size >= 3) parts[2] else key.hashCode().toString()
    }

    fun extractTitleAndText(extras: Bundle?): Pair<String, String> {
        if (extras == null) return "" to ""

        fun clean(key: String): String {
            val raw = extras.getCharSequence(key)?.toString()?.trim().orEmpty()
            return if (raw.equals("null", ignoreCase = true)) "" else raw
        }

        val title = clean(Notification.EXTRA_TITLE)
            .ifEmpty { clean(Notification.EXTRA_CONVERSATION_TITLE) }

        val text = clean(Notification.EXTRA_TEXT)
            .ifEmpty { clean(Notification.EXTRA_BIG_TEXT) }
            .ifEmpty { clean(Notification.EXTRA_SUB_TEXT) }

        return title to text
    }

    fun classifyFromSbn(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap? = null
    ): ActiveNotificationItem {
        val n = sbn.notification
        val flags = n.flags
        val category = n.category ?: "none"

        val hasNoClear = (flags and Notification.FLAG_NO_CLEAR) != 0
        val hasFgService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        val hasOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isNonClearable = !sbn.isClearable

        var channelIdInfo = ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rankingMap != null) {
            runCatching {
                val ranking = NotificationListenerService.Ranking()
                if (rankingMap.getRanking(sbn.key, ranking)) {
                    channelIdInfo = ranking.channel?.id.orEmpty()
                }
            }
        }

        val isDndNoticeChannel = channelIdInfo == "channel_dnd_notice"

        val flagList = buildList {
            if (hasNoClear) add("NO_CLEAR")
            if (hasFgService) add("FOREGROUND_SERVICE")
            if (hasOngoing) add("ONGOING")
            if (isNonClearable && !hasNoClear && !hasOngoing) add("NON_CLEARABLE")
            if (isDndNoticeChannel) add("SYS_DND")
            if (channelIdInfo.isNotEmpty()) add("ch:$channelIdInfo")
        }

        val isPersistent = hasNoClear || hasFgService || hasOngoing || isNonClearable || isDndNoticeChannel
        val isSafeCategory = category !in UNSAFE_CATEGORIES

        val group = if (isPersistent && isSafeCategory) {
            SuppressionGroup.SYS_SNOOZE
        } else {
            SuppressionGroup.REGEX_CANCEL
        }

        val (title, text) = extractTitleAndText(n.extras)

        return ActiveNotificationItem(
            key = sbn.key,
            packageName = sbn.packageName,
            shortId = extractShortId(sbn.key),
            title = title.ifEmpty { "(Без заголовка)" },
            text = text.ifEmpty { "(Без текста)" },
            flagsText = if (flagList.isEmpty()) "NONE" else flagList.joinToString(" | "),
            flagChips = flagList.ifEmpty { listOf("NONE") },
            channelId = channelIdInfo,
            category = category,
            group = group
        )
    }

    fun classifyFromRaw(
        key: String,
        packageName: String,
        title: String,
        text: String,
        flags: Int,
        category: String?,
        channelId: String = ""
    ): ActiveNotificationItem {
        val hasNoClear = (flags and Notification.FLAG_NO_CLEAR) != 0
        val hasFgService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        val hasOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0

        val flagList = buildList {
            if (hasNoClear) add("NO_CLEAR")
            if (hasFgService) add("FOREGROUND_SERVICE")
            if (hasOngoing) add("ONGOING")
            if (channelId == "channel_dnd_notice") add("SYS_DND")
            if (channelId.isNotEmpty()) add("ch:$channelId")
        }

        val cat = category ?: "none"
        val isPersistent = hasNoClear || hasFgService || hasOngoing || channelId == "channel_dnd_notice"
        val group = if (isPersistent && cat !in UNSAFE_CATEGORIES) {
            SuppressionGroup.SYS_SNOOZE
        } else {
            SuppressionGroup.REGEX_CANCEL
        }

        return ActiveNotificationItem(
            key = key,
            packageName = packageName,
            shortId = extractShortId(key),
            title = title.ifEmpty { "(Без заголовка)" },
            text = text.ifEmpty { "(Без текста)" },
            flagsText = if (flagList.isEmpty()) "NONE" else flagList.joinToString(" | "),
            flagChips = flagList.ifEmpty { listOf("NONE") },
            channelId = channelId,
            category = cat,
            group = group
        )
    }
}
