package com.example.cpumonitr.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

object SystemMonitor {

    private val lastCpuTotal = HashMap<Int, Long>()
    private val lastCpuIdle = HashMap<Int, Long>()

    private fun onlineCores(): List<Int> {
        val res = ArrayList<Int>()
        try {
            val s = File("/sys/devices/system/cpu/online").readText().trim()
            for (part in s.split(",")) {
                if (part.contains("-")) {
                    val r = part.split("-")
                    val a = r[0].trim().toInt()
                    val b = r[1].trim().toInt()
                    for (i in a..b) res.add(i)
                } else if (part.isNotBlank()) res.add(part.trim().toInt())
            }
        } catch (e: Exception) {
        }
        if (res.isEmpty()) res.add(0)
        return res
    }

    fun getCpuUsage(): Float {
        return try {
            var dTotal = 0L
            var dIdle = 0L
            for (c in onlineCores()) {
                val f = File("/sys/devices/system/cpu/cpu$c/cpufreq/stats/time_in_state")
                if (!f.exists()) continue
                var total = 0L
                var minFreq = Long.MAX_VALUE
                var minTime = 0L
                for (line in f.readLines()) {
                    val p = line.trim().split(Regex("\\s+"))
                    if (p.size < 2) continue
                    val freq = p[0].toLong()
                    val t = p[1].toLong()
                    total += t
                    if (freq < minFreq) {
                        minFreq = freq
                        minTime = t
                    }
                }
                dTotal += total - (lastCpuTotal[c] ?: 0L)
                dIdle += minTime - (lastCpuIdle[c] ?: 0L)
                lastCpuTotal[c] = total
                lastCpuIdle[c] = minTime
            }
            if (dTotal <= 0L) 0f
            else ((dTotal - dIdle).toFloat() / dTotal.toFloat()) * 100f
        } catch (e: Exception) {
            0f
        }
    }

    fun getMemoryUsage(context: Context): Float {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalMem = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            memInfo.totalMem
        } else {
            val bi = android.os.Build.VERSION.SDK_INT
            @Suppress("DEPRECATION")
            memInfo.totalMem
        }

        if (totalMem == 0L) return 0f
        val usedMem = totalMem - memInfo.availMem
        return (usedMem.toFloat() / totalMem.toFloat()) * 100f
    }

    fun getMemoryDetail(context: Context): Pair<Long, Long> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val total = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) memInfo.totalMem else 0L
        val used = total - memInfo.availMem
        return Pair(used, total)
    }
}
