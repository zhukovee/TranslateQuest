package com.translatequest.app

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import kotlinx.coroutines.*

object PerformanceMonitor {
    private var job: Job? = null
    
    private const val INTERVAL_MS = 10000L
    private const val CLK_TCK = 100L
    
    private var prevSysTotal: Long = 0
    private var prevProcTicks: Long = 0
    
    fun start(context: Context) {
        stop()
        
        job = CoroutineScope(Dispatchers.Default).launch {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            
            while (isActive) {
                // Если логи выключены — не тратим ресурсы на замеры
                if (SettingsManager.logsEnabled.value) {
                    val info = getInfo(am)
                    LogManager.addLog(info)
                }
                delay(INTERVAL_MS)
            }
        }
        
        LogManager.addLog("📊 Мониторинг производительности запущен (интервал ${INTERVAL_MS / 1000}с)")
    }
    
    fun stop() {
        job?.cancel()
        job = null
        prevSysTotal = 0
        prevProcTicks = 0
    }
    
    private fun getInfo(am: ActivityManager?): String {
        val runtime = Runtime.getRuntime()
        val totalMem = runtime.totalMemory() / (1024 * 1024)
        val freeMem = runtime.freeMemory() / (1024 * 1024)
        val usedMem = totalMem - freeMem
        
        val nativeHeapUsed = Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        
        val pid = Process.myPid()
        val memInfo = if (am != null) {
            val pids = intArrayOf(pid)
            val memInfos = am.getProcessMemoryInfo(pids)
            if (memInfos.isNotEmpty()) memInfos[0] else null
        } else null
        
        val pss = memInfo?.totalPss?.div(1024) ?: 0
        
        val cpu = readCpuUsage()
        
        return "📊 Память: ${usedMem}M (Java) + ${nativeHeapUsed}M (Native) | PSS: ${pss}M | CPU: ${cpu}"
    }
    
    private fun readCpuUsage(): String {
        try {
            val sysStatStr = try {
                val lines = java.io.File("/proc/stat").readLines()
                lines.firstOrNull { it.startsWith("cpu ") }
            } catch (_: Exception) {
                null
            }
            
            val sysTotal = if (sysStatStr != null) {
                val parts = sysStatStr.split("\\s+".toRegex())
                if (parts.size >= 5) {
                    (parts[1].toLongOrNull() ?: 0) +
                    (parts[2].toLongOrNull() ?: 0) +
                    (parts[3].toLongOrNull() ?: 0) +
                    (parts[4].toLongOrNull() ?: 0)
                } else 0
            } else 0
            
            val procStat = try {
                java.io.File("/proc/self/stat").readText().trim()
            } catch (_: Exception) {
                return "N/A"
            }
            
            val closeParen = procStat.lastIndexOf(')')
            if (closeParen < 0) return "N/A"
            val afterParen = procStat.substring(closeParen + 1).trim()
            val procParts = afterParen.split("\\s+".toRegex())
            val procUtime = procParts.getOrNull(11)?.toLongOrNull() ?: 0
            val procStime = procParts.getOrNull(12)?.toLongOrNull() ?: 0
            val procTicks = procUtime + procStime
            
            if (prevProcTicks == 0L) {
                prevSysTotal = sysTotal
                prevProcTicks = procTicks
                return "0% (первый замер)"
            }
            
            val deltaProcTicks = procTicks - prevProcTicks
            prevProcTicks = procTicks
            
            if (sysTotal == 0L || prevSysTotal == 0L) {
                prevSysTotal = sysTotal
                val cpuSeconds = deltaProcTicks.toDouble() / CLK_TCK
                val percent = (cpuSeconds * 1000.0 / INTERVAL_MS * 100.0).coerceIn(0.0, 100.0)
                return "%.1f%%".format(percent)
            }
            
            val deltaSys = sysTotal - prevSysTotal
            prevSysTotal = sysTotal
            
            if (deltaSys <= 0) return "0%"
            
            val cores = Runtime.getRuntime().availableProcessors()
            val percent = (deltaProcTicks.toDouble() / deltaSys * 100.0 * cores).coerceIn(0.0, 100.0)
            
            return "%.1f%%".format(percent)
        } catch (e: Exception) {
            return "N/A"
        }
    }
}