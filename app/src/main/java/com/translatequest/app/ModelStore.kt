package com.translatequest.app

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

// ===== ЕДИНОЕ ХРАНИЛИЩЕ МОДЕЛИ VOSK: путь + установка из ZIP + проверка =====
class ModelStore(private val context: Context) {
    companion object {
        const val MODEL_NAME = "vosk-model-small-en-us-0.15"
    }

    private fun getExternalModelPath(): File {
        val externalDir = context.getExternalFilesDir(null) ?: context.filesDir
        return File(externalDir, MODEL_NAME)
    }

    fun getModelPath(): File {
        val externalPath = getExternalModelPath()
        if (externalPath.exists() && externalPath.isDirectory) return externalPath
        return File(context.filesDir, MODEL_NAME)
    }

    fun isModelInstalled(): Boolean {
        val modelPath = getModelPath()
        return modelPath.exists() && modelPath.isDirectory && File(modelPath, "am").exists()
    }

    // ===== УСТАНОВКА МОДЕЛИ ИЗ ZIP-ПОТОКА =====
    fun installFromZip(inputStream: InputStream): Boolean {
        val modelPath = getExternalModelPath()
        LogManager.addLog("📦 Установка модели в: ${modelPath.absolutePath}")

        if (modelPath.exists()) {
            modelPath.deleteRecursively()
        }
        modelPath.mkdirs()

        var fileCount = 0
        var lastUpdate = System.currentTimeMillis()

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val entryName = entry.name
                // Убираем возможный лишний корневой каталог
                val cleanName = if (entryName.startsWith("$MODEL_NAME/")) {
                    entryName.substring("$MODEL_NAME/".length)
                } else {
                    entryName
                }

                // Пропускаем пустые имена и корневой каталог
                if (cleanName.isNotEmpty() && !cleanName.endsWith("/")) {
                    val targetFile = File(modelPath, cleanName)
                    targetFile.parentFile?.mkdirs()

                    FileOutputStream(targetFile).use { fos ->
                        val buffer = ByteArray(8192)
                        var len: Int
                        while (zis.read(buffer).also { len = it } != -1) {
                            fos.write(buffer, 0, len)
                        }
                    }
                    fileCount++
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate > 3000) {
                        LogManager.addLog("📦 Распаковано: $fileCount файлов")
                        lastUpdate = now
                    }
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        LogManager.addLog("✅ Распаковано $fileCount файлов")

        // Проверяем наличие папки am
        if (File(modelPath, "am").exists()) {
            LogManager.addLog("✅ Модель установлена успешно")
            return true
        }

        LogManager.addLog("❌ Папка am не найдена в архиве")
        modelPath.deleteRecursively()
        return false
    }
}
