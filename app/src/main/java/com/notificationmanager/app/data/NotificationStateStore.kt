package com.notificationmanager.app.data

import com.notificationmanager.app.engine.NotificationEngine
import com.notificationmanager.app.engine.NotificationListenerEntry
import com.notificationmanager.app.model.ActiveNotificationItem
import com.notificationmanager.app.model.EngineStatus
import com.notificationmanager.app.model.SnoozedNotificationItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class NotificationStateStore(
    private val engine: NotificationEngine,
    private val repository: AppRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private var scheduledJob: Job? = null

    private val _engineStatusFlow = MutableStateFlow(engine.getEngineStatus())
    val engineStatusFlow: StateFlow<EngineStatus> = _engineStatusFlow.asStateFlow()

    private val _activeNotificationsFlow = MutableStateFlow<List<ActiveNotificationItem>>(emptyList())
    val activeNotificationsFlow: StateFlow<List<ActiveNotificationItem>> = _activeNotificationsFlow.asStateFlow()

    private val _snoozedNotificationsFlow = MutableStateFlow<List<SnoozedNotificationItem>>(emptyList())
    val snoozedNotificationsFlow: StateFlow<List<SnoozedNotificationItem>> = _snoozedNotificationsFlow.asStateFlow()

    private val _listenersFlow = MutableStateFlow<List<NotificationListenerEntry>>(emptyList())
    val listenersFlow: StateFlow<List<NotificationListenerEntry>> = _listenersFlow.asStateFlow()

    private val _isRefreshingFlow = MutableStateFlow(false)
    val isRefreshingFlow: StateFlow<Boolean> = _isRefreshingFlow.asStateFlow()

    init {
        scope.launch {
            refreshNow(showIndicator = true)
            merge(
                repository.auditLogsFlow.drop(1),
                repository.historyFlow.drop(1),
                repository.rulesFlow.drop(1),
                engine.permissionVersion.drop(1)
            ).collect {
                scheduleRefresh(delayMs = 300L)
            }
        }
    }

    fun scheduleRefresh(delayMs: Long = 200L) {
        scheduledJob?.cancel()
        scheduledJob = scope.launch {
            delay(delayMs)
            refreshNow(showIndicator = false)
        }
    }

    suspend fun refreshNow(showIndicator: Boolean = true) {
        refreshMutex.withLock {
            if (showIndicator) _isRefreshingFlow.value = true
            try {
                _engineStatusFlow.value = engine.getEngineStatus()
                _activeNotificationsFlow.value = engine.getActiveNotifications()
                _snoozedNotificationsFlow.value = engine.getSnoozedNotifications()
                _listenersFlow.value = engine.getAllNotificationListeners()
            } finally {
                if (showIndicator) _isRefreshingFlow.value = false
            }
        }
    }
}
