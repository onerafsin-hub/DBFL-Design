package com.example.studio.canvas

import android.graphics.*
import com.example.core.model.*
import kotlin.math.*
import kotlin.random.Random

data class StylusPoint(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val tilt: Float,
    val orientation: Float,
    val timestampMs: Long
)

data class QuickShapeResult(
    val type: QuickShapeType,
    val start: PointF,
    val end: PointF,
    val center: PointF,
    val radiusX: Float,
    val radiusY: Float,
    val rotationDeg: Float,
    val polygonPoints: List<PointF> = emptyList()
)

class StrokeStabilizer {
    private var lastFilteredX = 0f
    private var lastFilteredY = 0f
    private var lastPressure = 0.5f
    private var stringAnchorX = 0f
    private var stringAnchorY = 0f
    private var initialized = false

    fun reset() {
        initialized = false
    }

    fun filter(point: StylusPoint, brush: BrushPreset): StylusPoint {
        if (!initialized) {
            lastFilteredX = point.x
            lastFilteredY = point.y
            lastPressure = point.pressure
            stringAnchorX = point.x
            stringAnchorY = point.y
            initialized = true
            return point
        }

        if (brush.stringMode) {
            val dx = point.x - stringAnchorX
            val dy = point.y - stringAnchorY
            val dist = hypot(dx, dy)
            val len = brush.stringLengthPx.coerceAtLeast(8f)
            if (dist > len) {
                val pull = (dist - len) / dist
                stringAnchorX += dx * pull
                stringAnchorY += dy * pull
            }
            val pSmooth = lastPressure * 0.35f + point.pressure * 0.65f
            lastPressure = pSmooth
            return point.copy(x = stringAnchorX, y = stringAnchorY, pressure = pSmooth)
        }

        val stabFactor = (brush.stabilizer / 100f).coerceIn(0f, 0.94f)
        val slFactor = brush.streamLine.coerceIn(0f, 0.9f) * 0.65f
        val smooth = max(stabFactor, slFactor)
        val alpha = (1f - smooth * 0.85f).coerceIn(0.08f, 1f)
        val nx = lastFilteredX + (point.x - lastFilteredX) * alpha
        val ny = lastFilteredY + (point.y - lastFilteredY) * alpha
        val np = lastPressure + (point.pressure - lastPressure) * max(0.25f, alpha)
        lastFilteredX = nx
        lastFilteredY = ny
        lastPressure = np
        return point.copy(x = nx, y = ny, pressure = np)
    }
}

