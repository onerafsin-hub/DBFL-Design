package com.example.studio.engine

import android.graphics.*
import com.example.core.model.*
import com.example.studio.canvas.TileDiffRecorder
import kotlin.math.*

object PixelToolsEngine {

    /**
     * Scanline flood fill with tolerance, gap closing check, sample-all-layers, and reference-layer boundary support.
     */
    fun floodFill(
        targetBitmap: Bitmap,
        boundaryBitmap: Bitmap,
        startX: Int,
        startY: Int,
        fillColor: Int,
        tolerance: Int,
        gapClosingPx: Int,
        selectionMask: Bitmap?,
        diffRecorder: TileDiffRecorder?
    ) {
        val w = targetBitmap.width
        val h = targetBitmap.height
        if (startX !in 0 until w || startY !in 0 until h) return
        if (selectionMask != null && Color.alpha(selectionMask.getPixel(startX, startY)) < 16) return

        diffRecorder?.markFullBitmapDirty()

        val boundaryPixels = IntArray(w * h)
        boundaryBitmap.getPixels(boundaryPixels, 0, w, 0, 0, w, h)
        val targetPixels = IntArray(w * h)
        targetBitmap.getPixels(targetPixels, 0, w, 0, 0, w, h)

        val seedColor = boundaryPixels[startY * w + startX]
        if (targetPixels[startY * w + startX] == fillColor && boundaryBitmap === targetBitmap) return

        val visited = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var sp = 0
        stack[sp++] = startY * w + startX

        val maxDistSq = tolerance * tolerance * 4

        fun matchesSeed(idx: Int): Boolean {
            val c = boundaryPixels[idx]
            val dr = Color.red(c) - Color.red(seedColor)
            val dg = Color.green(c) - Color.green(seedColor)
            val db = Color.blue(c) - Color.blue(seedColor)
            val da = Color.alpha(c) - Color.alpha(seedColor)
            return dr * dr + dg * dg + db * db + da * da <= maxDistSq
        }

        fun isGapBlocked(x: Int, y: Int): Boolean {
            if (gapClosingPx <= 0) return false
            val r = gapClosingPx.coerceAtMost(4)
            var hitA = false
            var hitB = false
            for (d in 1..r) {
                if (x - d >= 0 && !matchesSeed(y * w + (x - d))) hitA = true
                if (x + d < w && !matchesSeed(y * w + (x + d))) hitB = true
                if (hitA && hitB) return true
            }
            hitA = false; hitB = false
            for (d in 1..r) {
                if (y - d >= 0 && !matchesSeed((y - d) * w + x)) hitA = true
                if (y + d < h && !matchesSeed((y + d) * w + x)) hitB = true
                if (hitA && hitB) return true
            }
            return false
        }

        while (sp > 0) {
            val idx = stack[--sp]
            if (visited[idx]) continue
            val y = idx / w
            val x = idx % w
            if (selectionMask != null && Color.alpha(selectionMask.getPixel(x, y)) < 16) continue
            if (!matchesSeed(idx)) continue
            if (isGapBlocked(x, y)) continue

            var lx = x
            while (lx > 0 && !visited[y * w + lx - 1] && matchesSeed(y * w + lx - 1)) {
                lx--
            }
            var rx = x
            while (rx < w - 1 && !visited[y * w + rx + 1] && matchesSeed(y * w + rx + 1)) {
                rx++
            }

            var spanAbove = false
            var spanBelow = false
            for (cx in lx..rx) {
                val cIdx = y * w + cx
                if (selectionMask != null && Color.alpha(selectionMask.getPixel(cx, y)) < 16) {
                    spanAbove = false
                    spanBelow = false
                    continue
                }
                visited[cIdx] = true
                targetPixels[cIdx] = fillColor

                if (y > 0) {
                    val upIdx = (y - 1) * w + cx
                    val ok = !visited[upIdx] && matchesSeed(upIdx)
                    if (!spanAbove && ok) {
                        stack[sp++] = upIdx
                        spanAbove = true
                    } else if (spanAbove && !ok) {
                        spanAbove = false
                    }
                }
                if (y < h - 1) {
                    val downIdx = (y + 1) * w + cx
                    val ok = !visited[downIdx] && matchesSeed(downIdx)
                    if (!spanBelow && ok) {
                        stack[sp++] = downIdx
                        spanBelow = true
                    } else if (spanBelow && !ok) {
                        spanBelow = false
                    }
                }
            }
        }
        targetBitmap.setPixels(targetPixels, 0, w, 0, 0, w, h)
    }

