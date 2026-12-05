package com.notificationmanager.app.engine

import android.app.Notification
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.NotificationClassifier
import com.notificationmanager.app.model.SnoozedNotificationItem

object DumpsysNotificationParser {

    fun parseActive(
        dump: String,
        selfPackageName: String,
        emptyTitleFallback: String = "",
        emptyTextFallback: String = ""
    ): List<ActiveNotificationItem> {
        if (dump.isBlank()) return emptyList()
        val result = mutableListOf<ActiveNotificationItem>()
        val records = dump.split("NotificationRecord(")
        for (block in records.drop(1)) {
            val key = Regex("""key=([^\s\)]+)""").find(block)?.groupValues?.getOrNull(1)?.trimEnd(':')
            val pkg = key?.split("|")?.getOrNull(1)
            if (key != null && pkg != null && pkg != selfPackageName) {
                val flagsLine = Regex("""flags=([^\n]+)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
                val hexVal = Regex("""0x([0-9a-fA-F]+)""").find(flagsLine)?.groupValues?.getOrNull(1)?.toIntOrNull(16) ?: 0
                var flags = hexVal
                if (flagsLine.contains("NO_CLEAR")) flags = flags or Notification.FLAG_NO_CLEAR
                if (flagsLine.contains("FOREGROUND_SERVICE")) flags = flags or Notification.FLAG_FOREGROUND_SERVICE
                if (flagsLine.contains("ONGOING_EVENT")) flags = flags or Notification.FLAG_ONGOING_EVENT
                val rawCat = Regex("""category=([^\s]+)""").find(block)?.groupValues?.getOrNull(1)
                val category = if (rawCat == "null") null else rawCat
                fun getExtra(name: String): String {
                    val m = Regex("""$name=(?:Spannable)?String\s*\((.*?)\)""").find(block) ?: Regex("""$name=([^\n]+)""").find(block)
                    val value = m?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    return if (value.equals("null", ignoreCase = true) || value.isEmpty() || value.startsWith("Parcelable")) "" else value
                }
                val title = getExtra("android.title").ifEmpty { getExtra("android.conversationTitle") }
                val text = getExtra("android.text").ifEmpty { getExtra("android.bigText") }.ifEmpty { getExtra("android.subText") }
                val rawChannel = Regex("""(?:mId|id)=([^\s,\}]+)""").find(block)?.groupValues?.getOrNull(1)?.trim('\'').orEmpty()
                    .ifEmpty { Regex("""(?:mChannelId|channelId)=([^\s,\}]+)""").find(block)?.groupValues?.getOrNull(1).orEmpty() }
                if (category != Notification.CATEGORY_TRANSPORT && !block.contains("android.mediaSession")) {
                    result.add(
                        NotificationClassifier.classifyFromRaw(
                            key = key,
                            packageName = pkg,
                            title = title,
                            text = text,
                            flags = flags,
                            category = category,
                            channelId = rawChannel,
                            emptyTitleFallback = emptyTitleFallback,
                            emptyTextFallback = emptyTextFallback
                        )
                    )
                }
            }
        }
        return result.distinctBy { it.key }
    }

    fun parseSnoozed(dump: String): List<SnoozedNotificationItem> {
        if (dump.isBlank()) return emptyList()
        val pendingSection = dump.substringAfter("Pending snoozed", "")
        val untilMap = mutableMapOf<String, Long>()
        for (rawLine in pendingSection.lines().take(50)) {
            val parts = rawLine.trim().split(Regex("""\s+"""))
            val foundKey = parts.firstOrNull { it.contains("|") }
            if (foundKey != null) {
                val ts = parts.firstNotNullOfOrNull { it.toLongOrNull()?.takeIf { n -> n > 1_000_000_000_000L } } ?: 0L
                untilMap[foundKey] = ts
            }
        }
        val snoozedBlock = dump.substringAfter("Snoozed notifications:", "").substringBefore("Pending snoozed")
        val result = mutableListOf<SnoozedNotificationItem>()
        for (rawLine in snoozedBlock.lines()) {
            val line = rawLine.trim()
            val keyMatch = Regex("""key:\s*([^\s]+)""").find(line) ?: Regex("""-\s+([^\s]+\|[^\s]+)""").find(line)
            val key = keyMatch?.groupValues?.getOrNull(1).orEmpty()
            if (key.isNotEmpty()) {
                val inlineUntil = Regex("""until:\s*(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                val until = inlineUntil ?: untilMap[key] ?: 0L
                result.add(SnoozedNotificationItem(key, key.split("|").getOrElse(1) { "unknown" }, NotificationClassifier.extractShortId(key), until))
            }
        }
        return result.distinctBy { it.key }
    }
}
