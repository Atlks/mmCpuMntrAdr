package com.example.cpumonitr.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.example.cpumonitr.MainActivity
import com.example.cpumonitr.R
import com.example.cpumonitr.util.KeepAliveHelper
import com.example.cpumonitr.util.SystemMonitor

class MonitorService : Service() {

    companion object {
        const val CHANNEL_ID = "cpu_monitor_channel"
        const val NOTIFICATION_ID = 1001
        var isRunning = false
            private set
        var explicitStop = false

        fun start(context: Context) {
            explicitStop = false
            val intent = Intent(context, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            explicitStop = true
            val intent = Intent(context, MonitorService::class.java)
            context.stopService(intent)
            val gIntent = Intent(context, GuardService::class.java)
            context.stopService(gIntent)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val updateRunnable = object : Runnable {
        override fun run() {
            updateNotification()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("CPU: -- | MEM: --"))
        handler.removeCallbacks(updateRunnable)
        handler.postDelayed(updateRunnable, 0)
        startGuardService()
        KeepAliveHelper.scheduleAliveCheck(this)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacks(updateRunnable)
        restartSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification() {
        val cpuUsage = SystemMonitor.getCpuUsage()
        val memUsage = SystemMonitor.getMemoryUsage(this)
        val memDetail = SystemMonitor.getMemoryDetail(this)

        val cpuStr = String.format("%.0f%%", cpuUsage)
        val memStr = String.format("%.0f%%", memUsage)
        val content = "CPU:$cpuStr  MEM:$memStr"

        val memUsedMB = memDetail.first / (1024 * 1024)
        val memTotalMB = memDetail.second / (1024 * 1024)
        val subText = "Used: ${memUsedMB}MB / ${memTotalMB}MB"

        val notification = buildNotification(content, subText)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(content: String, subText: String? = null): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_monitor)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        if (subText != null) {
            builder.setSubText(subText)
        }

        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "System Monitor",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun startGuardService() {
        val intent = Intent(this, GuardService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun restartSelf() {
        if (explicitStop) return
        handler.postDelayed({
            val intent = Intent(this, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }, 1000)
    }
}
