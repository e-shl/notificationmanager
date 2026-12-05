package com.notificationmanager.app.data

import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.SnoozedBackupEntry
import com.notificationmanager.app.model.SnoozedNotificationItem
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class UnifiedImportResult(
    val rulesImported: Int,
    val rulesSkippedDuplicates: Int,
    val snoozedEntries: List<SnoozedBackupEntry>
)

class BackupManager(private val repository: AppRepository) {

    fun exportUnifiedJson(
        snoozedList: List<SnoozedNotificationItem>,
        activeList: List<ActiveNotificationItem>
    ): String {
        val rules = repository.getRules()
        val rulesArray = JSONArray()
        rules.forEach { rule -> rulesArray.put(ruleToJson(rule)) }

        val snoozeRules = rules.filter { it.action == RuleAction.SNOOZE_100Y }
        val activeByKey = activeList.associateBy { it.key }
        val historyByKey = repository.getHistory().associateBy { it.key }
        val snoozedArray = JSONArray()

        snoozedList.forEach { item ->
            val snap = activeByKey[item.key]
            val hist = historyByKey[item.key]
            val title = snap?.title?.takeIf { !it.startsWith("(") }
                ?: item.title.ifBlank { hist?.title.orEmpty() }
            val text = snap?.text?.takeIf { !it.startsWith("(") }
                ?: item.text.ifBlank { hist?.text.orEmpty() }
            val channelId = snap?.channelId?.ifBlank { null }
                ?: item.channelId.ifBlank { hist?.channelId.orEmpty() }
            val matchedRule = snoozeRules.firstOrNull { rule ->
                (rule.packageName == "*" || rule.packageName == item.packageName) &&
                    rule.findBlockedMatch(title, text, channelId) != null
            } ?: snoozeRules.firstOrNull { it.packageName == item.packageName }

            snoozedArray.put(
                JSONObject().apply {
                    put("key", item.key)
                    put("packageName", item.packageName)
                    put("title", title)
                    put("text", text)
                    put("channelId", channelId)
                    put("linkedRuleId", matchedRule?.id ?: "")
                }
            )
        }

        return JSONObject().apply {
            put("app", "NotificationManager")
            put("type", "full_backup")
            put("schemaVersion", 2)
            put("exportedAt", System.currentTimeMillis())
            put("rules", rulesArray)
            put("snoozed", snoozedArray)
        }.toString(2)
    }

    fun importUnifiedJson(rawJson: String): UnifiedImportResult {
        val trimmed = rawJson.trim()
        val rulesArray: JSONArray?
        val snoozedArray: JSONArray?

        if (trimmed.startsWith("[")) {
            rulesArray = JSONArray(trimmed)
            snoozedArray = null
        } else {
            val root = JSONObject(trimmed)
            rulesArray = root.optJSONArray("rules")
            snoozedArray = root.optJSONArray("snoozed")
        }

        var imported = 0
        var skipped = 0
        if (rulesArray != null) {
            val current = repository.getRules().toMutableList()
            for (i in 0 until rulesArray.length()) {
                val obj = rulesArray.getJSONObject(i)
                val parsed = jsonToRule(obj)
                val isDuplicate = current.any { existing -> isSameRuleSignature(existing, parsed) }
                if (isDuplicate) {
                    skipped++
                } else {
                    current.add(parsed.copy(id = UUID.randomUUID().toString()))
                    imported++
                }
            }
            if (imported > 0) {
                repository.saveRules(current)
            }
        }

        val snoozedResult = mutableListOf<SnoozedBackupEntry>()
        if (snoozedArray != null) {
            for (i in 0 until snoozedArray.length()) {
                val obj = snoozedArray.getJSONObject(i)
                snoozedResult.add(
                    SnoozedBackupEntry(
                        key = obj.optString("key", ""),
                        packageName = obj.getString("packageName"),
                        title = obj.optString("title", ""),
                        text = obj.optString("text", ""),
                        channelId = obj.optString("channelId", ""),
                        linkedRuleId = obj.optString("linkedRuleId", "").ifBlank { null }
                    )
                )
            }
        }

        return UnifiedImportResult(
            rulesImported = imported,
            rulesSkippedDuplicates = skipped,
            snoozedEntries = snoozedResult
        )
    }

