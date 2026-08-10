package com.translatequest.app

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import android.content.pm.PackageManager
import android.app.NotificationManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow


class AudioCaptureService : Service() {
    private val binder = AudioCaptureBinder()
    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var modelDownloader: ModelDownloader? = null
    private var captureThread: Thread? = null
    private var isCapturing = false

    private var isServiceReady = false
    private var modelReady = false
    
    // Таймер беззвучия
    private var silenceStartTime = 0L
    private var lastSilenceLogTime = 0L
    
    // Флаг для проверки обеих условий
    private var isScreenOff = false

    // ===== Flow-состояние и события =====
    private val _capturingState = MutableStateFlow(false)
    val capturingState: StateFlow<Boolean> = _capturingState.asStateFlow()

    private val _serviceReadyState = MutableStateFlow(false)
    val serviceReadyState: StateFlow<Boolean> = _serviceReadyState.asStateFlow()

    private val _partialTextEvents = MutableSharedFlow<String>(extraBufferCapacity = 256)
    val partialTextEvents: SharedFlow<String> = _partialTextEvents.asSharedFlow()

    private val _translatedPairEvents = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    val translatedPairEvents: SharedFlow<Pair<String, String>> = _translatedPairEvents.asSharedFlow()
    
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastPartialText = ""

