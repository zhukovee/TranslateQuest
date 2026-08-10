package com.translatequest.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object LogManager {
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()
    
    private val scope = CoroutineScope(Dispatchers.Main)
    
    private val pendingLogs = mutableListOf<String>()
    private var scheduled = false
    
    private val maxLogs = 100
    
    fun addLog(message: String) {
        if (!SettingsManager.logsEnabled.value) return
        addLogForced(message)
    }
    
    fun addLogForced(message: String) {
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date())
        val logEntry = "[$timestamp] $message"
        
        synchronized(pendingLogs) {
            pendingLogs.add(logEntry)
            if (!scheduled) {
                scheduled = true
                scope.launch {
                    delay(1000L)
                    flushToUi()
                }
            }
        }
        
        android.util.Log.d("AppLog", logEntry)
    }
    
    private fun flushToUi() {
        val newEntries: List<String>
        synchronized(pendingLogs) {
            scheduled = false
            if (pendingLogs.isEmpty()) return
            newEntries = pendingLogs.toList()
            pendingLogs.clear()
        }
        
        val current = _logs.value
        val updated = if (current.size + newEntries.size > maxLogs) {
            val overflow = current.size + newEntries.size - maxLogs
            current.drop(overflow) + newEntries
        } else {
            current + newEntries
        }
        _logs.value = updated
    }
    
    fun clear() {
        synchronized(pendingLogs) {
            pendingLogs.clear()
            scheduled = false
        }
        _logs.value = emptyList()
    }
}