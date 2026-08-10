package com.translatequest.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

class ModelInstaller(private val context: Context) {

    companion object {
        const val REQUEST_CODE_SELECT_ZIP = 1001
    }

    private val modelStore = ModelStore(context)

    fun getModelPath(): File = modelStore.getModelPath()

    fun isModelInstalled(): Boolean = modelStore.isModelInstalled()

    fun installFromZip(uri: Uri, callback: (Boolean, String) -> Unit) {
        Thread {
            try {
                LogManager.addLog("📦 Установка модели из архива: $uri")

                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: throw Exception("Не удалось открыть файл")

                val success = modelStore.installFromZip(inputStream)
                if (success) {
                    callback(true, modelStore.getModelPath().absolutePath)
                } else {
                    callback(false, "Папка am не найдена в архиве")
                }

            } catch (e: Exception) {
                LogManager.addLog("❌ Ошибка установки: ${e.message}")
                callback(false, e.message ?: "Неизвестная ошибка")
            }
        }.start()
    }

    fun selectZipFile(activity: Activity) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            // Убрали EXTRA_INITIAL_URI — пользователь сам выберет папку
        }
        activity.startActivityForResult(intent, REQUEST_CODE_SELECT_ZIP)
    }
}
