package com.example.cpumonitr.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

class OverlayMonitor(private val context: Context) {

    private var wm: WindowManager? = null
    private var tv: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var showing = false

    private val prefs
        get() = context.getSharedPreferences("overlay_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_X = "overlay_x"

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
            setTextColor(Color.BLACK)
            textSize = 11f
            setBackgroundColor(0xE6FFFFFF.toInt())
            setPadding(10, 0, 10, 0)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        tv = view

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val sh = statusBarHeight()
        val vMargin = (sh * 0.18).toInt()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            sh - 2 * vMargin,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.y = vMargin
        params.x = prefs.getInt(KEY_X, -1)
        lp = params

        setupDrag(view, params)

        try {
            wm?.addView(view, params)
            showing = true
            if (params.x < 0) centerHorizontally()
        } catch (e: Exception) {
            android.util.Log.e("OverlayMonitor", "addView failed", e)
            tv = null
            showing = false
        }
    }

    private fun measureTextWidth(): Int {
        val v = tv ?: return 0
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        return v.measuredWidth
    }

    private fun centerHorizontally() {
        val dm = context.resources.displayMetrics
        val sw = dm.widthPixels
        val tw = measureTextWidth()
        val margin = (10 * dm.density).toInt()
        val holeHalf = (45 * dm.density).toInt()
        var x = sw / 2 + holeHalf
        if (x + tw > sw - margin) {
            x = sw / 2 - holeHalf - tw
        }
        if (x < margin) x = margin
        moveTo(x, save = false)
    }

    private fun moveTo(x: Int, save: Boolean) {
        val p = lp ?: return
        p.x = x
        try {
            wm?.updateViewLayout(tv, p)
        } catch (e: Exception) {
        }
        if (save) prefs.edit().putInt(KEY_X, x).apply()
    }

    fun moveBy(dx: Int) {
        val p = lp ?: return
        val sw = context.resources.displayMetrics.widthPixels
        val tw = measureTextWidth()
        var nx = p.x + dx
        if (nx < 0) nx = 0
        if (nx + tw > sw) nx = sw - tw
        moveTo(nx, save = true)
    }

    fun setXPos(x: Int) {
        val sw = context.resources.displayMetrics.widthPixels
        val tw = measureTextWidth()
        var nx = x
        if (nx < 0) nx = 0
        if (nx + tw > sw) nx = sw - tw
        moveTo(nx, save = true)
    }

    private fun setupDrag(view: View, params: WindowManager.LayoutParams) {
        var startParamX = 0f
        var startRawX = 0f
        view.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startParamX = params.x.toFloat()
                    startRawX = ev.rawX
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val nx = (startParamX + (ev.rawX - startRawX)).toInt()
                    params.x = nx
                    try {
                        wm?.updateViewLayout(view, params)
                    } catch (e: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt(KEY_X, params.x).apply()
                    true
                }
                else -> false
            }
        }
    }

    fun update(text: String, bgColor: Int = 0x99000000.toInt()) {
        val v = tv ?: return
        v.post {
            v.text = text
            v.setBackgroundColor(bgColor)
            if (prefs.getInt(KEY_X, -1) < 0) centerHorizontally()
        }
    }

    fun autoPosition(screen: Bitmap, excludeLeft: Int = 0, excludeRight: Int = 0) {
        if (!showing) return
        val bandH = statusBarHeight()
        val needW = measureTextWidth() + 12
        val gap = findGap(screen, bandH, needW, excludeLeft, excludeRight)
        if (gap >= 0) moveTo(gap, save = true)
    }

    private fun findGap(
        bmp: Bitmap, bandH: Int, needW: Int,
        ex0: Int, ex1: Int
    ): Int {
        val w = bmp.width
        val h = minOf(bandH, bmp.height)
        val colMax = IntArray(w)
        for (x in 0 until w) {
            var maxLum = 0
            var y = 0
            while (y < h) {
                val c = bmp.getPixel(x, y)
                val lum = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                if (lum > maxLum) maxLum = lum
                y += 2
            }
            colMax[x] = maxLum
        }
        val thresh = 90
        var bestStart = -1
        var bestLen = 0
        var curStart = -1
        for (x in 0 until w) {
            val inHole = ex1 > ex0 && x in ex0..ex1
            if (!inHole && colMax[x] < thresh) {
                if (curStart < 0) curStart = x
                val len = x - curStart + 1
                if (len > bestLen) {
                    bestLen = len
                    bestStart = curStart
                }
            } else {
                curStart = -1
            }
        }
        return if (bestLen >= needW) bestStart else -1
    }

    fun hide() {
        if (!showing) return
        try {
            tv?.let { wm?.removeView(it) }
        } catch (e: Exception) {
        }
        tv = null
        lp = null
        showing = false
    }
}
