package com.translatequest.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaDataSource
import android.os.Handler
import android.os.Looper
import com.translatequest.app.sonic.Sonic
import com.translatequest.app.LogManager
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ShortBuffer
import java.util.concurrent.Executors

object SoundTestPlayer {
    @Volatile
    private var audioTrack: AudioTrack? = null
    @Volatile
    private var isPlaying = false
    @Volatile
    private var isInitialized = false
    
    private const val DEFAULT_PLAYBACK_SPEED = 1.5f
    private const val DEFAULT_INTERNAL_VOLUME = 0.7f
    private const val MAX_CHUNK_SIZE = 200
    private const val TTS_SAMPLE_RATE = 24000

    @Volatile
    private var audioChannel = 0 // 0=ALARM, 3=COMMUNICATION

    @Volatile
    private var playbackSpeed = DEFAULT_PLAYBACK_SPEED
    @Volatile
    private var internalVolume = DEFAULT_INTERNAL_VOLUME

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private val speechQueue = mutableListOf<String>()
    private var isProcessingQueue = false
    private val queueLock = Any()

    fun init(context: Context) {
        if (isInitialized) return
        isInitialized = true
    }

    fun speak(context: Context, text: String) {
        LogManager.addLog("🔊 SoundTestPlayer.speak вызван: '$text'")
        if (text.isEmpty()) {
            LogManager.addLog("⚠️ Пустой текст для озвучивания")
            return
        }
        if (!isInitialized) {
            init(context.applicationContext)
        }
        synchronized(queueLock) {
            speechQueue.add(text)
            LogManager.addLog("📝 Фраза добавлена в очередь (всего: ${speechQueue.size})")
            if (!isProcessingQueue) {
                isProcessingQueue = true
                processQueue(context)
            }
        }
    }

    private fun processQueue(context: Context) {
        val text: String
        synchronized(queueLock) {
            if (speechQueue.isEmpty()) {
                isProcessingQueue = false
                LogManager.addLog("🔇 Очередь пуста, обработка завершена")
                return
            }
            text = speechQueue.removeAt(0)
            LogManager.addLog("🎵 Обработка фразы из очереди: '$text' (осталось: ${speechQueue.size})")
        }
        // Вне блокировки: долгая операция воспроизведения
        playText(context, text) {
            // По завершении — обрабатываем следующую фразу
            processQueue(context)
        }
    }

    private fun playText(context: Context, text: String, onComplete: () -> Unit) {
        val chunks = splitTextSmart(text, MAX_CHUNK_SIZE)
        LogManager.addLog("📝 Текст разбит на ${chunks.size} частей")
        for ((index, chunk) in chunks.withIndex()) {
            LogManager.addLog("  Часть ${index + 1}: ${chunk.length} символов")
        }
        playChunksSequentially(context, chunks, onComplete)
    }