object QuickShapeDetector {
    fun detect(rawPoints: List<StylusPoint>): QuickShapeResult? {
        if (rawPoints.size < 6) return null
        val first = rawPoints.first()
        val last = rawPoints.last()
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var totalPathLen = 0f
        for (i in rawPoints.indices) {
            val p = rawPoints[i]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
            if (i > 0) {
                totalPathLen += hypot(p.x - rawPoints[i - 1].x, p.y - rawPoints[i - 1].y)
            }
        }
        val bboxW = (maxX - minX).coerceAtLeast(1f)
        val bboxH = (maxY - minY).coerceAtLeast(1f)
        val diag = hypot(bboxW, bboxH)
        if (totalPathLen < 24f) return null

        val directDist = hypot(last.x - first.x, last.y - first.y)
        // Check straight line: total path length is close to direct endpoint distance
        if (directDist > 20f && totalPathLen / directDist < 1.14f) {
            val maxDeviation = rawPoints.maxOf { pt ->
                pointToSegmentDist(pt.x, pt.y, first.x, first.y, last.x, last.y)
            }
            if (maxDeviation < max(16f, directDist * 0.08f)) {
                return QuickShapeResult(
                    type = QuickShapeType.LINE,
                    start = PointF(first.x, first.y),
                    end = PointF(last.x, last.y),
                    center = PointF((first.x + last.x) * 0.5f, (first.y + last.y) * 0.5f),
                    radiusX = directDist * 0.5f,
                    radiusY = 0f,
                    rotationDeg = Math.toDegrees(atan2((last.y - first.y).toDouble(), (last.x - first.x).toDouble())).toFloat()
                )
            }
        }

        // Closed shape detection
        val closedDist = hypot(last.x - first.x, last.y - first.y)
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val rx = bboxW * 0.5f
        val ry = bboxH * 0.5f

        if (closedDist < diag * 0.28f && bboxW > 20f && bboxH > 20f) {
            // Check Ellipse / Circle fit
            val radialErrors = rawPoints.map { pt ->
                val nx = (pt.x - cx) / rx
                val ny = (pt.y - cy) / ry
                abs(hypot(nx, ny) - 1f)
            }
            val meanRadialErr = radialErrors.average().toFloat()

            // Check Rectangle fit (distance to bounding box edges)
            val rectErrors = rawPoints.map { pt ->
                val dx = min(abs(pt.x - minX), abs(pt.x - maxX))
                val dy = min(abs(pt.y - minY), abs(pt.y - maxY))
                min(dx, dy) / max(rx, ry)
            }
            val meanRectErr = rectErrors.average().toFloat()

            if (meanRectErr < meanRadialErr * 0.85f && meanRectErr < 0.14f) {
                val rectPts = listOf(
                    PointF(minX, minY),
                    PointF(maxX, minY),
                    PointF(maxX, maxY),
                    PointF(minX, maxY)
                )
                return QuickShapeResult(
                    type = QuickShapeType.RECTANGLE,
                    start = PointF(minX, minY),
                    end = PointF(maxX, maxY),
                    center = PointF(cx, cy),
                    radiusX = rx,
                    radiusY = ry,
                    rotationDeg = 0f,
                    polygonPoints = rectPts
                )
            }

            if (meanRadialErr < 0.22f) {
                val aspect = min(rx, ry) / max(rx, ry)
                if (aspect > 0.84f) {
                    val avgR = (rx + ry) * 0.5f
                    return QuickShapeResult(
                        type = QuickShapeType.CIRCLE,
                        start = PointF(cx - avgR, cy - avgR),
                        end = PointF(cx + avgR, cy + avgR),
                        center = PointF(cx, cy),
                        radiusX = avgR,
                        radiusY = avgR,
                        rotationDeg = 0f
                    )
                }
                return QuickShapeResult(
                    type = QuickShapeType.ELLIPSE,
                    start = PointF(minX, minY),
                    end = PointF(maxX, maxY),
                    center = PointF(cx, cy),
                    radiusX = rx,
                    radiusY = ry,
                    rotationDeg = 0f
                )
            }

            // Fallback to Polygon (triangle/pentagon)
            val vertices = simplifyRdp(rawPoints.map { PointF(it.x, it.y) }, diag * 0.06f)
            if (vertices.size in 3..8) {
                return QuickShapeResult(
                    type = QuickShapeType.POLYGON,
                    start = PointF(minX, minY),
                    end = PointF(maxX, maxY),
                    center = PointF(cx, cy),
                    radiusX = rx,
                    radiusY = ry,
                    rotationDeg = 0f,
                    polygonPoints = vertices
                )
            }
        }
        return null
    }

