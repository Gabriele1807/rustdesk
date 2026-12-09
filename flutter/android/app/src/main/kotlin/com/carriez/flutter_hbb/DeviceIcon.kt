package com.carriez.flutter_hbb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi

// Circle with the initials of a device, for the pinned shortcut.
object DeviceIcon {
    // Dark enough for white text at 4.5:1.
    private val palette = intArrayOf(
        0xFF1565C0.toInt(), 0xFF2E7D32.toInt(), 0xFF6A1B9A.toInt(), 0xFFC62828.toInt(),
        0xFFAD1457.toInt(), 0xFF00695C.toInt(), 0xFF4E342E.toInt(), 0xFF283593.toInt(),
    )
    private const val CANVAS_DP = 108f
    private const val CIRCLE_DP = 72f

    fun colorFor(id: String): Int = palette[Math.floorMod(id.hashCode(), palette.size)]

    fun initials(name: String, id: String): String {
        val source = name.trim().ifEmpty { id }
        val words = source.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val text = when {
            words.size >= 2 -> firstCodePoint(words[0]) + firstCodePoint(words[1])
            words.size == 1 -> {
                val w = words[0]
                w.substring(0, w.offsetByCodePoints(0, minOf(2, w.codePointCount(0, w.length))))
            }
            else -> "?"
        }
        return text.uppercase()
    }

    private fun firstCodePoint(word: String) = String(Character.toChars(word.codePointAt(0)))

    @RequiresApi(Build.VERSION_CODES.O)
    fun create(context: Context, name: String, id: String, maxPx: Int): Icon {
        val density = context.resources.displayMetrics.density
        val size = minOf((CANVAS_DP * density).toInt(), maxPx.coerceAtLeast(1)).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val diameter = size * CIRCLE_DP / CANVAS_DP
        val center = size / 2f
        canvas.drawCircle(center, center, diameter / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorFor(id) })
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            typeface = Typeface.DEFAULT_BOLD
            textSize = diameter * 0.45f
            textAlign = Paint.Align.CENTER
        }
        val baseline = center - (text.fontMetrics.ascent + text.fontMetrics.descent) / 2f
        canvas.drawText(initials(name, id), center, baseline, text)
        return Icon.createWithAdaptiveBitmap(bitmap)
    }
}
