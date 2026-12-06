package com.notificationmanager.app.model

import android.graphics.drawable.Drawable

enum class SuppressionGroup {
    SYS_SNOOZE,
    REGEX_CANCEL
}

enum class RuleAction {
    DISMISS,
    SNOOZE_100Y
}

enum class CombineMode {
    AND,
    OR
}

data class AppMeta(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

data class ActiveNotificationItem(
    val key: String,
    val packageName: String,
    val shortId: String,
    val title: String,
    val text: String,
    val category: String,
    val channelId: String,
    val flagChips: List<String>,
    val group: SuppressionGroup,
    val isOnlyInHistory: Boolean = false,
    val timestamp: Long = 0L
)

data class NotificationHistoryEntry(
    val key: String,
    val packageName: String,
    val shortId: String,
    val title: String,
    val text: String,
    val flags: Int,
    val category: String,
    val channelId: String,
    val timestamp: Long,
    val status: String
)

data class SnoozedNotificationItem(
    val key: String,
    val packageName: String,
    val shortId: String,
    val untilMillis: Long,
    val title: String = "",
    val text: String = "",
    val channelId: String = "",
    val category: String = ""
)

data class RuleDraftSeed(
    val packageName: String,
    val title: String = "",
    val text: String = "",
    val channelId: String = "",
    val key: String = "",
    val category: String = "",
    val defaultAction: RuleAction = RuleAction.DISMISS
)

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
    val combineMode: CombineMode = CombineMode.AND,
    val channelIdRegex: String = "",
    val keyRegex: String = "",
    val categoryRegex: String = ""
) {
    private fun matchToken(pattern: String, target: String): String? {
        if (pattern.isBlank() || target.isBlank()) return null
        return runCatching { Regex(pattern, RegexOption.IGNORE_CASE).find(target)?.value }.getOrNull()
    }

    fun matchesChannel(channelId: String): Boolean {
        if (channelIdRegex.isBlank()) return true
        if (channelId.isBlank()) return false
        return matchToken(channelIdRegex, channelId) != null
    }

    fun matchesKey(notifKey: String): Boolean {
        if (keyRegex.isBlank()) return true
        if (notifKey.isBlank()) return false
        return matchToken(keyRegex, notifKey) != null
    }

    fun matchesCategory(category: String): Boolean {
        if (categoryRegex.isBlank()) return true
        if (category.isBlank() || category == "none" || category == "-" || category == "\u2014") return false
        return matchToken(categoryRegex, category) != null
    }

    fun findWhiteMatch(title: String, text: String): String? {
        if (whiteListRegex.isBlank()) return null
        val full = "$title $text".trim()
        return matchToken(whiteListRegex, full)
    }

    fun findBlockedMatch(title: String, text: String, channelId: String = "", notifKey: String = "", category: String = ""): String? {
        if (!matchesChannel(channelId)) return null
        if (!matchesKey(notifKey)) return null
        if (!matchesCategory(category)) return null
        val extraToken = when {
            keyRegex.isNotBlank() -> "key:$notifKey"
            channelIdRegex.isNotBlank() -> "ch:$channelId"
            categoryRegex.isNotBlank() -> "cat:$category"
            else -> null
        }
        return if (useSingleField) {
            if (blackListRegex.isBlank()) return extraToken
            val full = "$title $text".trim()
            matchToken(blackListRegex, full)
        } else {
            val hasTitlePat = titleRegex.isNotBlank()
            val hasTextPat = textRegex.isNotBlank()
            if (!hasTitlePat && !hasTextPat) return extraToken
            val mTitle = if (hasTitlePat) matchToken(titleRegex, title) else null
            val mText = if (hasTextPat) matchToken(textRegex, text) else null
            when (combineMode) {
                CombineMode.AND -> {
                    val titleOk = !hasTitlePat || mTitle != null
                    val textOk = !hasTextPat || mText != null
                    if (titleOk && textOk) listOfNotNull(mTitle, mText).joinToString(" + ").ifEmpty { null } else null
                }
                CombineMode.OR -> mTitle ?: mText
            }
        }
    }
}

enum class PreviewVerdict {
    ALLOWED_BY_DRAFT_WHITE,
    DELETED_BY_DRAFT,
    ALLOWED_BY_RULE_WHITE,
    DELETED_BY_RULE,
    PASSED_NO_MATCH
}

data class RegexPreviewResult(
    val verdict: PreviewVerdict,
    val description: String,
    val matchedRuleIndex: Int? = null,
    val matchedToken: String? = null,
    val matchedRuleId: String? = null
)

data class AuditLogEntry(
    val timestamp: Long,
    val message: String,
    val type: String = "",
    val ruleId: String? = null,
    val seed: RuleDraftSeed? = null
)

data class EngineStatus(
    val isDaemonEnabled: Boolean,
    val isNotifAccessGranted: Boolean,
    val isShizukuReady: Boolean,
    val isBatteryUnrestricted: Boolean
) {
    val isDaemonActive: Boolean get() = isDaemonEnabled && isNotifAccessGranted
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
    val channelId: String = "",
    val linkedRuleId: String?
)