    // ===== РАЗБИВКА ТЕКСТА =====
    private fun splitTextSmart(text: String, maxSize: Int): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= maxSize) return listOf(trimmed)

        val sentenceSplit = Regex("(?<=[.!?])\\s+")
        val sentences = trimmed.split(sentenceSplit).filter { it.isNotBlank() }
        if (sentences.size > 1) {
            val result = combineParts(sentences, ". ", maxSize)
            if (result.size > 1) {
                LogManager.addLog("🔍 Разбито по предложениям на ${result.size} частей")
                return result
            }
        }

        val commaSplit = Regex(",\\s*")
        val clauses = trimmed.split(commaSplit).filter { it.isNotBlank() }
        if (clauses.size > 1) {
            val result = combineParts(clauses, ", ", maxSize)
            if (result.size > 1) {
                LogManager.addLog("🔍 Разбито по запятым на ${result.size} частей")
                return result
            }
        }

        val result = splitByWords(trimmed, maxSize)
        if (result.size > 1) {
            LogManager.addLog("🔍 Разбито по словам на ${result.size} частей")
        }
        return result
    }

    private fun combineParts(parts: List<String>, separator: String, maxSize: Int): List<String> {
        val result = mutableListOf<String>()
        var currentChunk = StringBuilder()
        for (part in parts) {
            val trimmedPart = part.trim()
            if (trimmedPart.isEmpty()) continue
            if (trimmedPart.length > maxSize) {
                if (currentChunk.isNotEmpty()) {
                    result.add(currentChunk.toString())
                    currentChunk = StringBuilder()
                }
                result.addAll(splitTextSmart(trimmedPart, maxSize))
                continue
            }
            val testChunk = if (currentChunk.isEmpty()) trimmedPart else "$currentChunk$separator$trimmedPart"
            if (testChunk.length <= maxSize) {
                if (currentChunk.isEmpty()) currentChunk = StringBuilder(trimmedPart)
                else currentChunk.append(separator).append(trimmedPart)
            } else {
                if (currentChunk.isNotEmpty()) result.add(currentChunk.toString())
                currentChunk = StringBuilder(trimmedPart)
            }
        }
        if (currentChunk.isNotEmpty()) result.add(currentChunk.toString())
        return result
    }

    private fun splitByWords(text: String, maxSize: Int): List<String> {
        val words = text.split(" ").filter { it.isNotBlank() }
        val result = mutableListOf<String>()
        var currentChunk = StringBuilder()
        for (word in words) {
            if (word.length > maxSize) {
                if (currentChunk.isNotEmpty()) result.add(currentChunk.toString())
                currentChunk = StringBuilder()
                result.add(word.substring(0, maxSize))
                continue
            }
            val testChunk = if (currentChunk.isEmpty()) word else "$currentChunk $word"
            if (testChunk.length <= maxSize) {
                if (currentChunk.isEmpty()) currentChunk = StringBuilder(word)
                else currentChunk.append(" $word")
            } else {
                if (currentChunk.isNotEmpty()) result.add(currentChunk.toString())
                currentChunk = StringBuilder(word)
            }
        }
        if (currentChunk.isNotEmpty()) result.add(currentChunk.toString())
        return result
    }

    fun setVolume(volume: Float) {
        internalVolume = volume.coerceIn(0f, 1f)
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackSpeed = speed.coerceIn(0.5f, 2.0f)
    }
    
    fun setAudioChannel(channel: Int) {
        audioChannel = when (channel) {
            0 -> 0 // ALARM
            3 -> 3 // COMMUNICATION
            else -> 3
        }
        val channelName = when (audioChannel) {
            0 -> "ALARM"
            3 -> "COMMUNICATION"
            else -> "UNKNOWN"
        }
        LogManager.addLog("🎧 Аудио-канал: $channelName")
    }

    fun stop() {
        isPlaying = false
        audioTrack?.let {
            try {
                it.stop()
                it.release()
            } catch (_: Exception) {}
        }
        audioTrack = null
        synchronized(queueLock) {
            speechQueue.clear()
            isProcessingQueue = false
        }
        LogManager.addLog("⏹ Звук остановлен")
    }

    fun isPlaying(): Boolean = isPlaying

    fun clearCache() {}

    // ===== ЗАГРУЗКА, ДЕКОДИРОВАНИЕ, ВОСПРОИЗВЕДЕНИЕ =====
    private fun playChunksSequentially(context: Context, chunks: List<String>, onComplete: () -> Unit) {
        if (chunks.isEmpty()) {
            onComplete()
            return
        }

        val currentChunk = chunks[0]
        val remainingChunks = chunks.subList(1, chunks.size)

        executor.submit {
            try {
                LogManager.addLog("🔊 TTS часть: '$currentChunk'")
                val audioBytes = TranslateEngine.synthesizeSpeech(currentChunk)

                if (audioBytes != null) {
                    val pcmData = decodeMp3ToPcm(audioBytes)
                    if (pcmData != null) {
                        playPcm(pcmData, TTS_SAMPLE_RATE)
                    } else {
                        LogManager.addLog("❌ Не удалось декодировать MP3")
                    }
                } else {
                    LogManager.addLog("❌ TTS ошибка: не удалось получить аудио")
                }

                mainHandler.post {
                    if (remainingChunks.isEmpty()) {
                        onComplete()
                    } else {
                        playChunksSequentially(context, remainingChunks, onComplete)
                    }
                }
            } catch (e: Exception) {
                LogManager.addLog("❌ TTS исключение: ${e.message}")
                e.printStackTrace()
                mainHandler.post {
                    if (remainingChunks.isEmpty()) onComplete()
                    else playChunksSequentially(context, remainingChunks, onComplete)
                }
            }
        }
    }

    // ===== ДЕКОДИРОВАНИЕ MP3 В PCM =====
    private fun decodeMp3ToPcm(mp3Data: ByteArray): ByteArray? {
        return try {
            val extractor = MediaExtractor()
            val dataSource = object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= mp3Data.size) return -1
                    val bytesToRead = minOf(size, mp3Data.size - position.toInt())
                    System.arraycopy(mp3Data, position.toInt(), buffer, offset, bytesToRead)
                    return bytesToRead
                }
                override fun getSize(): Long = mp3Data.size.toLong()
                override fun close() {}
            }
            extractor.setDataSource(dataSource)
            val trackIndex = selectTrack(extractor) ?: return null
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
            if (mime == null || !mime.startsWith("audio/")) {
                extractor.release()
                return null
            }

            val decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val outputStream = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            var isEos = false

            while (!isEos) {
                val inputIndex = decoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        isEos = true
                    } else {
                        val presentationTime = extractor.sampleTime
                        decoder.queueInputBuffer(inputIndex, 0, sampleSize, presentationTime, 0)
                        extractor.advance()
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 10000)
                if (outputIndex >= 0) {
                    val outputBuffer = decoder.getOutputBuffer(outputIndex)!!
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        isEos = true
                    }
                    if (bufferInfo.size > 0) {
                        val pcmChunk = ByteArray(bufferInfo.size)
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.get(pcmChunk)
                        outputStream.write(pcmChunk)
                    }
                    decoder.releaseOutputBuffer(outputIndex, false)
                }
            }

            decoder.stop()
            decoder.release()
            extractor.release()
            outputStream.toByteArray()
        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка декодирования MP3: ${e.message}")
            e.printStackTrace()
            null
        }
    }

    private fun selectTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) {
                return i
            }
        }
        return null
    }

    // ===== ИЗМЕНЕНИЕ СКОРОСТИ =====
    private fun changeSpeed(pcmData: ByteArray, sampleRate: Int, speed: Float): ByteArray {
        if (speed == 1.0f) return pcmData

        val sonic = Sonic(sampleRate, 1)
        sonic.setSpeed(speed)
        sonic.setPitch(1.0f)

        val shorts = ShortArray(pcmData.size / 2)
        for (i in shorts.indices) {
            val low = pcmData[i * 2].toInt() and 0xFF
            val high = pcmData[i * 2 + 1].toInt() and 0xFF
            shorts[i] = ((high shl 8) or low).toShort()
        }

        val inputBuffer = ShortBuffer.wrap(shorts)
        sonic.queueInput(inputBuffer)
        sonic.queueEndOfStream()

        val outputBuffer = ShortArray(shorts.size * 2)
        val totalOutput = ShortBuffer.wrap(outputBuffer)
        var totalSamplesRead = 0

        while (true) {
            val remaining = totalOutput.remaining()
            if (remaining == 0) break
            val samplesAvailable = sonic.getSamplesAvailable()
            if (samplesAvailable == 0) break
            val samplesToRead = minOf(samplesAvailable, remaining)
            val slice = totalOutput.slice()
            slice.limit(samplesToRead)
            sonic.getOutput(slice)
            totalOutput.position(totalOutput.position() + samplesToRead)
            totalSamplesRead += samplesToRead
        }

        if (totalSamplesRead == 0) {
            LogManager.addLog("⚠️ Sonic не выдал данных")
            return pcmData
        }

        val outputBytes = ByteArray(totalSamplesRead * 2)
        for (i in 0 until totalSamplesRead) {
            val sample = outputBuffer[i].toInt()
            outputBytes[i * 2] = (sample and 0xFF).toByte()
            outputBytes[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }

        return outputBytes
    }

    // ===== ВОСПРОИЗВЕДЕНИЕ PCM =====
    private fun playPcm(pcmData: ByteArray, sampleRate: Int) {
        try {
            // Применяем скорость (конвертация в short[] нужна только для Sonic)
            val processedPcm = if (playbackSpeed != 1.0f) {
                LogManager.addLog("⚡ Скорость ${playbackSpeed}x")
                changeSpeed(pcmData, sampleRate, playbackSpeed)
            } else {
                pcmData
            }

            val minBufferSize = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = maxOf(minBufferSize, processedPcm.size)

            val usage = when (audioChannel) {
                3 -> AudioAttributes.USAGE_VOICE_COMMUNICATION
                else -> AudioAttributes.USAGE_ALARM
            }
            
            val contentType = when (audioChannel) {
                3 -> 4 // CONTENT_TYPE_VOICE_COMMUNICATION
                else -> 0 // CONTENT_TYPE_SPEECH
            }
            
            val audioAttributes = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(contentType)
                .build()

            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            audioTrack?.let {
                try {
                    if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.stop()
                    it.release()
                } catch (_: Exception) {}
            }

            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(audioAttributes)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack?.play()
            // Внутренняя громкость — аппаратный gain AudioTrack, без конвертации PCM
            audioTrack?.setVolume(internalVolume.coerceIn(0f, 1f))
            audioTrack?.write(processedPcm, 0, processedPcm.size)
            isPlaying = true
            
            val channelName = when (audioChannel) {
                3 -> "COMMUNICATION"
                else -> "ALARM"
            }
            LogManager.addLog("▶️ Воспроизведение (канал: $channelName, громкость: ${(internalVolume*100).toInt()}%, скорость: ${playbackSpeed}x)")

            val durationMs = (processedPcm.size / (sampleRate * 2)).toLong() * 1000 + 200
            Thread.sleep(durationMs)

            // ===== ОСВОБОЖДАЕМ РЕСУРСЫ ПОСЛЕ ВОСПРОИЗВЕДЕНИЯ =====
            audioTrack?.let {
                try {
                    if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.stop()
                } catch (_: Exception) {}
                try {
                    it.release()
                } catch (_: Exception) {}
            }
            audioTrack = null
            isPlaying = false

        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка: ${e.message}")
            e.printStackTrace()
        }
    }
}