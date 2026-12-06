package com.example.quotexprosignal

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

object ChartPixelDetector {
    private val mainHandler = Handler(Looper.getMainLooper())

    suspend fun detectResultBox(activity: Activity?, webView: WebView?): PixelResultBox {
        if (activity == null || webView == null) return PixelResultBox()
        val bmp = captureWebViewBitmap(activity, webView) ?: return PixelResultBox()
        return withContext(Dispatchers.Default) {
            try {
                analyzeBitmap(bmp)
            } finally {
                try {
                    bmp.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun analyzeBitmap(bmp: Bitmap): PixelResultBox {
        val width = bmp.width
        val height = bmp.height
        val isPortrait = height >= width

        val yStart = (height * (if (isPortrait) 0.10f else 0.13f)).toInt().coerceIn(0, height - 1)
        val yEnd = (height * (if (isPortrait) 0.73f else 0.86f)).toInt().coerceIn(yStart + 1, height)
        val xStart = (width * 0.02f).toInt().coerceIn(0, width - 1)
        val xEnd = (width * (if (isPortrait) 0.96f else 0.76f)).toInt().coerceIn(xStart + 1, width)
        val minRun = maxOf(18, ((xEnd - xStart) * (if (isPortrait) 0.14f else 0.075f)).toInt())

        val pixels = IntArray(width * height)
        bmp.getPixels(pixels, 0, width, 0, 0, width, height)

        val redRows = ArrayList<Int>(40)
        val greenRows = ArrayList<Int>(40)

        for (y in yStart until yEnd) {
            val rowOff = y * width
            var rBest = 0
            var rRun = 0
            var rGap = 0
            var gBest = 0
            var gRun = 0
            var gGap = 0

            for (x in xStart until xEnd) {
                val c = pixels[rowOff + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)

                val isRed = (r in 190..255 && g in 50..135 && b in 40..125 && (r - g) >= 75 && (r - b) >= 85)
                val isGreen = (g in 135..245 && r in 0..95 && b in 40..150 && (g - r) >= 60 && (g - b) >= 20)
                val isLight = (r > 140 && g > 140 && b > 140)

                if (isRed) {
                    rRun++
                    rGap = 0
                    if (rRun > rBest) rBest = rRun
                } else if (rRun > 0 && rGap < 3 && isLight) {
                    rRun++
                    rGap++
                    if (rRun > rBest) rBest = rRun
                } else {
                    rRun = 0
                    rGap = 0
                }

                if (isGreen) {
                    gRun++
                    gGap = 0
                    if (gRun > gBest) gBest = gRun
                } else if (gRun > 0 && gGap < 3 && isLight) {
                    gRun++
                    gGap++
                    if (gRun > gBest) gBest = gRun
                } else {
                    gRun = 0
                    gGap = 0
                }
            }

            if (rBest >= minRun) redRows.add(y)
            if (gBest >= minRun) greenRows.add(y)
        }

        val redCluster = maxCluster(redRows)
        val greenCluster = maxCluster(greenRows)
        val minCluster = if (isPortrait) 8 else 6

        if (redCluster >= minCluster && redCluster >= greenCluster) {
            return PixelResultBox(true, "RED", redCluster)
        }
        if (greenCluster >= minCluster && greenCluster > redCluster) {
            return PixelResultBox(true, "GREEN", greenCluster)
        }
        return PixelResultBox()
    }

    private fun maxCluster(rows: List<Int>): Int {
        if (rows.isEmpty()) return 0
        var best = 0
        for (i in rows.indices) {
            val base = rows[i]
            var count = 0
            var j = i
            while (j < rows.size && rows[j] - base <= 45) {
                count++
                j++
            }
            if (count > best) best = count
        }
        return best
    }

    private suspend fun captureWebViewBitmap(activity: Activity, webView: WebView): Bitmap? =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    val width = webView.width
                    val height = webView.height
                    if (width < 80 || height < 120) {
                        if (cont.isActive) cont.resume(null)
                        return@post
                    }
                    val scale = 220f / width.toFloat()
                    val bmp = Bitmap.createBitmap(
                        220,
                        maxOf(120, (height * scale).toInt()),
                        Bitmap.Config.ARGB_8888
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val loc = IntArray(2)
                        webView.getLocationInWindow(loc)
                        val rect = Rect(loc[0], loc[1], loc[0] + width, loc[1] + height)
                        try {
                            PixelCopy.request(
                                activity.window,
                                rect,
                                bmp,
                                { code ->
                                    if (!cont.isActive) {
                                        bmp.recycle()
                                        return@request
                                    }
                                    if (code == PixelCopy.SUCCESS) {
                                        cont.resume(bmp)
                                    } else {
                                        bmp.recycle()
                                        cont.resume(null)
                                    }
                                },
                                mainHandler
                            )
                        } catch (_: Throwable) {
                            bmp.recycle()
                            if (cont.isActive) cont.resume(null)
                        }
                    } else {
                        val canvas = Canvas(bmp)
                        canvas.scale(scale, scale)
                        webView.draw(canvas)
                        if (cont.isActive) cont.resume(bmp)
                    }
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
}