    fun findMatchingSnoozeRule(entry: SnoozedBackupEntry): RegexRule? {
        val snoozeRules = repository.getRules().filter { it.action == RuleAction.SNOOZE_100Y }
        if (!entry.linkedRuleId.isNullOrBlank()) {
            snoozeRules.firstOrNull { it.id == entry.linkedRuleId }?.let { return it }
        }
        return snoozeRules.firstOrNull { rule ->
            (rule.packageName == "*" || rule.packageName == entry.packageName) &&
                rule.findBlockedMatch(entry.title, entry.text) != null
        } ?: snoozeRules.firstOrNull { it.packageName == entry.packageName && ruleHasEmptyPatterns(it) }
    }

    fun createRuleFromSnoozedEntry(entry: SnoozedBackupEntry): RegexRule {
        val escTitle = escapeRegex(entry.title.take(80))
        val escText = escapeRegex(entry.text.take(80))
        val escChannel = escapeRegex(entry.channelId.take(80))
        val useSingle = escTitle.isBlank() && escText.isBlank()
        val rule = RegexRule(
            id = UUID.randomUUID().toString(),
            packageName = entry.packageName.ifBlank { "*" },
            whiteListRegex = "",
            blackListRegex = if (useSingle && escChannel.isBlank()) ".*" else "",
            enabled = true,
            action = RuleAction.SNOOZE_100Y,
            useSingleField = useSingle,
            titleRegex = escTitle,
            textRegex = escText,
            combineMode = CombineMode.AND,
            channelIdRegex = escChannel
        )
        repository.addOrUpdateRule(rule)
        return rule
    }

    private fun ruleHasEmptyPatterns(rule: RegexRule): Boolean =
        rule.blackListRegex.isBlank() && rule.titleRegex.isBlank() && rule.textRegex.isBlank()

    private fun escapeRegex(raw: String): String =
        raw.trim().replace(Regex("""([\\.*+?^$()|\[\]{}])""")) { """\${it.value}""" }

    private fun isSameRuleSignature(a: RegexRule, b: RegexRule): Boolean =
        a.packageName == b.packageName &&
            a.action == b.action &&
            a.useSingleField == b.useSingleField &&
            a.whiteListRegex == b.whiteListRegex &&
            a.blackListRegex == b.blackListRegex &&
            a.titleRegex == b.titleRegex &&
            a.textRegex == b.textRegex &&
            a.combineMode == b.combineMode &&
            a.channelIdRegex == b.channelIdRegex &&
            a.keyRegex == b.keyRegex &&
            a.categoryRegex == b.categoryRegex

    private fun ruleToJson(rule: RegexRule): JSONObject = JSONObject().apply {
        put("id", rule.id)
        put("packageName", rule.packageName)
        put("whiteListRegex", rule.whiteListRegex)
        put("blackListRegex", rule.blackListRegex)
        put("enabled", rule.enabled)
        put("action", rule.action.name)
        put("useSingleField", rule.useSingleField)
        put("titleRegex", rule.titleRegex)
        put("textRegex", rule.textRegex)
        put("combineMode", rule.combineMode.name)
        put("channelIdRegex", rule.channelIdRegex)
        put("keyRegex", rule.keyRegex)
        put("categoryRegex", rule.categoryRegex)
    }

    private fun jsonToRule(obj: JSONObject): RegexRule {
        val action = runCatching {
            RuleAction.valueOf(obj.optString("action", RuleAction.DISMISS.name))
        }.getOrDefault(RuleAction.DISMISS)
        val combineMode = runCatching {
            CombineMode.valueOf(obj.optString("combineMode", CombineMode.AND.name))
        }.getOrDefault(CombineMode.AND)
        return RegexRule(
            id = obj.optString("id", UUID.randomUUID().toString()),
            packageName = obj.optString("packageName", "*"),
            whiteListRegex = obj.optString("whiteListRegex", ""),
            blackListRegex = obj.optString("blackListRegex", ""),
            enabled = obj.optBoolean("enabled", true),
            action = action,
            useSingleField = obj.optBoolean("useSingleField", true),
            titleRegex = obj.optString("titleRegex", ""),
            textRegex = obj.optString("textRegex", ""),
            combineMode = combineMode,
            channelIdRegex = obj.optString("channelIdRegex", ""),
            keyRegex = obj.optString("keyRegex", ""),
            categoryRegex = obj.optString("categoryRegex", "")
        )
    }
}