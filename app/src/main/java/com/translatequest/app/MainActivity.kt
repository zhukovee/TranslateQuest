package com.translatequest.app

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var mediaProjectionManager: MediaProjectionManager
    private var captureService: AudioCaptureService? = null
    private var isBound = false
    private lateinit var modelInstaller: ModelInstaller
    private var isServiceReady by mutableStateOf(false)
    private var modelInstalled by mutableStateOf(false)
    
    private var isCapturing by mutableStateOf(false)

    private var internalVolume by mutableStateOf(0.7f)
    private var playbackSpeed by mutableStateOf(1.5f)
    private var serviceStateJob: Job? = null
    private var eventsJob: Job? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as AudioCaptureService.AudioCaptureBinder
            captureService = binder.getService()
            isBound = true
            
            LogManager.addLog("✅ Сервис подключен")
            LogManager.addLog("✅ isBound=$isBound, isServiceReady=$isServiceReady")
            
            // ===== ПОДПИСКА НА FLOW СОСТОЯНИЯ И СОБЫТИЙ СЕРВИСА =====
            // StateFlow отдаёт текущее значение сразу, SharedFlow — события
            captureService?.let { service ->
                serviceStateJob?.cancel()
                serviceStateJob = lifecycleScope.launch {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        launch { service.serviceReadyState.collect { isServiceReady = it } }
                        launch { service.capturingState.collect { isCapturing = it } }
                    }
                }
                // События текста НЕ привязываем к lifecycle:
                // при выключенном экране активность уходит в onStop и repeatOnLifecycle
                // отписывается — события SharedFlow без replay терялись бы навсегда
                eventsJob?.cancel()
                eventsJob = lifecycleScope.launch {
                    launch { service.partialTextEvents.collect { MainViewModel.updatePartialText(it) } }
                    launch { service.translatedPairEvents.collect { (original, translated) -> MainViewModel.addPair(original, translated) } }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            captureService = null
            isBound = false
            isServiceReady = false
            serviceStateJob?.cancel()
            eventsJob?.cancel()
            LogManager.addLog("❌ Сервис отключен")
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            if (data != null) {
                val projection = mediaProjectionManager.getMediaProjection(result.resultCode, data)
                if (projection != null) {
                    captureService?.setMediaProjection(projection)
                    captureService?.startCapture()
                    LogManager.addLog("🎤 Захват запущен")
                    Toast.makeText(this, getString(R.string.capture_started), Toast.LENGTH_SHORT).show()
                    this.isCapturing = true
                } else {
                    LogManager.addLog("❌ Не удалось получить MediaProjection")
                    Toast.makeText(this, getString(R.string.projection_error), Toast.LENGTH_SHORT).show()
                }
            } else {
                LogManager.addLog("❌ result.data = null (Intent null)")
                Toast.makeText(this, getString(R.string.projection_empty), Toast.LENGTH_SHORT).show()
            }
        } else {
            LogManager.addLog("❌ Разрешение не получено (код: ${result.resultCode})")
            Toast.makeText(this, getString(R.string.projection_denied), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        
        modelInstaller = ModelInstaller(this)
        modelInstalled = modelInstaller.isModelInstalled()

        // Запускаем сервис в onCreate() - это критически важно для isServiceReady
        // Для Android 14+ сервис запускается с regular startForeground(),
        // затем после получения MediaProjection переключается на mediaProjection type
        ensureServiceStarted()
        
        // Инициализируем SoundTestPlayer без контекста сервиса
        SoundTestPlayer.init(this)
        
        SettingsManager.setContext(this)
        NetworkUtil.init(this)
        SettingsManager.loadSettings(this)
        
        LogManager.addLog("📱 Приложение запущено")
        LogManager.addLog("✅ SoundTestPlayer инициализирован")
        
        PerformanceMonitor.start(this)
        
        internalVolume = SettingsManager.internalVolume.value
        playbackSpeed = SettingsManager.playbackSpeed.value
        SoundTestPlayer.setPlaybackSpeed(playbackSpeed)
        
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreenWithTabs(
                        onStart = { startAudioCapture() },
                        onStop = { stopAudioCapture() },
                        onTranslate = { text ->
                            captureService?.translateText(text) { translated ->
                                MainViewModel.addPair(text, translated)
                                LogManager.addLog("🔄 Перевод: '$text' → '$translated'")
                                SoundTestPlayer.speak(this, translated)
                            }
                        },
                        onSpeak = { text ->
                            LogManager.addLog("🔊 Ручная озвучка: $text")
                            SoundTestPlayer.speak(this, text)
                        },
                        modelInstaller = modelInstaller,
                        activity = this,
                        isServiceReady = isServiceReady,
                        internalVolume = internalVolume,
                        onInternalVolumeChange = { 
                            val roundedVolume = (Math.round(it * 10)).toDouble() / 10.0
                            internalVolume = roundedVolume.toFloat()
                            SettingsManager.setInternalVolume(roundedVolume.toFloat())
                        },
                        isCapturing = isCapturing,
                        playbackSpeed = playbackSpeed,
                        onPlaybackSpeedChange = { 
                            val roundedSpeed = (Math.round(it * 10)).toDouble() / 10.0
                            playbackSpeed = roundedSpeed.toFloat()
                            SettingsManager.setPlaybackSpeed(roundedSpeed.toFloat())
                        },
                        modelInstalled = modelInstalled,
                        onModelInstalledChange = { installed ->
                            modelInstalled = installed
                            if (installed) {
                                // Перезагружаем модель в сервисе после скачивания/установки
                                captureService?.reloadModel()
                            }
                        }
                    )
                }
            }
        }
    }

    // ===== ЗАПУСК СЕРВИСА С ЗАЩИТОЙ ОТ ФОНОВОГО СТАРТА =====
    // Android 12+ запрещает startService() из фона (BackgroundServiceStartNotAllowedException),
    // если активность создаётся без видимого UI (восстановление процесса, запуск из недавних).
    // Здесь — try/catch чтобы не уронить активность, повторная попытка в onStart (UI уже виден)
    private fun ensureServiceStarted() {
        val serviceIntent = Intent(this, AudioCaptureService::class.java)
        try {
            startService(serviceIntent)
        } catch (e: Exception) {
            LogManager.addLog("⚠️ startService из фона запрещён: ${e.message}")
        }
        try {
            bindService(serviceIntent, serviceConnection, BIND_AUTO_CREATE)
        } catch (e: Exception) {
            LogManager.addLog("⚠️ bindService: ${e.message}")
        }
    }

    override fun onStart() {
        super.onStart()
        // Повторная попытка: в onStart активность видима, фоновый запрет не действует
        if (!isBound) {
            LogManager.addLog("🔄 Повторный запуск сервиса (onStart)")
            ensureServiceStarted()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        
        if (requestCode == ModelInstaller.REQUEST_CODE_SELECT_ZIP && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                LogManager.addLog("📦 Выбран ZIP для Vosk: $uri")
                Toast.makeText(this, getString(R.string.model_installing), Toast.LENGTH_SHORT).show()
                
                modelInstaller.installFromZip(uri) { success, message ->
                    runOnUiThread {
                        if (success) {
                            Toast.makeText(this, getString(R.string.model_installed), Toast.LENGTH_LONG).show()
                            LogManager.addLog("✅ Модель Vosk установлена из ZIP")
                            modelInstalled = true
                            
                            // Перезагружаем модель в сервисе
                            captureService?.reloadModel()
                        } else {
                            Toast.makeText(this, getString(R.string.error_message, message), Toast.LENGTH_LONG).show()
                            LogManager.addLog("❌ Ошибка установки Vosk: $message")
                        }
                    }
                }
            }
        }
    }

    private fun startAudioCapture() {
        // Если сервис не подключен, сначала подключаемся
        if (!isBound || captureService == null) {
            LogManager.addLog("⏳ Сервис не подключен, запуск сервиса...")
            Toast.makeText(this, getString(R.string.service_starting), Toast.LENGTH_SHORT).show()
            
            // Запускаем сервис
            val serviceIntent = Intent(this, AudioCaptureService::class.java)
            startService(serviceIntent)
            bindService(serviceIntent, serviceConnection, BIND_AUTO_CREATE)
            
            // Показываем сообщение о ожидании подключения
            Toast.makeText(this, getString(R.string.service_connecting), Toast.LENGTH_SHORT).show()
            return
        }

        if (!isServiceReady) {
            LogManager.addLog("⏳ Сервисы инициализируются, подождите...")
            Toast.makeText(this, getString(R.string.waiting_init), Toast.LENGTH_SHORT).show()
            return
        }

        if (captureService?.isCapturing() == true) {
            LogManager.addLog("⚠️ Уже работает")
            Toast.makeText(this, getString(R.string.already_running), Toast.LENGTH_SHORT).show()
            return
        }

        // Для Android 14+ сначала переводим сервис в foreground с mediaProjection типом
        captureService?.prepareForMediaProjection()
        
        LogManager.addLog("📡 Запрос разрешения на запись экрана")
        Toast.makeText(this, getString(R.string.requesting_permission), Toast.LENGTH_SHORT).show()
        val intent = mediaProjectionManager.createScreenCaptureIntent()
        mediaProjectionLauncher.launch(intent)
    }

    private fun stopAudioCapture() {
        captureService?.stopCapture()
        LogManager.addLog("⏹ Захват остановлен")
        Toast.makeText(this, getString(R.string.capture_stopped), Toast.LENGTH_SHORT).show()
        this.isCapturing = false
    }

    override fun onDestroy() {
        super.onDestroy()
        
        // Поворот экрана / смена конфигурации — сервис и данные не трогаем
        if (isChangingConfigurations) {
            LogManager.addLog("🔄 Реконфигурация (поворот), сервис продолжает работу")
            if (isBound) {
                unbindService(serviceConnection)
                isBound = false
            }
            serviceStateJob?.cancel()
            eventsJob?.cancel()
            return
        }
        
        LogManager.addLog("📱 Закрытие приложения, остановка сервиса...")
        
        SoundTestPlayer.stop()
        SettingsManager.saveAllSettings(this)
        
        stopAudioCapture()
        captureService?.clearAll()
        MainViewModel.clearHistory()
        LogManager.clear()
        
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
            LogManager.addLog("✅ Сервис отвязан")
        }
        
        serviceStateJob?.cancel()
        eventsJob?.cancel()
        
        val serviceIntent = Intent(this, AudioCaptureService::class.java)
        stopService(serviceIntent)
        LogManager.addLog("✅ Сервис остановлен")
        
        LogManager.addLog("📱 Приложение полностью закрыто")
    }
}
