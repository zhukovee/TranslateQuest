package com.translatequest.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.core.content.edit

object SettingsManager {
    private var appContext: Context? = null
    
    fun setContext(context: Context) {
        appContext = context.applicationContext
    }
    
    private val _logsEnabled = MutableStateFlow(true)
    val logsEnabled: StateFlow<Boolean> = _logsEnabled.asStateFlow()
    
    private val _serverIndex = MutableStateFlow(0)
    val serverIndex: StateFlow<Int> = _serverIndex.asStateFlow()
    
    private val _internalVolume = MutableStateFlow(0.7f)
    val internalVolume: StateFlow<Float> = _internalVolume.asStateFlow()
    
    private val _playbackSpeed = MutableStateFlow(1.5f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()
    
    private val _audioChannel = MutableStateFlow(3)
    val audioChannel: StateFlow<Int> = _audioChannel.asStateFlow()
    
    private val _ttsText = ""
    val ttsText: String get() = _ttsText

    private const val PREFS_NAME = "AudioMirrorSettings"
    private const val KEY_SERVER_INDEX = "server_index"
    private const val KEY_INTERNAL_VOLUME = "internal_volume"
    private const val KEY_PLAYBACK_SPEED = "playback_speed"
    private const val KEY_AUDIO_CHANNEL = "audio_channel"
    private const val KEY_LOGS_ENABLED = "logs_enabled"
    
    fun setServerIndex(index: Int) {
        _serverIndex.value = index
        LogManager.addLog("🌐 Сервер: ${if (index == 0) "основной" else "альтернативный"}")
    }
    
    fun setInternalVolume(volume: Float) {
        val newVolume = volume.coerceIn(0f, 1f)
        if (newVolume == _internalVolume.value) return
        _internalVolume.value = newVolume
        SoundTestPlayer.setVolume(newVolume)
        appContext?.let { saveAllSettings(it) }
        LogManager.addLog("🔊 Громкость: ${(newVolume*100).toInt()}%")
    }
    
    fun setPlaybackSpeed(speed: Float) {
        val newSpeed = speed.coerceIn(0.5f, 2.0f)
        if (newSpeed == _playbackSpeed.value) return
        _playbackSpeed.value = newSpeed
        SoundTestPlayer.setPlaybackSpeed(newSpeed)
        appContext?.let { saveAllSettings(it) }
        LogManager.addLog("⚡ Скорость: ${newSpeed}x")
    }
    
    fun setAudioChannel(channel: Int) {
        val validChannel = when (channel) {
            0 -> 0
            3 -> 3
            else -> 3
        }
        _audioChannel.value = validChannel
        SoundTestPlayer.setAudioChannel(validChannel)
        appContext?.let { saveAllSettings(it) }
        LogManager.addLog("🎧 Канал: ${if (validChannel == 0) "ALARM" else "COMMUNICATION"}")
    }
    
    fun setLogsEnabled(enabled: Boolean) {
        _logsEnabled.value = enabled
        appContext?.let { saveAllSettings(it) }
        LogManager.addLogForced("📝 Логи: ${if (enabled) "ВКЛ" else "ВЫКЛ"}")
    }
    
    fun saveAllSettings(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putInt(KEY_SERVER_INDEX, _serverIndex.value)
            putFloat(KEY_INTERNAL_VOLUME, _internalVolume.value)
            putFloat(KEY_PLAYBACK_SPEED, _playbackSpeed.value)
            putInt(KEY_AUDIO_CHANNEL, _audioChannel.value)
            putBoolean(KEY_LOGS_ENABLED, _logsEnabled.value)
        }
    }
    
    fun loadSettings(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _serverIndex.value = prefs.getInt(KEY_SERVER_INDEX, 0)
        _internalVolume.value = prefs.getFloat(KEY_INTERNAL_VOLUME, 0.7f)
        _playbackSpeed.value = prefs.getFloat(KEY_PLAYBACK_SPEED, 1.5f)
        _audioChannel.value = prefs.getInt(KEY_AUDIO_CHANNEL, 3)
        _logsEnabled.value = prefs.getBoolean(KEY_LOGS_ENABLED, true)
        
        SoundTestPlayer.setVolume(_internalVolume.value)
        SoundTestPlayer.setPlaybackSpeed(_playbackSpeed.value)
        SoundTestPlayer.setAudioChannel(_audioChannel.value)
    }
}