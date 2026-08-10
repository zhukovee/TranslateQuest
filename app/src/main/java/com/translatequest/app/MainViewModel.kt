package com.translatequest.app

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf

// ============================================================
// === ViewModel ===
// ============================================================
object MainViewModel {
    private val _partialText = mutableStateOf("")
    val partialText: String get() = _partialText.value

    private val _pairs = mutableStateListOf<Pair<String, String>>()
    val pairs: List<Pair<String, String>> get() = _pairs

    fun updatePartialText(text: String) {
        _partialText.value = text
        if (text.isNotEmpty()) {
            LogManager.addLog("📝 Распознается: $text")
        }
    }

    fun addPair(original: String, translated: String) {
        _pairs.add(Pair(original, translated))
        if (_pairs.size > 100) {
            _pairs.removeAt(0)
        }
        _partialText.value = ""
        LogManager.addLog("✅ Добавлена пара: '$original' → '$translated'")
    }

    fun clearHistory() {
        _pairs.clear()
        _partialText.value = ""
        LogManager.addLog("🗑 История очищена")
    }
}
