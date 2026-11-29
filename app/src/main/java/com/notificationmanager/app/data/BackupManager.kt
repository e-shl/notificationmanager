package com.notificationmanager.app.data

import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.RuleImportResult
import com.notificationmanager.app.model.SnoozedBackupEntry
import com.notificationmanager.app.model.SnoozedNotificationItem
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class BackupManager(private val repository: PrefsRepository) {

    fun exportRulesJson(): String {
        val rules = repository.getRules()
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(ruleToJson(rule))
        }
        return JSONObject().apply {
            put("app", "NotificationManager")
            put("type", "rules_backup")
            put("schemaVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("rules", array)
        }.toString(2)
    }

    fun importRulesJson(rawJson: String): RuleImportResult {
        val trimmed = rawJson.trim()
        val rulesArray = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val root = JSONObject(trimmed)
            root.getJSONArray("rules")
        }

        val current = repository.getRules().toMutableList()
        var imported = 0
        var skipped = 0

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
        return RuleImportResult(imported = imported, skippedDuplicates = skipped)
    }

    fun exportSnoozedJson(
        snoozedList: List<SnoozedNotificationItem>,
        activeList: List<ActiveNotificationItem>
    ): String {
        val snoozeRules = repository.getRules().filter { it.action == RuleAction.SNOOZE_100Y }
        val activeByKey = activeList.associateBy { it.key }
        val array = JSONArray()

        snoozedList.forEach { item ->
            val snap = activeByKey[item.key]
            val title = snap?.title?.takeIf { !it.startsWith("(") }.orEmpty()
            val text = snap?.text?.takeIf { !it.startsWith("(") }.orEmpty()
            val matchedRule = snoozeRules.firstOrNull { rule ->
                (rule.packageName == "*" || rule.packageName == item.packageName) &&
                    rule.findBlockedMatch(title, text) != null
            } ?: snoozeRules.firstOrNull { it.packageName == item.packageName }

            array.put(
                JSONObject().apply {
                    put("key", item.key)
                    put("packageName", item.packageName)
                    put("title", title)
                    put("text", text)
                    put("linkedRuleId", matchedRule?.id ?: "")
                }
            )
        }

        return JSONObject().apply {
            put("app", "NotificationManager")
            put("type", "snoozed_backup")
            put("schemaVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("snoozed", array)
        }.toString(2)
    }

    fun parseSnoozedBackup(rawJson: String): List<SnoozedBackupEntry> {
        val root = JSONObject(rawJson.trim())
        val array = root.getJSONArray("snoozed")
        val result = mutableListOf<SnoozedBackupEntry>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                SnoozedBackupEntry(
                    key = obj.optString("key", ""),
                    packageName = obj.getString("packageName"),
                    title = obj.optString("title", ""),
                    text = obj.optString("text", ""),
                    linkedRuleId = obj.optString("linkedRuleId", "").ifBlank { null }
                )
            )
        }
        return result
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
        val useSingle = escTitle.isBlank() && escText.isBlank()
        val rule = RegexRule(
            id = UUID.randomUUID().toString(),
            packageName = entry.packageName.ifBlank { "*" },
            whiteListRegex = "",
            blackListRegex = if (useSingle) ".*" else "",
            enabled = true,
            action = RuleAction.SNOOZE_100Y,
            useSingleField = useSingle,
            titleRegex = escTitle,
            textRegex = escText,
            combineMode = CombineMode.AND
        )
        repository.addOrUpdateRule(rule)
        return rule
    }

    private fun ruleHasEmptyPatterns(rule: RegexRule): Boolean =
        rule.blackListRegex.isBlank() && rule.titleRegex.isBlank() && rule.textRegex.isBlank()

    private fun escapeRegex(raw: String): String =
        raw.trim().replace(Regex("""([\\.*+?^$()|\[\]{}])"""), """\$1""")

    private fun isSameRuleSignature(a: RegexRule, b: RegexRule): Boolean =
        a.packageName == b.packageName &&
            a.action == b.action &&
            a.useSingleField == b.useSingleField &&
            a.whiteListRegex == b.whiteListRegex &&
            a.blackListRegex == b.blackListRegex &&
            a.titleRegex == b.titleRegex &&
            a.textRegex == b.textRegex &&
            a.combineMode == b.combineMode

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
            combineMode = combineMode
        )
    }
}