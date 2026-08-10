package com.translatequest.app

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class ModelDownloader(private val context: Context) {
    companion object {
        private val MODEL_URLS = listOf(
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
            "https://github.com/alphacep/vosk-models/raw/main/vosk-model-small-en-us-0.15.zip"
        )
    }

    private val modelStore = ModelStore(context)

    // ===== ВНЕШНЕЕ ХРАНИЛИЩЕ =====
    fun isModelDownloaded(): Boolean {
        val downloaded = modelStore.isModelInstalled()
        if (downloaded) {
            LogManager.addLog("✅ Модель найдена (есть am)")
        } else {
            LogManager.addLog("⚠️ Модель не найдена или повреждена")
        }
        return downloaded
    }

    fun getModelPath(): String = modelStore.getModelPath().absolutePath

    fun downloadModel(callback: (Boolean, String) -> Unit) {
        Thread {
            try {
                LogManager.addLog("📥 Проверка модели...")
                
                if (isModelDownloaded()) {
                    LogManager.addLog("✅ Модель уже скачана: ${getModelPath()}")
                    callback(true, getModelPath())
                    return@Thread
                }

                // Проверяем интернет
                LogManager.addLog("📡 Проверка интернета...")
                if (!NetworkUtil.isNetworkAvailable()) {
                    LogManager.addLog("❌ Нет интернет-соединения")
                    callback(false, "Нет интернет-соединения")
                    return@Thread
                }
                LogManager.addLog("✅ Интернет доступен")

                val modelPath = modelStore.getModelPath()
                val modelDir = modelPath.parentFile
                if (modelDir != null && !modelDir.exists()) {
                    modelDir.mkdirs()
                    LogManager.addLog("📁 Создана папка: ${modelDir.absolutePath}")
                }

                // Удаляем старую модель, если есть
                if (modelPath.exists()) {
                    modelPath.deleteRecursively()
                    LogManager.addLog("🗑 Старая модель удалена")
                }
                modelPath.mkdirs()

                var lastError = ""
                for ((index, urlString) in MODEL_URLS.withIndex()) {
                    LogManager.addLog("📥 Попытка ${index + 1}/${MODEL_URLS.size}: $urlString")
                    
                    try {
                        val zipFile = downloadFile(urlString)
                        if (zipFile != null && zipFile.exists() && zipFile.length() > 0) {
                            LogManager.addLog("✅ Скачано: ${zipFile.length() / (1024 * 1024)} МБ")
                            
                            LogManager.addLog("📦 Распаковка...")
                            val success = modelStore.installFromZip(FileInputStream(zipFile))
                            zipFile.delete()
                            
                            if (success) {
                                LogManager.addLog("✅ Модель сохранена: ${modelPath.absolutePath}")
                                callback(true, modelPath.absolutePath)
                                return@Thread
                            } else {
                                modelPath.deleteRecursively()
                                LogManager.addLog("🗑 Неправильная модель удалена")
                            }
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "Неизвестная ошибка"
                        LogManager.addLog("❌ Ошибка на зеркале ${index + 1}: ${e.message}")
                    }
                }

                LogManager.addLog("❌ Все зеркала недоступны: $lastError")
                callback(false, "Все зеркала недоступны: $lastError")

            } catch (e: Exception) {
                LogManager.addLog("❌ Ошибка загрузки модели: ${e.message}")
                e.printStackTrace()
                callback(false, e.message ?: "Неизвестная ошибка")
            }
        }.start()
    }

    private fun downloadFile(urlString: String): File? {
        val zipFile = File(context.cacheDir, "model_${System.currentTimeMillis()}.zip")
        
        try {
            val connection = URL(urlString).openConnection() as HttpURLConnection
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0")
            connection.connect()

            val responseCode = connection.responseCode
            if (NetworkUtil.isRateLimited(responseCode)) {
                LogManager.addLog("⚠️ 429 Too Many Requests при скачивании модели")
                connection.disconnect()
                return null
            }
            if (responseCode != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                return null
            }

            val contentLength = connection.contentLength
            if (contentLength > 0) {
                LogManager.addLog("📦 Размер: ${contentLength / (1024 * 1024)} МБ")
            }

            LogManager.addLog("⬇️ Загрузка...")
            
            val input = connection.inputStream
            val output = FileOutputStream(zipFile)
            val buffer = ByteArray(8192)
            var bytesRead: Int
            var totalBytes = 0L
            var lastUpdate = System.currentTimeMillis()

            while (input.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
                totalBytes += bytesRead
                
                val now = System.currentTimeMillis()
                if (now - lastUpdate > 2000) {
                    val mb = totalBytes / (1024 * 1024)
                    if (contentLength > 0) {
                        val percent = (totalBytes * 100 / contentLength).toInt()
                        LogManager.addLog("📥 $mb МБ ($percent%)")
                    } else {
                        LogManager.addLog("📥 $mb МБ")
                    }
                    lastUpdate = now
                }
            }
            
            input.close()
            output.close()
            connection.disconnect()
            
            return zipFile
            
        } catch (e: Exception) {
            zipFile.delete()
            return null
        }
    }
}
