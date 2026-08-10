package com.translatequest.app

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray

object TranslateEngine {
    
    private val ENDPOINTS = listOf(
        "https://translate.googleapis.com/translate_a/single",
        "https://clients5.google.com/translate_a/single"
    )
    
    private var fallbackAttempted = false
    private const val FALLBACK_DELAY_MS = 500L

    // ===== ПЕРЕВОД ТЕКСТА =====
    fun translate(text: String, from: String = "en", to: String = "ru"): String {
        if (!NetworkUtil.isNetworkAvailable()) {
            LogManager.addLog("❌ Нет интернета — перевод невозможен")
            return text
        }

        val serverIndex = SettingsManager.serverIndex.value
        val endpoint = ENDPOINTS.getOrElse(serverIndex) { ENDPOINTS[0] }
        val serverName = if (serverIndex == 0) "основной" else "альтернативный"

        return try {
            LogManager.addLog("🌐 Google Translate ($serverName): '$text' ($from → $to)")

            val encodedText = URLEncoder.encode(text, "UTF-8")
            val url = URL("$endpoint?client=gtx&sl=$from&tl=$to&dt=t&q=$encodedText")

            val connection = url.openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36")
            connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            connection.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
            connection.setRequestProperty("Referer", "https://translate.google.com/")
            
            connection.connectTimeout = 10000
            connection.readTimeout = 30000

            val responseCode = connection.responseCode
            if (NetworkUtil.isRateLimited(responseCode)) {
                LogManager.addLog("⚠️ 429 Too Many Requests — перевод пропущен")
                return text
            }

            val response = connection.inputStream.bufferedReader().readText()
            val translated = parseGoogleResponse(response)

            if (translated.isEmpty() && !fallbackAttempted) {
                LogManager.addLog("⚠️ Пустой ответ, пробуем альтернативный сервер...")
                fallbackAttempted = true
                Thread.sleep(FALLBACK_DELAY_MS)
                val fallbackResult = translate(text, from, to)
                fallbackAttempted = false
                return fallbackResult
            }

            LogManager.addLog("✅ Google Translate: '$text' → '$translated'")
            translated
        } catch (e: Exception) {
            LogManager.addLog("❌ Ошибка перевода ($serverName): ${e.message}")
            
            if (!fallbackAttempted) {
                fallbackAttempted = true
                val newIndex = if (serverIndex == 0) 1 else 0
                LogManager.addLog("🔄 Переключение на сервер: ${if (newIndex == 0) "основной" else "альтернативный"}")
                SettingsManager.setServerIndex(newIndex)
                Thread.sleep(FALLBACK_DELAY_MS)
                val result = translate(text, from, to)
                fallbackAttempted = false
                return result
            }
            
            fallbackAttempted = false
            text
        }
    }
    
    private fun parseGoogleResponse(response: String): String {
        try {
            val jsonArray = JSONArray(response)
            val firstArray = jsonArray.getJSONArray(0)
            
            val translations = mutableListOf<String>()
            for (i in 0 until firstArray.length()) {
                val item = firstArray.getJSONArray(i)
                if (item.length() > 0) {
                    val translated = item.getString(0)
                    if (translated.isNotEmpty()) {
                        translations.add(translated)
                    }
                }
            }
            
            if (translations.isNotEmpty()) {
                return translations.joinToString(" ")
            }
        } catch (e: Exception) {
            LogManager.addLog("⚠️ Ошибка парсинга JSON: ${e.message}")
        }
        
        return ""
    }
    
    // ===== СИНТЕЗ РЕЧИ (TTS) =====
    fun synthesizeSpeech(text: String, language: String = "ru"): ByteArray? {
        if (!NetworkUtil.isNetworkAvailable()) {
            LogManager.addLog("❌ Нет интернета — TTS недоступен")
            return null
        }

        // Пробуем несколько эндпоинтов
        val endpoints = listOf(
            "https://translate.google.com/translate_tts",
            "https://translate.googleapis.com/translate_tts",
            "https://clients5.google.com/translate_tts"
        )
        
        // Пробуем разные client параметры
        val clients = listOf("gtx", "tw-ob", "webapp")
        
        val totalPossibleTries = endpoints.size * clients.size
        var totalTries = 0
        
        for (endpoint in endpoints) {
            for (client in clients) {
                try {
                    val truncatedText = if (text.length > 350) text.substring(0, 350) else text
                    val encodedText = URLEncoder.encode(truncatedText, "UTF-8")
                    val url = "$endpoint?client=$client&tl=$language&q=$encodedText"
                    
                    LogManager.addLog("🔊 TTS попытка: $endpoint (client=$client)")
                    
                    val connection = URL(url).openConnection() as HttpURLConnection
                    
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36")
                    connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                    connection.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
                    connection.setRequestProperty("Accept-Encoding", "gzip, deflate, br")
                    connection.setRequestProperty("Connection", "keep-alive")
                    connection.setRequestProperty("Referer", "https://translate.google.com/")
                    connection.setRequestProperty("Sec-Fetch-Dest", "audio")
                    connection.setRequestProperty("Sec-Fetch-Mode", "no-cors")
                    connection.setRequestProperty("Sec-Fetch-Site", "same-origin")
                    connection.setRequestProperty("Cache-Control", "no-cache")
                    connection.setRequestProperty("Pragma", "no-cache")
                    
                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.instanceFollowRedirects = true
                    
                    val responseCode = connection.responseCode
                    
                    if (NetworkUtil.isRateLimited(responseCode)) {
                        LogManager.addLog("⚠️ 429 Too Many Requests — TTS пропущен")
                        continue
                    }
                    
                    LogManager.addLog("📊 TTS ответ: $responseCode")
                    
                    if (responseCode == HttpURLConnection.HTTP_OK) {
                        val audioData = connection.inputStream.readBytes()
                        LogManager.addLog("✅ TTS получено ${audioData.size} байт")
                        return audioData
                    } else {
                        val errorText = connection.errorStream?.bufferedReader()?.readText()
                        if (errorText != null && errorText.isNotEmpty()) {
                            if (!errorText.contains("<!DOCTYPE")) {
                                LogManager.addLog("❌ Ошибка: ${errorText.take(200)}")
                            }
                        }
                    }
                } catch (e: Exception) {
                    LogManager.addLog("⚠️ TTS исключение: ${e.message}")
                }
                
                totalTries++
                
                if (totalTries < totalPossibleTries) {
                    Thread.sleep(FALLBACK_DELAY_MS)
                }
            }
        }
        
        LogManager.addLog("❌ Все TTS эндпоинты недоступны")
        return null
    }
}