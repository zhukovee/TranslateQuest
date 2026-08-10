package com.translatequest.app

import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SpeechRecognizer {
    companion object {
        private const val SAMPLE_RATE = 16000f
    }

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var isInitialized = false
    private var onPartialResult: ((String) -> Unit)? = null
    private var onFinalResult: ((String) -> Unit)? = null

    fun initializeWithPath(modelPath: String): Boolean {
        try {
            LogManager.addLog("🔄 Загрузка модели из: $modelPath")

            val modelDir = File(modelPath)
            if (!modelDir.exists() || !modelDir.isDirectory) {
                LogManager.addLog("❌ Папка модели не найдена: $modelPath")
                return false
            }

            val requiredDirs = listOf("am", "conf", "graph", "ivector")
            for (dir in requiredDirs) {
                val subDir = File(modelDir, dir)
                if (!subDir.exists() || !subDir.isDirectory) {
                    LogManager.addLog("❌ Отсутствует папка: $dir в $modelPath")
                    return false
                }
            }
            LogManager.addLog("✅ Все необходимые папки найдены")

            model = Model(modelPath)
            recognizer = Recognizer(model, SAMPLE_RATE)

            isInitialized = true
            LogManager.addLog("✅ Модель Vosk загружена успешно")
            return true

        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка загрузки модели: ${e.message}")
            e.printStackTrace()
            isInitialized = false
            return false
        }
    }

    fun setListeners(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit
    ) {
        this.onPartialResult = onPartial
        this.onFinalResult = onFinal
    }

    fun processAudio(buffer: ShortArray, size: Int) {
        if (!isInitialized || recognizer == null) {
            return
        }

        try {
            val byteBuffer = ByteBuffer.allocate(size * 2)
            byteBuffer.order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until size) {
                byteBuffer.putShort(buffer[i])
            }
            val bytes = byteBuffer.array()

            if (recognizer?.acceptWaveForm(bytes, bytes.size) == true) {
                val result = recognizer?.result ?: "{}"
                val text = parseResult(result)
                if (text.isNotEmpty()) {
                    onFinalResult?.invoke(text)
                }
            } else {
                val partial = recognizer?.partialResult ?: "{}"
                val text = parsePartial(partial)
                if (text.isNotEmpty()) {
                    onPartialResult?.invoke(text)
                }
            }
        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка обработки аудио: ${e.message}")
        }
    }

    private fun parseResult(json: String): String {
        return try {
            val regex = "\"text\"\\s*:\\s*\"([^\"]*)\"".toRegex()
            regex.find(json)?.groupValues?.get(1) ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun parsePartial(json: String): String {
        return try {
            val regex = "\"partial\"\\s*:\\s*\"([^\"]*)\"".toRegex()
            regex.find(json)?.groupValues?.get(1) ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun reset() {
        recognizer?.reset()
    }

    fun release() {
        recognizer?.close()
        recognizer = null
        model?.close()
        model = null
        isInitialized = false
        LogManager.addLog("🔄 Vosk ресурсы освобождены")
    }

}