    private fun pointToSegmentDist(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 0.0001f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    private fun simplifyRdp(points: List<PointF>, epsilon: Float): List<PointF> {
        if (points.size < 3) return points
        var maxDist = 0f
        var index = 0
        val first = points.first()
        val last = points.last()
        for (i in 1 until points.size - 1) {
            val d = pointToSegmentDist(points[i].x, points[i].y, first.x, first.y, last.x, last.y)
            if (d > maxDist) {
                index = i
                maxDist = d
            }
        }
        return if (maxDist > epsilon) {
            val left = simplifyRdp(points.subList(0, index + 1), epsilon)
            val right = simplifyRdp(points.subList(index, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(first, last)
        }
    }
}

class BrushEngine {
    private val textureShaderCache = HashMap<BrushTextureType, BitmapShader>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

    private fun getTextureShader(type: BrushTextureType): BitmapShader? {
        if (type == BrushTextureType.NONE) return null
        return textureShaderCache.getOrPut(type) {
            val size = 64
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val rng = Random(type.ordinal * 9973 + 17)
            val pixels = IntArray(size * size)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val alpha = when (type) {
                        BrushTextureType.PAPER_GRAIN -> (135 + rng.nextInt(120)).coerceIn(0, 255)
                        BrushTextureType.CHARCOAL_GRAIN -> if (rng.nextFloat() < 0.32f) rng.nextInt(90) else (170 + rng.nextInt(85))
                        BrushTextureType.CANVAS_WEAVE -> {
                            val weave = (sin(x * 0.55) * cos(y * 0.55) * 60 + 195).toInt()
                            weave.coerceIn(70, 255)
                        }
                        BrushTextureType.STIPPLE -> if (rng.nextFloat() < 0.55f) 255 else 30
                        BrushTextureType.WATER_BLOOM -> {
                            val d = hypot((x - 32f), (y - 32f)) / 32f
                            (180 + (d * 55).toInt() + rng.nextInt(25)).coerceIn(90, 255)
                        }
                        BrushTextureType.NONE -> 255
                    }
                    pixels[y * size + x] = Color.argb(alpha, 255, 255, 255)
                }
            }
            bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    fun drawStrokeSegment(
        targetBitmap: Bitmap,
        from: StylusPoint,
        to: StylusPoint,
        brush: BrushPreset,
        colorArgb: Int,
        isEraser: Boolean,
        isSmudge: Boolean,
        isBlur: Boolean,
        alphaLock: Boolean,
        selectionMask: Bitmap?,
        symmetryMode: SymmetryMode,
        radialSlices: Int = 6,
        diffRecorder: TileDiffRecorder?
    ) {
        val canvasW = targetBitmap.width.toFloat()
        val canvasH = targetBitmap.height.toFloat()
        val symTransforms = buildSymmetryTransforms(symmetryMode, canvasW * 0.5f, canvasH * 0.5f, radialSlices)

        if (isSmudge) {
            for (transform in symTransforms) {
                val p1 = transformPoint(from.x, from.y, transform)
                val p2 = transformPoint(to.x, to.y, transform)
                applySmudgeSegment(targetBitmap, p1.x, p1.y, p2.x, p2.y, brush.size, brush.opacity, diffRecorder)
            }
            return
        }

        if (isBlur) {
            for (transform in symTransforms) {
                val p1 = transformPoint(from.x, from.y, transform)
                val p2 = transformPoint(to.x, to.y, transform)
                applyBlurSegment(targetBitmap, p1.x, p1.y, p2.x, p2.y, brush.size, brush.opacity, diffRecorder)
            }
            return
        }

        val canvas = Canvas(targetBitmap)
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dist = hypot(dx, dy)
        val stepSize = max(1.5f, brush.size * brush.spacing.coerceAtLeast(0.03f))
        val steps = max(1, ceil(dist / stepSize).toInt())

        val pad = brush.size * (1.5f + brush.scatter) + 8f
        for (transform in symTransforms) {
            val tp1 = transformPoint(from.x, from.y, transform)
            val tp2 = transformPoint(to.x, to.y, transform)
            diffRecorder?.markDirtyRect(
                min(tp1.x, tp2.x) - pad,
                min(tp1.y, tp2.y) - pad,
                max(tp1.x, tp2.x) + pad,
                max(tp1.y, tp2.y) + pad
            )
        }

        val rng = Random(to.timestampMs xor from.x.toBits().toLong())
        for (i in 0..steps) {
            val t = if (steps == 0) 1f else i.toFloat() / steps
            val px = from.x + dx * t
            val py = from.y + dy * t
            val pressure = (from.pressure + (to.pressure - from.pressure) * t).coerceIn(0.05f, 1f)
            val tilt = from.tilt + (to.tilt - from.tilt) * t
            val orient = from.orientation + (to.orientation - from.orientation) * t

            val dynSize = (brush.size * ((1f - brush.pressureToSize) + brush.pressureToSize * pressure)).coerceAtLeast(1f)
            val dynAlpha = (brush.opacity * brush.flow * ((1f - brush.pressureToOpacity) + brush.pressureToOpacity * pressure)).coerceIn(0.01f, 1f)

            val scatterOffset = if (brush.scatter > 0f) brush.size * brush.scatter else 0f
            val sx = px + if (scatterOffset > 0f) (rng.nextFloat() * 2f - 1f) * scatterOffset else 0f
            val sy = py + if (scatterOffset > 0f) (rng.nextFloat() * 2f - 1f) * scatterOffset else 0f

            val jitterColor = if (!isEraser && brush.colorJitter > 0f) {
                applyColorJitter(colorArgb, brush.colorJitter, rng)
            } else colorArgb

            for (transform in symTransforms) {
                val tp = transformPoint(sx, sy, transform)
                if (selectionMask != null && !isPointSelected(selectionMask, tp.x.toInt(), tp.y.toInt())) {
                    continue
                }
                stampDab(
                    canvas = canvas,
                    x = tp.x,
                    y = tp.y,
                    radius = dynSize * 0.5f,
                    alpha = dynAlpha,
                    tilt = tilt,
                    orientationRad = orient,
                    brush = brush,
                    colorArgb = jitterColor,
                    isEraser = isEraser,
                    alphaLock = alphaLock,
                    rng = rng
                )
            }
        }
    }

    private fun stampDab(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        alpha: Float,
        tilt: Float,
        orientationRad: Float,
        brush: BrushPreset,
        colorArgb: Int,
        isEraser: Boolean,
        alphaLock: Boolean,
        rng: Random
    ) {
        paint.reset()
        paint.isAntiAlias = true
        paint.isDither = true

        val baseAlpha = (alpha * 255).toInt().coerceIn(1, 255)
        if (isEraser) {
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            paint.color = Color.argb(baseAlpha, 0, 0, 0)
        } else {
            paint.xfermode = if (alphaLock) PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) else null
            paint.color = Color.argb(
                baseAlpha,
                Color.red(colorArgb),
                Color.green(colorArgb),
                Color.blue(colorArgb)
            )
        }

        if (!isEraser && brush.hardness < 0.92f) {
            val innerStop = brush.hardness.coerceIn(0.02f, 0.9f)
            val cOpaque = Color.argb(baseAlpha, Color.red(colorArgb), Color.green(colorArgb), Color.blue(colorArgb))
            val cTrans = Color.argb(0, Color.red(colorArgb), Color.green(colorArgb), Color.blue(colorArgb))
            paint.shader = RadialGradient(
                x, y, radius.coerceAtLeast(1f),
                intArrayOf(cOpaque, cOpaque, cTrans),
                floatArrayOf(0f, innerStop, 1f),
                Shader.TileMode.CLAMP
            )
        } else if (!isEraser && brush.texture != BrushTextureType.NONE) {
            val tex = getTextureShader(brush.texture)
            if (tex != null) {
                paint.shader = ComposeShader(
                    LinearGradient(x - radius, y - radius, x + radius, y + radius, paint.color, paint.color, Shader.TileMode.CLAMP),
                    tex,
                    PorterDuff.Mode.MULTIPLY
                )
            }
        }

        canvas.save()
        val angleDeg = (if (brush.tiltToDirection) Math.toDegrees(orientationRad.toDouble()).toFloat() else 0f) +
            if (brush.angleJitter > 0f) (rng.nextFloat() * 2f - 1f) * 180f * brush.angleJitter else 0f
        canvas.rotate(angleDeg, x, y)
        val tiltSquash = 1f + (tilt / 1.57f).coerceIn(0f, 1f) * brush.tiltToShape * 1.4f
        canvas.scale(tiltSquash, 1f / sqrt(tiltSquash), x, y)

        when (brush.nibShape) {
            BrushNibShape.CIRCLE -> canvas.drawCircle(x, y, radius, paint)
            BrushNibShape.ELLIPSE -> canvas.drawOval(x - radius * 1.3f, y - radius * 0.55f, x + radius * 1.3f, y + radius * 0.55f, paint)
            BrushNibShape.CHISEL -> {
                canvas.rotate(30f, x, y)
                canvas.drawRect(x - radius * 1.15f, y - radius * 0.35f, x + radius * 1.15f, y + radius * 0.35f, paint)
            }
            BrushNibShape.SQUARE -> canvas.drawRect(x - radius, y - radius, x + radius, y + radius, paint)
            BrushNibShape.BRISTLE -> {
                val sub = 5
                val rSub = (radius * 0.38f).coerceAtLeast(1f)
                for (b in 0 until sub) {
                    val ox = (rng.nextFloat() * 2f - 1f) * radius * 0.65f
                    val oy = (rng.nextFloat() * 2f - 1f) * radius * 0.65f
                    canvas.drawCircle(x + ox, y + oy, rSub, paint)
                }
            }
            BrushNibShape.STAR -> {
                val path = Path()
                for (k in 0 until 10) {
                    val r = if (k % 2 == 0) radius else radius * 0.45f
                    val a = k * PI / 5.0
                    val sx = x + (r * cos(a)).toFloat()
                    val sy = y + (r * sin(a)).toFloat()
                    if (k == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                }
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        canvas.restore()
    }

    fun drawQuickShape(
        targetBitmap: Bitmap,
        shape: QuickShapeResult,
        brush: BrushPreset,
        colorArgb: Int,
        alphaLock: Boolean,
        diffRecorder: TileDiffRecorder?
    ) {
        val pts = when (shape.type) {
            QuickShapeType.LINE -> listOf(shape.start, shape.end)
            QuickShapeType.RECTANGLE -> shape.polygonPoints + shape.polygonPoints.first()
            QuickShapeType.POLYGON -> shape.polygonPoints + shape.polygonPoints.first()
            QuickShapeType.CIRCLE, QuickShapeType.ELLIPSE -> {
                val segs = 72
                (0..segs).map { idx ->
                    val a = 2.0 * PI * idx / segs
                    PointF(
                        shape.center.x + (shape.radiusX * cos(a)).toFloat(),
                        shape.center.y + (shape.radiusY * sin(a)).toFloat()
                    )
                }
            }
            QuickShapeType.NONE -> emptyList()
        }
        if (pts.size < 2) return
        val now = System.currentTimeMillis()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            drawStrokeSegment(
                targetBitmap = targetBitmap,
                from = StylusPoint(a.x, a.y, 0.75f, 0f, 0f, now),
                to = StylusPoint(b.x, b.y, 0.75f, 0f, 0f, now),
                brush = brush,
                colorArgb = colorArgb,
                isEraser = false,
                isSmudge = false,
                isBlur = false,
                alphaLock = alphaLock,
                selectionMask = null,
                symmetryMode = SymmetryMode.NONE,
                diffRecorder = diffRecorder
            )
        }
    }

    private fun applySmudgeSegment(
        bmp: Bitmap,
        x1: Float, y1: Float, x2: Float, y2: Float,
        brushSize: Float,
        strength: Float,
        diffRecorder: TileDiffRecorder?
    ) {
        val r = (brushSize * 0.5f).toInt().coerceIn(4, 48)
        diffRecorder?.markDirtyRect(min(x1, x2) - r, min(y1, y2) - r, max(x1, x2) + r, max(y1, y2) + r)
        val dist = hypot(x2 - x1, y2 - y1)
        val steps = max(1, (dist / max(2f, r * 0.35f)).toInt())
        val pull = (strength * 0.55f).coerceIn(0.1f, 0.75f)
        val diam = r * 2 + 1
        val srcBuf = IntArray(diam * diam)
        val dstBuf = IntArray(diam * diam)

        for (s in 1..steps) {
            val t0 = (s - 1).toFloat() / steps
            val t1 = s.toFloat() / steps
            val sx = (x1 + (x2 - x1) * t0).toInt() - r
            val sy = (y1 + (y2 - y1) * t0).toInt() - r
            val dx = (x1 + (x2 - x1) * t1).toInt() - r
            val dy = (y1 + (y2 - y1) * t1).toInt() - r
            if (sx < 0 || sy < 0 || dx < 0 || dy < 0 ||
                sx + diam > bmp.width || sy + diam > bmp.height ||
                dx + diam > bmp.width || dy + diam > bmp.height
            ) continue
            bmp.getPixels(srcBuf, 0, diam, sx, sy, diam, diam)
            bmp.getPixels(dstBuf, 0, diam, dx, dy, diam, diam)
            for (py in 0 until diam) {
                for (px in 0 until diam) {
                    val distN = hypot((px - r).toFloat(), (py - r).toFloat()) / r
                    if (distN <= 1f) {
                        val w = pull * (1f - distN)
                        val idx = py * diam + px
                        dstBuf[idx] = lerpArgb(dstBuf[idx], srcBuf[idx], w)
                    }
                }
            }
            bmp.setPixels(dstBuf, 0, diam, dx, dy, diam, diam)
        }
    }

    private fun applyBlurSegment(
        bmp: Bitmap,
        x1: Float, y1: Float, x2: Float, y2: Float,
        brushSize: Float,
        strength: Float,
        diffRecorder: TileDiffRecorder?
    ) {
        val r = (brushSize * 0.45f).toInt().coerceIn(4, 36)
        diffRecorder?.markDirtyRect(min(x1, x2) - r, min(y1, y2) - r, max(x1, x2) + r, max(y1, y2) + r)
        val cx = x2.toInt().coerceIn(r + 1, (bmp.width - r - 2).coerceAtLeast(r + 1))
        val cy = y2.toInt().coerceIn(r + 1, (bmp.height - r - 2).coerceAtLeast(r + 1))
        val diam = r * 2 + 1
        if (cx - r - 1 < 0 || cy - r - 1 < 0 || cx + r + 1 >= bmp.width || cy + r + 1 >= bmp.height) return
        val buf = IntArray(diam * diam)
        val out = IntArray(diam * diam)
        bmp.getPixels(buf, 0, diam, cx - r, cy - r, diam, diam)
        val blend = strength.coerceIn(0.15f, 0.85f)
        for (py in 1 until diam - 1) {
            for (px in 1 until diam - 1) {
                val distN = hypot((px - r).toFloat(), (py - r).toFloat()) / r
                val idx = py * diam + px
                if (distN <= 1f) {
                    val n0 = buf[idx]
                    val n1 = buf[idx - 1]
                    val n2 = buf[idx + 1]
                    val n3 = buf[idx - diam]
                    val n4 = buf[idx + diam]
                    val avg = Color.argb(
                        (Color.alpha(n0) + Color.alpha(n1) + Color.alpha(n2) + Color.alpha(n3) + Color.alpha(n4)) / 5,
                        (Color.red(n0) + Color.red(n1) + Color.red(n2) + Color.red(n3) + Color.red(n4)) / 5,
                        (Color.green(n0) + Color.green(n1) + Color.green(n2) + Color.green(n3) + Color.green(n4)) / 5,
                        (Color.blue(n0) + Color.blue(n1) + Color.blue(n2) + Color.blue(n3) + Color.blue(n4)) / 5
                    )
                    out[idx] = lerpArgb(n0, avg, blend * (1f - distN))
                } else {
                    out[idx] = buf[idx]
                }
            }
        }
        bmp.setPixels(out, 0, diam, cx - r, cy - r, diam, diam)
    }

    private fun lerpArgb(a: Int, b: Int, t: Float): Int {
        val inv = 1f - t
        return Color.argb(
            (Color.alpha(a) * inv + Color.alpha(b) * t).toInt().coerceIn(0, 255),
            (Color.red(a) * inv + Color.red(b) * t).toInt().coerceIn(0, 255),
            (Color.green(a) * inv + Color.green(b) * t).toInt().coerceIn(0, 255),
            (Color.blue(a) * inv + Color.blue(b) * t).toInt().coerceIn(0, 255)
        )
    }

    private fun applyColorJitter(color: Int, jitter: Float, rng: Random): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + (rng.nextFloat() * 2f - 1f) * 35f * jitter + 360f) % 360f
        hsv[1] = (hsv[1] + (rng.nextFloat() * 2f - 1f) * 0.25f * jitter).coerceIn(0f, 1f)
        hsv[2] = (hsv[2] + (rng.nextFloat() * 2f - 1f) * 0.25f * jitter).coerceIn(0f, 1f)
        return Color.HSVToColor(Color.alpha(color), hsv)
    }

    private fun isPointSelected(mask: Bitmap, x: Int, y: Int): Boolean {
        if (x !in 0 until mask.width || y !in 0 until mask.height) return false
        return Color.alpha(mask.getPixel(x, y)) > 16
    }

    private fun buildSymmetryTransforms(mode: SymmetryMode, cx: Float, cy: Float, slices: Int): List<Matrix> {
        val list = mutableListOf<Matrix>()
        list.add(Matrix())
        when (mode) {
            SymmetryMode.NONE -> {}
            SymmetryMode.VERTICAL -> {
                list.add(Matrix().apply { setScale(-1f, 1f, cx, cy) })
            }
            SymmetryMode.HORIZONTAL -> {
                list.add(Matrix().apply { setScale(1f, -1f, cx, cy) })
            }
            SymmetryMode.QUADRANT -> {
                list.add(Matrix().apply { setScale(-1f, 1f, cx, cy) })
                list.add(Matrix().apply { setScale(1f, -1f, cx, cy) })
                list.add(Matrix().apply { setScale(-1f, -1f, cx, cy) })
            }
            SymmetryMode.OCTANT -> {
                for (i in 1 until 8) {
                    list.add(Matrix().apply { setRotate(i * 45f, cx, cy) })
                }
            }
            SymmetryMode.RADIAL -> {
                val n = slices.coerceIn(3, 16)
                for (i in 1 until n) {
                    list.add(Matrix().apply { setRotate(i * (360f / n), cx, cy) })
                }
            }
            SymmetryMode.KALEIDOSCOPE -> {
                val n = slices.coerceIn(4, 16)
                for (i in 0 until n) {
                    if (i > 0) list.add(Matrix().apply { setRotate(i * (360f / n), cx, cy) })
                    list.add(Matrix().apply {
                        setScale(-1f, 1f, cx, cy)
                        postRotate(i * (360f / n), cx, cy)
                    })
                }
            }
        }
        return list
    }

    private fun transformPoint(x: Float, y: Float, matrix: Matrix): PointF {
        val pts = floatArrayOf(x, y)
        matrix.mapPoints(pts)
        return PointF(pts[0], pts[1])
    }
}
