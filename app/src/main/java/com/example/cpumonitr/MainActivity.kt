package com.example.cpumonitr

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.cpumonitr.databinding.ActivityMainBinding
import com.example.cpumonitr.service.MonitorService
import com.example.cpumonitr.util.OverlayMonitor
import com.example.cpumonitr.util.SystemMonitor

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var projectionManager: MediaProjectionManager

    companion object {
        private const val REQ_PROJECTION = 2001
        private const val PREFS = "monitor_prefs"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        requestNotificationPermission()
        requestIgnoreBatteryOptimization()

        updateStatus()

        binding.btnToggle.setOnClickListener {
            if (MonitorService.isRunning) {
                MonitorService.stop(this)
            } else {
                MonitorService.start(this)
            }
            binding.btnToggle.postDelayed({ updateStatus() }, 500)
        }

        binding.btnBattery.setOnClickListener {
            openBatterySettings()
        }

        binding.btnOverlay.setOnClickListener {
            val newVal = !MonitorService.isStatusBarEnabled(this)
            MonitorService.setOverlay(this, newVal)
            if (newVal && !OverlayMonitor.hasPermission(this)) {
                OverlayMonitor.requestPermission(this)
            }
            binding.btnOverlay.postDelayed({ updateStatus() }, 300)
        }

        binding.btnAuto.setOnClickListener {
            if (!MonitorService.isRunning) {
                MonitorService.start(this)
            }
            if (!OverlayMonitor.hasPermission(this)) {
                OverlayMonitor.requestPermission(this)
                return@setOnClickListener
            }
            try {
                startActivityForResult(projectionManager.createScreenCaptureIntent(), REQ_PROJECTION)
            } catch (e: Exception) {
            }
        }

        val sw = resources.displayMetrics.widthPixels
        binding.seekMove.max = sw
        val savedX = getSharedPreferences("overlay_prefs", Context.MODE_PRIVATE).getInt("overlay_x", sw / 2)
        binding.seekMove.progress = savedX.coerceIn(0, sw)
        binding.seekMove.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) MonitorService.setOverlayX(this@MainActivity, value)
            }

            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        binding.btnMoveLeft.setOnClickListener { MonitorService.moveOverlay(this, -60) }
        binding.btnMoveRight.setOnClickListener { MonitorService.moveOverlay(this, 60) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PROJECTION && resultCode == RESULT_OK && data != null) {
            val range = cutoutRange()
            MonitorService.autoPosition(this, resultCode, data, range.first, range.second)
        }
    }

    private fun statusBarHeightPx(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id)
        else (24 * resources.displayMetrics.density).toInt()
    }

    private fun cutoutRange(): Pair<Int, Int> {
        val insets = window.decorView.rootWindowInsets ?: return Pair(0, 0)
        val cutout = insets.displayCutout ?: return Pair(0, 0)
        val band = statusBarHeightPx()
        var left = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        for (rect in cutout.boundingRects) {
            if (rect.top <= band) {
                left = minOf(left, rect.left)
                right = maxOf(right, rect.right)
            }
        }
        return if (left == Int.MAX_VALUE) Pair(0, 0) else Pair(left, right)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val running = MonitorService.isRunning
        binding.tvStatus.text = if (running) "Service Running" else "Service Stopped"
        binding.tvStatus.setTextColor(
            if (running) ContextCompat.getColor(this, android.R.color.holo_green_dark)
            else ContextCompat.getColor(this, android.R.color.holo_red_dark)
        )
        binding.btnToggle.text = if (running) "Stop Monitor" else "Start Monitor"

        val overlayOn = MonitorService.isStatusBarEnabled(this)
        binding.btnOverlay.text = if (overlayOn) "Status Bar Display: ON" else "Status Bar Display: OFF"

        val cpu = SystemMonitor.getCpuUsage()
        val mem = SystemMonitor.getMemoryUsage(this)
        val memDetail = SystemMonitor.getMemoryDetail(this)
        binding.tvInfo.text = String.format(
            "CPU: %.1f%%\nMemory: %.1f%%\nUsed: %d MB / %d MB",
            cpu, mem,
            memDetail.first / (1024 * 1024),
            memDetail.second / (1024 * 1024)
        )
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }
    }

    private fun requestIgnoreBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    intent.data = Uri.parse("package:$packageName")
                    startActivity(intent)
                } catch (e: Exception) {
                    try {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        startActivity(intent)
                    } catch (ex: Exception) {
                        // fallback silently
                    }
                }
            }
        }
    }

    private fun openBatterySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                startActivity(intent)
            } catch (e: Exception) {
                // no-op
            }
        }
    }
}