    fun applyGradient(
        targetBitmap: Bitmap,
        type: GradientType,
        startX: Float, startY: Float,
        endX: Float, endY: Float,
        colorStart: Int,
        colorEnd: Int,
        selectionMask: Bitmap?,
        diffRecorder: TileDiffRecorder?
    ) {
        diffRecorder?.markFullBitmapDirty()
        val w = targetBitmap.width
        val h = targetBitmap.height
        val gradBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(gradBmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        when (type) {
            GradientType.LINEAR -> {
                p.shader = LinearGradient(startX, startY, endX, endY, colorStart, colorEnd, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            GradientType.RADIAL -> {
                val r = hypot(endX - startX, endY - startY).coerceAtLeast(1f)
                p.shader = RadialGradient(startX, startY, r, colorStart, colorEnd, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            GradientType.ANGULAR -> {
                p.shader = SweepGradient(startX, startY, intArrayOf(colorStart, colorEnd, colorStart), null)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            GradientType.DIAMOND -> {
                val radius = hypot(endX - startX, endY - startY).coerceAtLeast(1f)
                val pixels = IntArray(w * h)
                for (py in 0 until h) {
                    for (px in 0 until w) {
                        val d = (abs(px - startX) + abs(py - startY)) / radius
                        val t = d.coerceIn(0f, 1f)
                        pixels[py * w + px] = lerpColor(colorStart, colorEnd, t)
                    }
                }
                gradBmp.setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }

        if (selectionMask != null) {
            val mp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            c.drawBitmap(selectionMask, 0f, 0f, mp)
        }

        val targetCanvas = Canvas(targetBitmap)
        targetCanvas.drawBitmap(gradBmp, 0f, 0f, null)
        gradBmp.recycle()
    }

    fun buildShapeSelectionMask(
        width: Int,
        height: Int,
        existingMask: Bitmap?,
        combineMode: SelectionCombineMode,
        subTool: SelectionSubTool,
        points: List<PointF>,
        sampleSource: Bitmap?,
        tolerance: Int,
        featherPx: Int
    ): Bitmap {
        val newPart = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(newPart)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }

        when (subTool) {
            SelectionSubTool.RECTANGLE -> {
                if (points.size >= 2) {
                    val a = points.first()
                    val b = points.last()
                    c.drawRect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), p)
                }
            }
            SelectionSubTool.ELLIPSE -> {
                if (points.size >= 2) {
                    val a = points.first()
                    val b = points.last()
                    c.drawOval(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), p)
                }
            }
            SelectionSubTool.LASSO, SelectionSubTool.POLYGON -> {
                if (points.size >= 3) {
                    val path = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                        close()
                    }
                    c.drawPath(path, p)
                }
            }
            SelectionSubTool.MAGIC_WAND -> {
                if (points.isNotEmpty() && sampleSource != null) {
                    val pt = points.first()
                    floodFill(newPart, sampleSource, pt.x.toInt(), pt.y.toInt(), Color.WHITE, tolerance, 0, null, null)
                }
            }
            SelectionSubTool.COLOR_RANGE -> {
                if (points.isNotEmpty() && sampleSource != null) {
                    val sx = points.first().x.toInt().coerceIn(0, width - 1)
                    val sy = points.first().y.toInt().coerceIn(0, height - 1)
                    val seed = sampleSource.getPixel(sx, sy)
                    val srcPix = IntArray(width * height)
                    val outPix = IntArray(width * height)
                    sampleSource.getPixels(srcPix, 0, width, 0, 0, width, height)
                    val maxD = tolerance * tolerance * 4
                    for (i in srcPix.indices) {
                        val px = srcPix[i]
                        val dr = Color.red(px) - Color.red(seed)
                        val dg = Color.green(px) - Color.green(seed)
                        val db = Color.blue(px) - Color.blue(seed)
                        val da = Color.alpha(px) - Color.alpha(seed)
                        if (dr * dr + dg * dg + db * db + da * da <= maxD) {
                            outPix[i] = Color.WHITE
                        }
                    }
                    newPart.setPixels(outPix, 0, width, 0, 0, width, height)
                }
            }
        }

        val combined = if (existingMask == null || combineMode == SelectionCombineMode.REPLACE) {
            newPart
        } else {
            val out = existingMask.copy(Bitmap.Config.ARGB_8888, true)
            val oc = Canvas(out)
            val mp = Paint(Paint.ANTI_ALIAS_FLAG)
            mp.xfermode = when (combineMode) {
                SelectionCombineMode.ADD -> PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
                SelectionCombineMode.SUBTRACT -> PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                SelectionCombineMode.INTERSECT -> PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                SelectionCombineMode.REPLACE -> null
            }
            oc.drawBitmap(newPart, 0f, 0f, mp)
            newPart.recycle()
            out
        }

        if (featherPx > 0) {
            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                maskFilter = BlurMaskFilter(featherPx.toFloat(), BlurMaskFilter.Blur.NORMAL)
            }
            val feathered = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(feathered).drawBitmap(combined, 0f, 0f, blurPaint)
            combined.recycle()
            return feathered
        }
        return combined
    }

    fun invertSelectionMask(mask: Bitmap): Bitmap {
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = 255 - Color.alpha(pixels[i])
            pixels[i] = if (a > 0) Color.argb(a, 255, 255, 255) else Color.TRANSPARENT
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    fun applyLiquify(
        bitmap: Bitmap,
        mode: LiquifySubMode,
        cx: Float,
        cy: Float,
        dx: Float,
        dy: Float,
        radius: Float,
        strength: Float,
        diffRecorder: TileDiffRecorder?
    ) {
        val r = radius.toInt().coerceIn(8, 220)
        val x0 = (cx.toInt() - r).coerceAtLeast(0)
        val y0 = (cy.toInt() - r).coerceAtLeast(0)
        val x1 = (cx.toInt() + r).coerceAtMost(bitmap.width - 1)
        val y1 = (cy.toInt() + r).coerceAtMost(bitmap.height - 1)
        val bw = x1 - x0 + 1
        val bh = y1 - y0 + 1
        if (bw <= 2 || bh <= 2) return

        diffRecorder?.markDirtyRect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat())
        val src = IntArray(bw * bh)
        val dst = IntArray(bw * bh)
        bitmap.getPixels(src, 0, bw, x0, y0, bw, bh)

        val rSq = (r * r).toFloat()
        val str = strength.coerceIn(0.05f, 1f)

        for (py in 0 until bh) {
            for (px in 0 until bw) {
                val wx = (x0 + px).toFloat()
                val wy = (y0 + py).toFloat()
                val rx = wx - cx
                val ry = wy - cy
                val dSq = rx * rx + ry * ry
                val idx = py * bw + px
                if (dSq >= rSq) {
                    dst[idx] = src[idx]
                    continue
                }
                val dist = sqrt(dSq)
                val falloff = (1f - dist / r).pow(2)
                var sx = wx
                var sy = wy
                when (mode) {
                    LiquifySubMode.PUSH -> {
                        sx -= dx * falloff * str
                        sy -= dy * falloff * str
                    }
                    LiquifySubMode.TWIRL -> {
                        val angle = falloff * str * 0.65f
                        val c = cos(angle)
                        val s = sin(angle)
                        sx = cx + rx * c - ry * s
                        sy = cy + rx * s + ry * c
                    }
                    LiquifySubMode.BLOAT -> {
                        val factor = 1f - falloff * str * 0.35f
                        sx = cx + rx * factor
                        sy = cy + ry * factor
                    }
                    LiquifySubMode.PINCH -> {
                        val factor = 1f + falloff * str * 0.45f
                        sx = cx + rx * factor
                        sy = cy + ry * factor
                    }
                }
                val lx = (sx - x0).roundToInt().coerceIn(0, bw - 1)
                val ly = (sy - y0).roundToInt().coerceIn(0, bh - 1)
                dst[idx] = src[ly * bw + lx]
            }
        }
        bitmap.setPixels(dst, 0, bw, x0, y0, bw, bh)
    }

    fun applyTransformToBitmap(
        source: Bitmap,
        dest: Bitmap,
        matrix: Matrix,
        meshGridPoints: List<PointF>?,
        diffRecorder: TileDiffRecorder?
    ) {
        diffRecorder?.markFullBitmapDirty()
        val snap = source.copy(Bitmap.Config.ARGB_8888, false)
        val c = Canvas(dest)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (meshGridPoints != null && meshGridPoints.size == 16) {
            val verts = FloatArray(32)
            for (i in 0 until 16) {
                verts[i * 2] = meshGridPoints[i].x
                verts[i * 2 + 1] = meshGridPoints[i].y
            }
            c.drawBitmapMesh(snap, 3, 3, verts, 0, null, 0, p)
        } else {
            c.drawBitmap(snap, matrix, p)
        }
        snap.recycle()
    }

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val inv = 1f - t
        return Color.argb(
            (Color.alpha(a) * inv + Color.alpha(b) * t).toInt(),
            (Color.red(a) * inv + Color.red(b) * t).toInt(),
            (Color.green(a) * inv + Color.green(b) * t).toInt(),
            (Color.blue(a) * inv + Color.blue(b) * t).toInt()
        )
    }
}
