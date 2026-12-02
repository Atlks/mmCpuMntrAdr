package com.example.cpumonitr.util

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class OverlayMonitor(private val context: Context) {

    private var wm: WindowManager? = null
    private var tv: TextView? = null
    private var showing = false

    companion object {
        fun hasPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else true
        }

        fun requestPermission(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                } catch (e: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
        }
    }

    private fun statusBarHeight(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id)
        else (24 * context.resources.displayMetrics.density).toInt()
    }

    fun show() {
        if (showing) return
        wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setBackgroundColor(0x99000000.toInt())
            setPadding(10, 0, 10, 0)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
        }
        tv = view

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            statusBarHeight(),
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.x = 0
        lp.y = 0

        try {
            wm?.addView(view, lp)
            showing = true
        } catch (e: Exception) {
            android.util.Log.e("OverlayMonitor", "addView failed", e)
            tv = null
            showing = false
        }
    }

    fun update(text: String) {
        val v = tv ?: return
        v.post { v.text = text }
    }

    fun hide() {
        if (!showing) return
        try {
            tv?.let { wm?.removeView(it) }
        } catch (e: Exception) {
        }
        tv = null
        showing = false
    }
}
