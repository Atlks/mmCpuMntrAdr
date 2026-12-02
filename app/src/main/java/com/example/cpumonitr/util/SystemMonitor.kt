package com.example.cpumonitr.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

object SystemMonitor {

    private val lastIdle = HashMap<Int, Long>()
    private var lastWallUs = 0L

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
            val nowUs = System.nanoTime() / 1000L
            val cores = onlineCores()
            var idleSum = 0L
            for (c in cores) {
                var idleC = 0L
                for (s in 0..7) {
                    val f = File("/sys/devices/system/cpu/cpu$c/cpuidle/state$s/time")
                    if (f.exists()) {
                        idleC += f.readText().trim().toLongOrNull() ?: 0L
                    }
                }
                val prev = lastIdle[c]
                if (prev != null) idleSum += idleC - prev
                lastIdle[c] = idleC
            }
            val wall = if (lastWallUs == 0L) 0L else nowUs - lastWallUs
            lastWallUs = nowUs
            if (wall <= 0L || cores.isEmpty()) return 0f
            val capacity = wall * cores.size
            var busy = capacity - idleSum
            if (busy < 0) busy = 0
            val usage = busy.toFloat() / capacity.toFloat() * 100f
            usage.coerceIn(0f, 100f)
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
