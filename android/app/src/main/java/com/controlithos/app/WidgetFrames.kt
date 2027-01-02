package com.controlithos.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.Typeface
import android.util.LruCache
import java.io.File

data class WidgetFrameSet(
    val frames: List<Bitmap>,
    val intervalMs: Int,
)

object WidgetFrames {
    private const val TARGET_FRAME_MS = 35
    private const val MIN_FRAMES = 12
    private const val MAX_FRAMES = 48

    private val cache = object : LruCache<String, WidgetFrameSet>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: WidgetFrameSet): Int =
            value.frames.sumOf { it.allocationByteCount }.coerceAtLeast(1)
    }

    @Synchronized
    fun frames(
        gifPath: String?,
        name: String,
        sizePx: Int,
        panelColor: Int,
        accentColor: Int,
    ): WidgetFrameSet {
        val initial = name.trim().take(1).uppercase().ifBlank { "M" }
        val key = "${gifPath.orEmpty()}|$sizePx|$panelColor|$accentColor|$initial"
        cache.get(key)?.let { return it }
        val decoded = decodeGif(gifPath, sizePx)
        val set = decoded ?: WidgetFrameSet(
            frames = listOf(initialFrame(initial, sizePx, panelColor, accentColor)),
            intervalMs = 1000,
        )
        cache.put(key, set)
        return set
    }

    private fun decodeGif(gifPath: String?, sizePx: Int): WidgetFrameSet? {
        if (gifPath.isNullOrBlank()) return null
        val file = File(gifPath)
        if (!file.exists() || file.length() == 0L) return null
        decodeMovie(file, sizePx)?.let { return it }
        return decodeStatic(file, sizePx)?.let { WidgetFrameSet(listOf(it), 1000) }
    }

    @Suppress("DEPRECATION")
    private fun decodeMovie(file: File, sizePx: Int): WidgetFrameSet? {
        return try {
            val movie = Movie.decodeFile(file.absolutePath) ?: return null
            val w = movie.width()
            val h = movie.height()
            if (w <= 0 || h <= 0) return null
            val duration = movie.duration().takeIf { it > 0 } ?: 800
            val count = ((duration + TARGET_FRAME_MS - 1) / TARGET_FRAME_MS)
                .coerceIn(MIN_FRAMES, MAX_FRAMES)
            val scale = maxOf(sizePx.toFloat() / w, sizePx.toFloat() / h)
            val dw = w * scale
            val dh = h * scale
            val dx = (sizePx - dw) / 2f
            val dy = (sizePx - dh) / 2f
            val frames = ArrayList<Bitmap>(count)
            for (i in 0 until count) {
                movie.setTime((duration.toLong() * i / count).toInt())
                val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                canvas.translate(dx, dy)
                canvas.scale(scale, scale)
                movie.draw(canvas, 0f, 0f)
                frames += bmp
            }
            val interval = (duration / count).coerceAtLeast(25)
            WidgetFrameSet(frames, interval)
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeStatic(file: File, sizePx: Int): Bitmap? {
        return try {
            val source = ImageDecoder.createSource(file)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
            }
            val side = minOf(decoded.width, decoded.height)
            val cropped = Bitmap.createBitmap(
                decoded,
                (decoded.width - side) / 2,
                (decoded.height - side) / 2,
                side,
                side,
            )
            val result = if (side == sizePx) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true)
            }
            if (result !== cropped) cropped.recycle()
            if (result !== decoded && decoded !== cropped) decoded.recycle()
            result
        } catch (_: Throwable) {
            null
        }
    }

    private fun initialFrame(initial: String, sizePx: Int, panelColor: Int, accentColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = panelColor
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)
        paint.color = accentColor
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = sizePx * 0.46f
        paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val y = sizePx / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(initial, sizePx / 2f, y, paint)
        return bmp
    }
}
