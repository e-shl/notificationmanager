package com.notificationmanager.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.notificationmanager.app.model.AuditLogEntry
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class PrefsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("notification_manager_prefs", Context.MODE_PRIVATE)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val _rulesFlow = MutableStateFlow(getRules())
    val rulesFlow: StateFlow<List<RegexRule>> = _rulesFlow.asStateFlow()

    private val _auditLogsFlow = MutableStateFlow(getAuditLogs())
    val auditLogsFlow: StateFlow<List<AuditLogEntry>> = _auditLogsFlow.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "regex_rules" -> _rulesFlow.value = getRules()
            "audit_logs" -> _auditLogsFlow.value = getAuditLogs()
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }
    fun getRules(): List<RegexRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return getDefaultRules()
        val array = JSONArray(raw)
        val result = mutableListOf<RegexRule>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val action = runCatching {
                RuleAction.valueOf(obj.optString("action", RuleAction.DISMISS.name))
            }.getOrDefault(RuleAction.DISMISS)
            val combineMode = runCatching {
                CombineMode.valueOf(obj.optString("combineMode", CombineMode.AND.name))
            }.getOrDefault(CombineMode.AND)
            result.add(
                RegexRule(
                    id = obj.getString("id"),
                    packageName = obj.getString("packageName"),
                    whiteListRegex = obj.optString("whiteListRegex", ""),
                    blackListRegex = obj.optString("blackListRegex", ""),
                    enabled = obj.optBoolean("enabled", true),
                    action = action,
                    useSingleField = obj.optBoolean("useSingleField", true),
                    titleRegex = obj.optString("titleRegex", ""),
                    textRegex = obj.optString("textRegex", ""),
                    combineMode = combineMode
                )
            )
        }
        return result
    }

    fun saveRules(rules: List<RegexRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject().apply {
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
            )
        }
        prefs.edit().putString(KEY_RULES, array.toString()).apply()
    }

    fun addOrUpdateRule(rule: RegexRule) {
        val current = getRules().toMutableList()
        val idx = current.indexOfFirst { it.id == rule.id }
        if (idx >= 0) {
            current[idx] = rule
        } else {
            current.add(rule)
        }
        saveRules(current)
    }

    fun deleteRule(ruleId: String) {
        val updated = getRules().filterNot { it.id == ruleId }
        saveRules(updated)
    }

    fun appendAuditLog(actionText: String) {
        val now = System.currentTimeMillis()
        val formattedTime = timeFormat.format(Date(now))
        val line = "[$formattedTime] $actionText"

        val current = getAuditLogs().toMutableList()
        current.add(0, AuditLogEntry(now, line))
        val trimmed = current.take(200)

        val array = JSONArray()
        trimmed.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("timestamp", entry.timestamp)
                    put("message", entry.message)
                }
            )
        }
        prefs.edit().putString(KEY_AUDIT, array.toString()).apply()
    }

    fun getAuditLogs(): List<AuditLogEntry> {
        val raw = prefs.getString(KEY_AUDIT, null) ?: return emptyList()
        val array = JSONArray(raw)
        val result = mutableListOf<AuditLogEntry>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                AuditLogEntry(
                    timestamp = obj.getLong("timestamp"),
                    message = obj.getString("message")
                )
            )
        }
        return result
    }

    fun clearAuditLogs() {
        prefs.edit().remove(KEY_AUDIT).apply()
    }

    private fun getDefaultRules(): List<RegexRule> {
        val defaultRule = RegexRule(
            id = UUID.randomUUID().toString(),
            packageName = "*",
            whiteListRegex = "код|подтверждения|списание|перевод|покупка|баланс|зачисление",
            blackListRegex = "кэшбэк|акция|спецпредложение|кредит|выиграйте|рассрочка",
            enabled = true
        )
        saveRules(listOf(defaultRule))
        return listOf(defaultRule)
    }

    companion object {
        private const val KEY_RULES = "regex_rules"
        private const val KEY_AUDIT = "audit_logs"
    }

    fun isForceSnoozedKey(key: String): Boolean =
        prefs.getStringSet("forced_snooze_keys", emptySet())?.contains(key) == true

    fun markForceSnoozedKey(key: String, forced: Boolean) {
        val set = prefs.getStringSet("forced_snooze_keys", emptySet()).orEmpty().toMutableSet()
        if (forced) set.add(key) else set.remove(key)
        prefs.edit().putStringSet("forced_snooze_keys", set).apply()
    }
}