    // Фильтр коротких слов: короткий финал (< 5 символов) публикуется только
    // если в пределах 2 секунд до/после был другой распознанный финал
    private var pendingFinal: String? = null // отложенный короткий финал
    private var pendingFinalTime = 0L
    private var lastFinalTime = 0L // время последнего опубликованного финала
    
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                isScreenOff = true
                // Тишина отсчитывается с момента выключения экрана
                resetSilenceTimer()
                LogManager.addLog("💤 Экран выключен, таймер тишины сброшен")
            } else if (intent?.action == Intent.ACTION_SCREEN_ON) {
                isScreenOff = false
                LogManager.addLog("☀️ Экран включен")
            }
        }
    }
    
    companion object {
        private const val CHANNEL_ID = "audio_capture_channel"
        private const val NOTIFICATION_ID = 1001

        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val BUFFER_SIZE = 1024
        private const val SILENCE_THRESHOLD_MS = 30000L // 30 секунд
        private const val AMPLITUDE_THRESHOLD = 100 // минимальная амплитуда для определения звука
        private const val SHORT_WORD_CONTEXT_MS = 2000L // 2 секунды контекста для коротких слов
    }

    inner class AudioCaptureBinder : Binder() {
        fun getService(): AudioCaptureService = this@AudioCaptureService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LogManager.addLog("🔄 onStartCommand() вызван, flags=$flags, startId=$startId")
        // START_STICKY — перезапускать сервис после убийства системой
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        LogManager.addLog("🔄 AudioCaptureService.onCreate() вызван!")
        LogManager.addLog("🔄 SDK=${Build.VERSION.SDK_INT}")

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification(getString(R.string.notification_init)))

        speechRecognizer = SpeechRecognizer()
        modelDownloader = ModelDownloader(this)

        setupSpeechListeners()
        loadModelInBackground()

        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        filter.addAction(Intent.ACTION_SCREEN_ON)
        registerReceiver(screenOffReceiver, filter)
        LogManager.addLog("✅ Receiver для экрана зарегистрирован")

        LogManager.addLog("✅ Сервис инициализируется в фоне")
    }

    fun isServiceReady(): Boolean = isServiceReady

    private fun checkServiceReady() {
        val wasReady = isServiceReady
        isServiceReady = modelReady
        _serviceReadyState.value = isServiceReady
        
        LogManager.addLog("🔄 checkServiceReady: modelReady=$modelReady, isServiceReady=$isServiceReady, wasReady=$wasReady")
        
        if (isServiceReady && !wasReady) {
            LogManager.addLog("✅ Все сервисы готовы (Vosk + Google Translate)!")
            updateNotification(getString(R.string.notification_ready))
        } else {
            LogManager.addLog("⏳ Ожидание готовности: Vosk=$modelReady")
        }
    }

    private fun loadModelInBackground() {
        LogManager.addLog("📥 Проверка модели Vosk...")
        Thread {
            try {
                if (modelDownloader?.isModelDownloaded() == true) {
                    LogManager.addLog("✅ Модель Vosk уже скачана")
                    val modelPath = modelDownloader?.getModelPath() ?: ""
                    modelReady = speechRecognizer?.initializeWithPath(modelPath) ?: false
                    if (modelReady) {
                        LogManager.addLog("✅ Модель Vosk загружена")
                    } else {
                        LogManager.addLog("❌ Ошибка загрузки модели Vosk")
                    }
                } else {
                    LogManager.addLog("⚠️ Модель Vosk не найдена. Используйте кнопку 'Установить модель' в интерфейсе.")
                    modelReady = false
                }
                checkServiceReady()
            } catch (e: Exception) {
                LogManager.addLog("❌ Ошибка проверки модели Vosk: ${e.message}")
                modelReady = false
                checkServiceReady()
            }
        }.start()
    }

    fun isModelReady(): Boolean = modelReady
    
    fun reloadModel() {
        modelReady = false
        checkServiceReady()
        loadModelInBackground()
    }

    fun translateText(text: String, callback: (String) -> Unit) {
        Thread {
            try {
                val startTime = System.currentTimeMillis()
                val result = TranslateEngine.translate(text)
                val elapsed = System.currentTimeMillis() - startTime
                LogManager.addLog("⏱ Перевод за ${elapsed}мс: '$text' → '$result'")
                
                mainHandler.post {
                    callback(result)
                }
            } catch (e: Exception) {
                LogManager.addLog("❌ Ошибка перевода: ${e.message}")
                mainHandler.post {
                    callback(text)
                }
            }
        }.start()
    }

    private fun setupSpeechListeners() {
        speechRecognizer?.setListeners(
            onPartial = { text ->
                if (text != lastPartialText) {
                    lastPartialText = text
                    _partialTextEvents.tryEmit(text)
                }
            },
            onFinal = { text ->
                lastPartialText = ""
                handleFinal(text)
            }
        )

        LogManager.addLog("📡 Слушатели распознавания установлены")
    }

    // ===== ОБРАБОТКА ФИНАЛЬНОГО РЕЗУЛЬТАТА С ФИЛЬТРОМ КОРОТКИХ СЛОВ =====
    private fun handleFinal(text: String) {
        val now = System.currentTimeMillis()
        val trimmed = text.trim()
        val isShort = trimmed.length < 5

        // Разрешаем отложенный короткий финал:
        // пришёл любой другой финал в пределах 2с — значит короткий был корректным
        val pending = pendingFinal
        if (pending != null) {
            if (now - pendingFinalTime <= SHORT_WORD_CONTEXT_MS) {
                LogManager.addLog("📝 Короткое слово в контексте речи: '$pending'")
                publishFinal(pending)
            } else {
                LogManager.addLog("🚫 Отброшено (короткое слово без контекста): '$pending'")
            }
            pendingFinal = null
        }

        if (isShort) {
            val hasContextBefore = lastFinalTime != 0L && now - lastFinalTime <= SHORT_WORD_CONTEXT_MS
            if (hasContextBefore) {
                // Есть другой финал в пределах 2с ДО — это речь
                LogManager.addLog("📝 Короткое слово после речи: '$text'")
                publishFinal(text)
            } else {
                // Откладываем: появится ли другой (нормальный) финал в течение 2с
                pendingFinal = text
                pendingFinalTime = now
                LogManager.addLog("⏳ Короткий финал '$text' отложен (проверка контекста)")
            }
        } else {
            publishFinal(text)
        }
    }

    private fun publishFinal(text: String) {
        lastFinalTime = System.currentTimeMillis()

        // ===== ЗАПУСКАЕМ ПЕРЕВОД И ОЗВУЧКУ =====
        Thread {
            try {
                val startTime = System.currentTimeMillis()
                val translatedText = TranslateEngine.translate(text)
                val elapsed = System.currentTimeMillis() - startTime
                LogManager.addLog("⏱ Распознано + перевод за ${elapsed}мс: '$text' → '$translatedText'")

                mainHandler.post {
                    // Отправляем пару в UI
                    _translatedPairEvents.tryEmit(text to translatedText)

                    // ===== АВТООЗВУЧКА =====
                    SoundTestPlayer.speak(this@AudioCaptureService, translatedText)
                }
            } catch (e: Exception) {
                LogManager.addLog("❌ Ошибка перевода: ${e.message}")
            }
        }.start()
    }

    fun prepareForMediaProjection() {
        LogManager.addLog("📡 Подготовка к запросу MediaProjection...")
        updateNotification(getString(R.string.notification_request_permission))
    }
    
    fun setMediaProjection(projection: MediaProjection) {
        this.mediaProjection = projection
        LogManager.addLog("📡 MediaProjection получен")
    }

    fun startCapture() {
        LogManager.addLog("🎤 Запрос на запуск захвата")

        if (isCapturing) {
            LogManager.addLog("⚠️ Захват уже запущен")
            return
        }

        if (!isServiceReady) {
            LogManager.addLog("⏳ Сервисы ещё не готовы, подождите...")
            updateNotification(getString(R.string.notification_init))
            return
        }

        if (mediaProjection == null) {
            LogManager.addLog("❌ Нет MediaProjection (нужно разрешение)")
            updateNotification(getString(R.string.notification_no_projection))
            return
        }

        LogManager.addLog("✅ Все проверки пройдены, запуск захвата...")
        startAudioCapture()
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture() {
        try {
            LogManager.addLog("📡 Настройка AudioPlaybackCaptureConfiguration...")

            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            LogManager.addLog("✅ Конфигурация захвата создана")

            LogManager.addLog("📡 Создание AudioRecord...")
            audioRecord = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AUDIO_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL_CONFIG)
                        .build()
                )
                .setBufferSizeInBytes(BUFFER_SIZE)
                .build()
            LogManager.addLog("✅ AudioRecord создан")

            LogManager.addLog("📡 Создание AudioTrack...")
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AUDIO_FORMAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(BUFFER_SIZE * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            LogManager.addLog("✅ AudioTrack создан")

            audioRecord?.startRecording()
            audioTrack?.play()
            LogManager.addLog("▶️ Запись и воспроизведение запущены")

            isCapturing = true
            _capturingState.value = true
            updateNotification(getString(R.string.notification_capturing))
            LogManager.addLog("🎤 Захват запущен!")

            val audioBuffer = ShortArray(BUFFER_SIZE / 2)
            var frameCount = 0

            captureThread = Thread {
                LogManager.addLog("🔄 Поток захвата запущен")
                while (isCapturing) {
                    try {
                        // Проверяем, что захват еще активен
                        if (!isCapturing) {
                            LogManager.addLog("⏸ Поток захвата остановлен")
                            break
                        }
                        
                        // Проверяем, что audioRecord всё ещё инициализирован
                        val record = audioRecord
                        if (record == null) {
                            LogManager.addLog("⚠️ audioRecord стал null, остановка потока")
                            break
                        }
                        
                        val readSize = record.read(audioBuffer, 0, audioBuffer.size)

                        if (readSize > 0) {
                            val hasSound = hasAudioSignal(audioBuffer, readSize)
                            if (hasSound) {
                                resetSilenceTimer()
                            } else if (isScreenOff) {
                                checkAndStopIfSilent()
                                // Если захват был остановлен, выходим из цикла
                                if (!isCapturing) {
                                    LogManager.addLog("⏸ Поток захвата остановлен автоматически")
                                    break
                                }
                            }
                            
                            frameCount++
                            if (frameCount % 500 == 0) {
                                LogManager.addLog("📥 Захвачено $frameCount фреймов")
                            }

                            speechRecognizer?.processAudio(audioBuffer, readSize)
                        } else {
                            if (isScreenOff) {
                                checkAndStopIfSilent()
                                // Если захват был остановлен, выходим из цикла
                                if (!isCapturing) {
                                    LogManager.addLog("⏸ Поток захвата остановлен автоматически")
                                    break
                                }
                            }
                        }
                    } catch (e: Exception) {
                        val errorMsg = e.message?.let { "❌ Ошибка в потоке: $it" } ?: "⏸ Поток захвата остановлен"
                        LogManager.addLog(errorMsg)
                        e.printStackTrace()
                    }
                }
                LogManager.addLog("🔄 Поток захвата остановлен")
            }
            captureThread?.start()
            
            // Сбрасываем таймер тишины при запуске захвата
            resetSilenceTimer()
            LogManager.addLog("🔄 Таймер тишины инициализирован при запуске")

        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка запуска захвата: ${e.message}")
            e.printStackTrace()
            updateNotification(getString(R.string.notification_error, e.message ?: ""))
            stopCapture()
        }
    }

    fun stopCapture() {
        if (!isCapturing) {
            LogManager.addLog("⚠️ Захват уже остановлен")
            return
        }

        LogManager.addLog("⏹ Остановка захвата...")
        isCapturing = false
        _capturingState.value = false
        
        captureThread?.let { thread ->
            thread.interrupt()
            // НЕ join'им сами себя: при автоостановке stopCapture() вызывается
            // из потока захвата (checkAndStopIfSilent) — join самого себя = вечная блокировка
            if (Thread.currentThread() != thread) {
                thread.join(500)
            }
        }
        captureThread = null
        LogManager.addLog("✅ Поток остановлен")

        audioRecord?.let {
            try {
                it.stop()
                LogManager.addLog("✅ AudioRecord остановлен")
            } catch (_: Exception) {}
            try {
                it.release()
                LogManager.addLog("✅ AudioRecord освобожден")
            } catch (_: Exception) {}
        }

        audioTrack?.let {
            try {
                it.stop()
                LogManager.addLog("✅ AudioTrack остановлен")
            } catch (_: Exception) {}
            try {
                it.release()
                LogManager.addLog("✅ AudioTrack освобожден")
            } catch (_: Exception) {}
        }

        audioRecord = null
        audioTrack = null
        speechRecognizer?.reset()

        // Освобождаем MediaProjection (иначе ресурс системы утекает до перезапуска сервиса)
        mediaProjection?.let {
            try {
                it.stop()
                LogManager.addLog("✅ MediaProjection остановлен")
            } catch (e: Exception) {
                LogManager.addLog("⚠️ Ошибка остановки MediaProjection: ${e.message}")
            }
        }
        mediaProjection = null

        updateNotification(getString(R.string.notification_stopped))
        LogManager.addLog("⏹ Захват полностью остановлен")
    }

    fun isCapturing(): Boolean = isCapturing
    
    fun resetSilenceTimer() {
        silenceStartTime = System.currentTimeMillis()
        lastSilenceLogTime = 0L
    }
    
    // ===== ПРОВЕРКА НАЛИЧИЯ ЗВУКА ПО АМПЛИТУДЕ =====
    private fun hasAudioSignal(buffer: ShortArray, size: Int): Boolean {
        var maxAmplitude = 0
        for (i in 0 until size) {
            val amplitude = Math.abs(buffer[i].toInt())
            if (amplitude > maxAmplitude) {
                maxAmplitude = amplitude
            }
        }
        // Если максимальная амплитуда ниже порога, считаем это тишиной
        return maxAmplitude > AMPLITUDE_THRESHOLD
    }
    
    // ===== ПРОВЕРКА ОБЕИХ УСЛОВИЙ =====
    private fun checkAndStopIfSilent() {
        if (!isScreenOff) return
        val currentTime = System.currentTimeMillis()
        val silenceDuration = currentTime - silenceStartTime
        
        if (silenceDuration >= SILENCE_THRESHOLD_MS) {
            LogManager.addLog("🔇 ОБА УСЛОВИЯ: экран выкл + тишина ${silenceDuration / 1000}с, ОСТАНОВКА!")
            stopCapture()
        } else if (silenceDuration - lastSilenceLogTime >= 10000) {
            lastSilenceLogTime = silenceDuration
            LogManager.addLog("🔇 Тишина ${silenceDuration / 1000}с при выключенном экране (до остановки ${(SILENCE_THRESHOLD_MS - silenceDuration) / 1000}с)")
        }
    }
    
    fun clearAll() {
        MainViewModel.clearHistory()
        LogManager.clear()
        isServiceReady = false
        modelReady = false
        lastPartialText = ""
        SoundTestPlayer.stop() // Останавливаем и очищаем очередь
        LogManager.addLog("🧹 Всё очищено")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Capture Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
            LogManager.addLog("✅ Канал уведомлений создан")
        }
    }

    fun createNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(text: String) {
        val notification = createNotification(text)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        LogManager.addLog("🔄 Сервис уничтожается")
        stopCapture()
        
        // Удаляем receiver
        try {
            unregisterReceiver(screenOffReceiver)
            LogManager.addLog("✅ Receiver для экрана удален")
        } catch (_: Exception) {}
        
        speechRecognizer?.release()
        clearAll()
        speechRecognizer = null
        modelDownloader = null
        audioRecord = null
        audioTrack = null
        captureThread = null
        LogManager.addLog("✅ Сервис полностью уничтожен")
        super.onDestroy()
    }
}