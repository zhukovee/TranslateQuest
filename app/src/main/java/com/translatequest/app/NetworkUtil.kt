package com.translatequest.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.HttpURLConnection

object NetworkUtil {

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isNetworkAvailable(): Boolean {
        val context = appContext ?: return true // если контекст не установлен — пропускаем проверку
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isRateLimited(responseCode: Int): Boolean {
        return responseCode == 429
    }

    fun checkAndLog(connection: HttpURLConnection, context: String): Boolean {
        if (isRateLimited(connection.responseCode)) {
            LogManager.addLog("⚠️ $context: 429 Too Many Requests — пауза")
            return true
        }
        return false
    }
}