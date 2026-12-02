package com.example.cpumonitr.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.example.cpumonitr.MainActivity
import com.example.cpumonitr.R
import com.example.cpumonitr.util.KeepAliveHelper
import com.example.cpumonitr.util.OverlayMonitor
import com.example.cpumonitr.util.StatusBarIconFactory
import com.example.cpumonitr.util.SystemMonitor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MonitorService : Service() {

    companion object {
        const val CHANNEL_ID = "cpu_monitor_channel_v2"
        const val NOTIFICATION_ID = 1001
        const val PREFS = "monitor_prefs"
        const val KEY_OVERLAY = "show_in_status_bar"
        const val ACTION_SET_OVERLAY = "com.example.cpumonitr.SET_OVERLAY"
        const val EXTRA_ENABLE = "enable"
        const val ACTION_AUTO_POSITION = "com.example.cpumonitr.AUTO_POSITION"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_EX_LEFT = "ex_left"
        const val EXTRA_EX_RIGHT = "ex_right"
        const val ACTION_MOVE_OVERLAY = "com.example.cpumonitr.MOVE_OVERLAY"
        const val EXTRA_DX = "dx"
        const val ACTION_SET_OVERLAY_X = "com.example.cpumonitr.SET_OVERLAY_X"
        const val EXTRA_X = "x"
        var isRunning = false
            private set
        var explicitStop = false

        fun setOverlayX(context: Context, x: Int) {
            val intent = Intent(context, MonitorService::class.java).apply {
                action = ACTION_SET_OVERLAY_X
                putExtra(EXTRA_X, x)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun moveOverlay(context: Context, dx: Int) {
            val intent = Intent(context, MonitorService::class.java).apply {
                action = ACTION_MOVE_OVERLAY
                putExtra(EXTRA_DX, dx)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun autoPosition(context: Context, resultCode: Int, data: Intent, exLeft: Int, exRight: Int) {
            val intent = Intent(context, MonitorService::class.java).apply {
                action = ACTION_AUTO_POSITION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_EX_LEFT, exLeft)
                putExtra(EXTRA_EX_RIGHT, exRight)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun setOverlay(context: Context, enable: Boolean) {
            setStatusBarEnabled(context, enable)
            if (isRunning) {
                val intent = Intent(context, MonitorService::class.java).apply {
                    action = ACTION_SET_OVERLAY
                    putExtra(EXTRA_ENABLE, enable)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun isStatusBarEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_OVERLAY, true)
        }

        fun setStatusBarEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_OVERLAY, enabled).apply()
        }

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
    private var overlay: OverlayMonitor? = null
    private val updateRunnable = object : Runnable {
        override fun run() {
            updateNotification()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        overlay = OverlayMonitor(this)
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("CPU: -- | MEM: --"))
        if (intent?.action == ACTION_SET_OVERLAY) {
            val en = intent.getBooleanExtra(EXTRA_ENABLE, true)
            if (en) overlay?.show() else overlay?.hide()
        } else if (intent?.action == ACTION_AUTO_POSITION) {
            if (!isStatusBarEnabled(this)) overlay?.show()
            val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val exL = intent.getIntExtra(EXTRA_EX_LEFT, 0)
            val exR = intent.getIntExtra(EXTRA_EX_RIGHT, 0)
            @Suppress("DEPRECATION")
            val data: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
            if (data != null) {
                Thread { captureAndPosition(code, data, exL, exR) }.start()
            }
        } else if (intent?.action == ACTION_MOVE_OVERLAY) {
            if (!isStatusBarEnabled(this)) overlay?.show()
            val dx = intent.getIntExtra(EXTRA_DX, 0)
            overlay?.moveBy(dx)
        } else if (intent?.action == ACTION_SET_OVERLAY_X) {
            if (!isStatusBarEnabled(this)) overlay?.show()
            val x = intent.getIntExtra(EXTRA_X, 0)
            overlay?.setXPos(x)
        } else if (isStatusBarEnabled(this)) {
            overlay?.show()
        }
        handler.removeCallbacks(updateRunnable)
        handler.postDelayed(updateRunnable, 0)
        startGuardService()
        KeepAliveHelper.scheduleAliveCheck(this)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        overlay?.hide()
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

        val notification = buildNotification(content, subText, "C$cpuStr M$memStr")
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
        overlay?.update("C$cpuStr M$memStr", colorForMemory(memUsage))
    }

    private fun colorForMemory(mem: Float): Int {
        val m = Math.round(mem)
        val argb = when {
            m <= 33 -> 0xE6A5D6A7.toInt()   // 浅绿
            m <= 70 -> 0xE6FFE082.toInt()   // 浅黄
            else -> 0xE6FF8A80.toInt()      // 浅红
        }
        return argb
    }

    private fun buildNotification(content: String, subText: String? = null, iconText: String = "--"): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val smallIcon = try {
            StatusBarIconFactory.create(this, iconText)
        } catch (e: Exception) {
            null
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder.setContentTitle(getString(R.string.app_name))
            .setContentText(content)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(Notification.PRIORITY_MIN)
            .setCategory(Notification.CATEGORY_SERVICE)

        if (smallIcon != null) {
            builder.setSmallIcon(smallIcon)
        } else {
            builder.setSmallIcon(R.drawable.ic_monitor)
        }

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
                NotificationManager.IMPORTANCE_LOW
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

    private fun captureAndPosition(resultCode: Int, data: Intent, exLeft: Int, exRight: Int) {
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mgr.getMediaProjection(resultCode, data) ?: return
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.getRealMetrics(metrics)
            val w = metrics.widthPixels
            val h = metrics.heightPixels
            val dpi = metrics.densityDpi

            val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            val latch = CountDownLatch(1)
            var captured: Bitmap? = null
            reader.setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * w
                    val bmp = Bitmap.createBitmap(
                        w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
                    )
                    bmp.copyPixelsFromBuffer(buffer)
                    captured = Bitmap.createBitmap(bmp, 0, 0, w, h)
                } catch (e: Exception) {
                    android.util.Log.e("MonitorService", "frame parse failed", e)
                } finally {
                    image.close()
                    latch.countDown()
                }
            }, Handler(Looper.getMainLooper()))

            var display: VirtualDisplay? = null
            try {
                display = projection.createVirtualDisplay(
                    "cap", w, h, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface, null, null
                )
                latch.await(2, TimeUnit.SECONDS)
            } finally {
                display?.release()
                projection.stop()
                reader.close()
            }

            val bmp = captured
            if (bmp != null) {
                overlay?.autoPosition(bmp, exLeft, exRight)
            }
        } catch (e: Exception) {
            android.util.Log.e("MonitorService", "capture failed", e)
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
