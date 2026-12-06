package com.notificationmanager.app.data

import android.content.Context
import android.content.SharedPreferences
import com.notificationmanager.app.model.AuditLogEntry
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.NotificationHistoryEntry
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction
import com.notificationmanager.app.model.RuleDraftSeed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AppRepository(context: Context) {

    private val prefs = context.getSharedPreferences("notification_manager_prefs", Context.MODE_PRIVATE)
    private val lock = Any()

    private val _rulesFlow = MutableStateFlow(getRules())
    val rulesFlow: StateFlow<List<RegexRule>> = _rulesFlow.asStateFlow()

    private val _auditLogsFlow = MutableStateFlow(getAuditLogs())
    val auditLogsFlow: StateFlow<List<AuditLogEntry>> = _auditLogsFlow.asStateFlow()

    private val _historyFlow = MutableStateFlow(getHistory())
    val historyFlow: StateFlow<List<NotificationHistoryEntry>> = _historyFlow.asStateFlow()

    private val _trustedListenersFlow = MutableStateFlow(getTrustedListeners())
    val trustedListenersFlow: StateFlow<Set<String>> = _trustedListenersFlow.asStateFlow()

    private val _permissionsSpoilerExpandedFlow = MutableStateFlow(isPermissionsSpoilerExpanded())
    val permissionsSpoilerExpandedFlow: StateFlow<Boolean> = _permissionsSpoilerExpandedFlow.asStateFlow()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            KEY_RULES -> _rulesFlow.value = getRules()
            KEY_AUDIT -> _auditLogsFlow.value = getAuditLogs()
            KEY_HISTORY -> _historyFlow.value = getHistory()
            KEY_TRUSTED_LISTENERS -> _trustedListenersFlow.value = getTrustedListeners()
            KEY_PERM_SPOILER -> _permissionsSpoilerExpandedFlow.value = isPermissionsSpoilerExpanded()
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun getRules(): List<RegexRule> = synchronized(lock) {
        val raw = prefs.getString(KEY_RULES, null) ?: return getDefaultRules()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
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
                    combineMode = combineMode,
                    channelIdRegex = obj.optString("channelIdRegex", ""),
                    keyRegex = obj.optString("keyRegex", ""),
                    categoryRegex = obj.optString("categoryRegex", "")
                )
            )
        }
        return result
    }

    fun saveRules(rules: List<RegexRule>) = synchronized(lock) {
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
                    put("channelIdRegex", rule.channelIdRegex)
                    put("keyRegex", rule.keyRegex)
                    put("categoryRegex", rule.categoryRegex)
                }
            )
        }
        prefs.edit().putString(KEY_RULES, array.toString()).commit()
        _rulesFlow.value = rules
    }

    fun addOrUpdateRule(rule: RegexRule) = synchronized(lock) {
        val current = getRules().toMutableList()
        val idx = current.indexOfFirst { it.id == rule.id }
        if (idx >= 0) {
            current[idx] = rule
        } else {
            current.add(rule)
        }
        saveRules(current)
    }

    fun deleteRule(ruleId: String) = synchronized(lock) {
        val updated = getRules().filterNot { it.id == ruleId }
        saveRules(updated)
    }

    fun appendAuditLog(actionText: String, type: String = "", ruleId: String? = null, seed: RuleDraftSeed? = null) = synchronized(lock) {
        val now = System.currentTimeMillis()
        val formattedTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(now))
        val line = "[$formattedTime] $actionText"

        val current = getAuditLogs().toMutableList()
        current.add(0, AuditLogEntry(now, line, type, ruleId, seed))
        val trimmed = current.take(MAX_AUDIT_ENTRIES)

        val array = JSONArray()
        trimmed.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("timestamp", entry.timestamp)
                    put("message", entry.message)
                    put("type", entry.type)
                    put("ruleId", entry.ruleId ?: "")
                    entry.seed?.let { s ->
                        put("seed", JSONObject().apply {
                            put("packageName", s.packageName)
                            put("title", s.title)
                            put("text", s.text)
                            put("channelId", s.channelId)
                            put("key", s.key)
                            put("category", s.category)
                        })
                    }
                }
            )
        }
        prefs.edit().putString(KEY_AUDIT, array.toString()).apply()
        _auditLogsFlow.value = trimmed
    }

    fun getAuditLogs(): List<AuditLogEntry> = synchronized(lock) {
        val raw = prefs.getString(KEY_AUDIT, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<AuditLogEntry>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val parsedSeed = obj.optJSONObject("seed")?.let { s ->
                RuleDraftSeed(
                    packageName = s.optString("packageName", ""),
                    title = s.optString("title", ""),
                    text = s.optString("text", ""),
                    channelId = s.optString("channelId", ""),
                    key = s.optString("key", ""),
                    category = s.optString("category", "")
                )
            }
            result.add(
                AuditLogEntry(
                    timestamp = obj.getLong("timestamp"),
                    message = obj.getString("message"),
                    type = obj.optString("type", ""),
                    ruleId = obj.optString("ruleId", "").ifBlank { null },
                    seed = parsedSeed
                )
            )
        }
        return result
    }

    fun clearAuditLogs() = synchronized(lock) {
        prefs.edit().remove(KEY_AUDIT).apply()
        _auditLogsFlow.value = emptyList()
    }

    fun recordHistoryEntry(entry: NotificationHistoryEntry) = synchronized(lock) {
        val current = getHistory().toMutableList()
        val existingIdx = current.indexOfFirst { it.key == entry.key }
        if (existingIdx >= 0) {
            val prev = current.removeAt(existingIdx)
            current.add(
                0,
                entry.copy(
                    title = entry.title.ifEmpty { prev.title },
                    text = entry.text.ifEmpty { prev.text },
                    status = entry.status.ifEmpty { prev.status }
                )
            )
        } else {
            current.add(0, entry)
        }
        saveHistoryLocked(current.take(MAX_HISTORY_ENTRIES))
    }

    fun syncActiveBatchToHistory(entries: List<NotificationHistoryEntry>) = synchronized(lock) {
        if (entries.isEmpty()) return@synchronized
        val current = getHistory().toMutableList()
        var changed = false
        for (entry in entries) {
            val existingIdx = current.indexOfFirst { it.key == entry.key }
            if (existingIdx >= 0) {
                val prev = current[existingIdx]
                val updated = prev.copy(
                    title = entry.title.ifEmpty { prev.title },
                    text = entry.text.ifEmpty { prev.text },
                    flags = entry.flags,
                    channelId = entry.channelId.ifEmpty { prev.channelId }
                )
                if (updated != prev) {
                    current[existingIdx] = updated
                    changed = true
                }
            } else {
                current.add(0, entry)
                changed = true
            }
        }
        if (changed) {
            saveHistoryLocked(current.sortedByDescending { it.timestamp }.take(MAX_HISTORY_ENTRIES))
        }
    }

    fun updateHistoryStatus(key: String, status: String) = synchronized(lock) {
        val current = getHistory().toMutableList()
        val idx = current.indexOfFirst { it.key == key }
        if (idx >= 0 && current[idx].status.isEmpty()) {
            current[idx] = current[idx].copy(status = status)
            saveHistoryLocked(current)
        }
    }

    fun removeHistoryEntry(key: String) = synchronized(lock) {
        val updated = getHistory().filterNot { it.key == key }
        saveHistoryLocked(updated)
    }

    fun clearHistory() = synchronized(lock) {
        prefs.edit().remove(KEY_HISTORY).apply()
        _historyFlow.value = emptyList()
    }

    fun clearTestHistory(selfPackageName: String): Int = synchronized(lock) {
        val current = getHistory()
        val filtered = current.filterNot { it.key.contains("|$selfPackageName|") }
        val removedCount = current.size - filtered.size
        if (removedCount > 0) {
            saveHistoryLocked(filtered)
        }
        return removedCount
    }

    fun getHistory(): List<NotificationHistoryEntry> = synchronized(lock) {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<NotificationHistoryEntry>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                NotificationHistoryEntry(
                    key = obj.getString("key"),
                    packageName = obj.getString("packageName"),
                    shortId = obj.optString("shortId", ""),
                    title = obj.optString("title", ""),
                    text = obj.optString("text", ""),
                    flags = obj.optInt("flags", 0),
                    category = obj.optString("category", "none"),
                    channelId = obj.optString("channelId", ""),
                    timestamp = obj.optLong("timestamp", 0L),
                    status = obj.optString("status", "")
                )
            )
        }
        return result
    }

    private fun saveHistoryLocked(list: List<NotificationHistoryEntry>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("key", item.key)
                    put("packageName", item.packageName)
                    put("shortId", item.shortId)
                    put("title", item.title)
                    put("text", item.text)
                    put("flags", item.flags)
                    put("category", item.category)
                    put("channelId", item.channelId)
                    put("timestamp", item.timestamp)
                    put("status", item.status)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
        _historyFlow.value = list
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

    fun isForceSnoozedKey(key: String): Boolean = synchronized(lock) {
        prefs.getStringSet(KEY_FORCED_SNOOZE, emptySet())?.contains(key) == true
    }

    fun markForceSnoozedKey(key: String, forced: Boolean) = synchronized(lock) {
        val set = prefs.getStringSet(KEY_FORCED_SNOOZE, emptySet()).orEmpty().toMutableSet()
        if (forced) set.add(key) else set.remove(key)
        prefs.edit().putStringSet(KEY_FORCED_SNOOZE, set).apply()
    }

    fun isDaemonUserEnabled(): Boolean = prefs.getBoolean(KEY_DAEMON_ENABLED, false)

    fun setDaemonUserEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DAEMON_ENABLED, enabled).apply()
    }

    fun getTrustedListeners(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY_TRUSTED_LISTENERS, emptySet()).orEmpty().toSet()
    }

    fun setListenerTrusted(packageName: String, trusted: Boolean) = synchronized(lock) {
        val updated = getTrustedListeners().toMutableSet()
        if (trusted) updated.add(packageName) else updated.remove(packageName)
        prefs.edit().putStringSet(KEY_TRUSTED_LISTENERS, updated).apply()
        _trustedListenersFlow.value = updated
    }

    fun isPermissionsSpoilerExpanded(): Boolean = prefs.getBoolean(KEY_PERM_SPOILER, true)

    fun setPermissionsSpoilerExpanded(expanded: Boolean) {
        prefs.edit().putBoolean(KEY_PERM_SPOILER, expanded).apply()
        _permissionsSpoilerExpandedFlow.value = expanded
    }

    companion object {
        @Volatile
        private var instance: AppRepository? = null

        fun getInstance(context: Context): AppRepository =
            instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }

        private const val KEY_RULES = "regex_rules"
        private const val KEY_AUDIT = "audit_logs"
        private const val KEY_HISTORY = "notification_history"
        private const val KEY_FORCED_SNOOZE = "forced_snooze_keys"
        private const val KEY_DAEMON_ENABLED = "daemon_user_enabled"
        private const val KEY_TRUSTED_LISTENERS = "trusted_listeners"
        private const val KEY_PERM_SPOILER = "permissions_spoiler_expanded"
        private const val MAX_AUDIT_ENTRIES = 200
        private const val MAX_HISTORY_ENTRIES = 300
    }
}
