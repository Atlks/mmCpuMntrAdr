package com.example.cpumonitr.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.content.Context

object StatusBarIconFactory {

    fun create(context: Context, text: String): Icon {
        val density = context.resources.displayMetrics.density
        val heightPx = (24 * density).toInt().coerceAtLeast(48)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD)
            textSize = heightPx * 0.60f
        }

        val textWidth = paint.measureText(text)
        val widthPx = (textWidth + 6 * density).toInt().coerceAtLeast(heightPx)

        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val x = (widthPx - textWidth) / 2f
        val y = heightPx / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(text, x, y, paint)

        return Icon.createWithBitmap(bmp)
    }
}
