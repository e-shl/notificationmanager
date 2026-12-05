package com.notificationmanager.app.model

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

object NotificationClassifier {

    private val PERSISTENT_CATEGORIES = setOf(
        Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_STATUS,
        Notification.CATEGORY_PROGRESS
    )

    private val SYSTEM_UI_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.oplus.notificationmanager",
        "com.coloros.notificationmanager"
    )

    fun extractShortId(key: String): String {
        val parts = key.split("|")
        return parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: key.hashCode().toString()
    }

    fun extractTitleAndText(
        extras: Bundle?,
        emptyTitleFallback: String = "",
        emptyTextFallback: String = ""
    ): Pair<String, String> {
        if (extras == null) return Pair(emptyTitleFallback, emptyTextFallback)

        val title = listOf(
            Notification.EXTRA_TITLE,
            Notification.EXTRA_TITLE_BIG,
            Notification.EXTRA_CONVERSATION_TITLE
        ).firstNotNullOfOrNull { key ->
            extras.getCharSequence(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

        val directText = listOf(
            Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_INFO_TEXT
        ).firstNotNullOfOrNull { key ->
            extras.getCharSequence(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

        val text = directText.ifEmpty {
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            lines?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?.joinToString(" • ")
                .orEmpty()
        }

        return Pair(
            title.ifEmpty { emptyTitleFallback },
            text.ifEmpty { emptyTextFallback }
        )
    }

    fun classifyFromSbn(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap?,
        emptyTitleFallback: String = "",
        emptyTextFallback: String = ""
    ): ActiveNotificationItem {
        val notif = sbn.notification
        val flags = notif.flags
        val extras = notif.extras
        val (title, text) = extractTitleAndText(extras, emptyTitleFallback, emptyTextFallback)

        var channelId = ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rankingMap != null) {
            val ranking = NotificationListenerService.Ranking()
            if (rankingMap.getRanking(sbn.key, ranking)) {
                channelId = ranking.channel?.id.orEmpty()
            }
        }

        return classifyFromRaw(
            key = sbn.key,
            packageName = sbn.packageName,
            title = title,
            text = text,
            flags = flags,
            category = notif.category,
            channelId = channelId,
            emptyTitleFallback = emptyTitleFallback,
            emptyTextFallback = emptyTextFallback,
            timestamp = sbn.postTime
        )
    }

    fun classifyFromHistory(
        entry: NotificationHistoryEntry,
        emptyTitleFallback: String = "",
        emptyTextFallback: String = ""
    ): ActiveNotificationItem = classifyFromRaw(
        key = entry.key,
        packageName = entry.packageName,
        title = entry.title,
        text = entry.text,
        flags = entry.flags,
        category = entry.category,
        channelId = entry.channelId,
        emptyTitleFallback = emptyTitleFallback,
        emptyTextFallback = emptyTextFallback,
        timestamp = entry.timestamp
    ).copy(isOnlyInHistory = true)

    fun classifyFromRaw(
        key: String,
        packageName: String,
        title: String,
        text: String,
        flags: Int,
        category: String?,
        channelId: String = "",
        emptyTitleFallback: String = "",
        emptyTextFallback: String = "",
        timestamp: Long = 0L
    ): ActiveNotificationItem {
        val chips = mutableListOf<String>()
        if ((flags and Notification.FLAG_NO_CLEAR) != 0) chips.add("NO_CLEAR")
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) chips.add("ONGOING")
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) chips.add("FG_SERVICE")

        val isSystemUiBanner = packageName in SYSTEM_UI_PACKAGES &&
            (channelId.equals("ZEN", ignoreCase = true) ||
                channelId.contains("DND", ignoreCase = true) ||
                category == Notification.CATEGORY_SYSTEM ||
                category == Notification.CATEGORY_STATUS)

        if (isSystemUiBanner && chips.isEmpty()) {
            chips.add("SYS_DND")
        } else if (packageName in SYSTEM_UI_PACKAGES && chips.isEmpty()) {
            chips.add("SYS_UI")
        }

        if (channelId.isNotBlank()) {
            chips.add("ch:$channelId")
        }
        if (chips.isEmpty()) chips.add("NONE")

        val isPersistent = (flags and Notification.FLAG_NO_CLEAR) != 0 ||
            (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            (category != null && category in PERSISTENT_CATEGORIES) ||
            isSystemUiBanner

        return ActiveNotificationItem(
            key = key,
            packageName = packageName,
            shortId = extractShortId(key),
            title = title.ifEmpty { emptyTitleFallback },
            text = text.ifEmpty { emptyTextFallback },
            category = category ?: "none",
            channelId = channelId,
            flagChips = chips,
            group = if (isPersistent) SuppressionGroup.SYS_SNOOZE else SuppressionGroup.REGEX_CANCEL,
            timestamp = timestamp
        )
    }
}