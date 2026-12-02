package com.example.cpumonitr.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.RandomAccessFile

object SystemMonitor {

    private var lastTotalCpu = 0L
    private var lastIdleCpu = 0L

    fun getCpuUsage(): Float {
        return try {
            val raf = RandomAccessFile("/proc/stat", "r")
            val load = raf.readLines()
            raf.close()
            val cpuLine = load.firstOrNull { it.startsWith("cpu ") } ?: return 0f
            val fields = cpuLine.split("\\s+".toRegex()).toTypedArray()

            var total = 0L
            for (i in 1 until fields.size) {
                total += fields[i].toLong()
            }
            val idle = fields[4].toLong() + fields[5].toLong()

            val diffTotal = total - lastTotalCpu
            val diffIdle = idle - lastIdleCpu
            lastTotalCpu = total
            lastIdleCpu = idle

            if (diffTotal == 0L) 0f
            else ((diffTotal - diffIdle).toFloat() / diffTotal.toFloat()) * 100f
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
