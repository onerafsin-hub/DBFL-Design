package com.example.studio.canvas

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewConfiguration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.graphics.lowlatency.BufferInfo
import androidx.graphics.lowlatency.GLFrontBufferedRenderer
import androidx.graphics.opengl.egl.EGLManager
import androidx.input.motionprediction.MotionEventPredictor
import com.example.core.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

data class FrontStrokeSegment(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val radius: Float,
    val colorArgb: Int
)

data class ViewportTransform(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationDeg: Float = 0f,
    val mirrorX: Boolean = false
)

data class HoverCursorState(
    val visible: Boolean = false,
    val screenX: Float = 0f,
    val screenY: Float = 0f,
    val tilt: Float = 0f,
    val orientation: Float = 0f
)

/**
 * OpenGL ES 2.0 renderer using androidx.graphics.lowlatency.GLFrontBufferedRenderer
 * for ultra-low-latency S Pen ink rendering paired with MotionEventPredictor.
 */
class DbdflGlCanvasSurfaceView(context: Context) : SurfaceView(context) {

    @Volatile
    var compositeBitmap: Bitmap? = null
        set(value) {
            field = value
            textureDirty = true
        }

    @Volatile
    private var textureDirty = true

    @Volatile
    var viewport = ViewportTransform()

    @Volatile
    var activeBrushSizePx = 24f

    @Volatile
    var activeBrushColorArgb = 0xFF111827.toInt()

    @Volatile
    var activeTool = ToolType.BRUSH

    @Volatile
    var fingerDrawingEnabled = false

    @Volatile
    var pressureEvaluator: (Float) -> Float = { it }

    var onStrokeStart: ((StylusPoint, Boolean) -> Unit)? = null
    var onStrokeMove: ((StylusPoint, Boolean) -> Unit)? = null
    var onStrokeEnd: ((Boolean) -> Unit)? = null
    var onStrokeCancel: (() -> Unit)? = null
    var onHoverChange: ((HoverCursorState) -> Unit)? = null
    var onStylusLongPress: ((Float, Float) -> Unit)? = null
    var onMultiFingerTap: ((Int) -> Unit)? = null
    var onViewportChanged: ((ViewportTransform) -> Unit)? = null
    var onSideButtonActive: ((Boolean) -> Unit)? = null
    var onSurfaceMeasured: ((Int, Int) -> Unit)? = null

    private var frontBufferedRenderer: GLFrontBufferedRenderer<FrontStrokeSegment>? = null
    private var motionPredictor: MotionEventPredictor? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastStylusActiveMs = 0L
    private var isStylusDown = false
    private var isFingerDrawingDown = false
    private var sideButtonHeld = false

    // Long press detection for Radial Quick Menu
    private var longPressDownX = 0f
    private var longPressDownY = 0f
    private var longPressTriggered = false
    private val longPressTimeoutMs = 520L
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat() * 1.5f
    private val longPressRunnable = Runnable {
        if (isStylusDown) {
            longPressTriggered = true
            onStrokeCancel?.invoke()
            frontBufferedRenderer?.cancel()
            isStylusDown = false
            onStylusLongPress?.invoke(longPressDownX, longPressDownY)
        }
    }

    // Two-finger pan/zoom/rotate and multi-finger tap detection
    private var multiTouchActive = false
    private var maxPointerCountInGesture = 0
    private var gestureDownTimeMs = 0L
    private var prevMidX = 0f
    private var prevMidY = 0f
    private var prevDist = 0f
    private var prevAngle = 0f
    private var gestureMoved = false

    // Last canvas point for front-buffer stroke line segments
    private var lastCanvasX = 0f
    private var lastCanvasY = 0f

    // GL state (only accessed on GL thread inside callbacks)
    private var texProgram = 0
    private var lineProgram = 0
    private var canvasTextureId = 0
    private var quadBuffer: FloatBuffer? = null
    private var glInitialized = false

    private val glCallback = object : GLFrontBufferedRenderer.Callback<FrontStrokeSegment> {
        override fun onDrawFrontBufferedLayer(
            eglManager: EGLManager,
            width: Int,
            height: Int,
            bufferInfo: BufferInfo,
            transform: FloatArray,
            param: FrontStrokeSegment
        ) {
            ensureGlReady()
            GLES20.glViewport(0, 0, width, height)
            drawStrokeSegmentGl(bufferInfo, transform, param)
        }

        override fun onDrawMultiBufferedLayer(
            eglManager: EGLManager,
            width: Int,
            height: Int,
            bufferInfo: BufferInfo,
            transform: FloatArray,
            params: Collection<FrontStrokeSegment>
        ) {
            ensureGlReady()
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0.08f, 0.09f, 0.12f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            drawCompositeQuadGl(bufferInfo, transform)
            for (seg in params) {
                drawStrokeSegmentGl(bufferInfo, transform, seg)
            }
        }
    }

    init {
        motionPredictor = MotionEventPredictor.newInstance(this)
        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                frontBufferedRenderer = GLFrontBufferedRenderer(this@DbdflGlCanvasSurfaceView, glCallback)
                requestCommitRedraw()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                onSurfaceMeasured?.invoke(width, height)
                requestCommitRedraw()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                frontBufferedRenderer?.release(true)
                frontBufferedRenderer = null
                glInitialized = false
            }
        })
    }

    fun requestCommitRedraw() {
        textureDirty = true
        frontBufferedRenderer?.commit()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        ) {
            lastStylusActiveMs = System.currentTimeMillis()
            val sideDown = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
            if (sideDown != sideButtonHeld) {
                sideButtonHeld = sideDown
                onSideButtonActive?.invoke(sideDown)
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    onHoverChange?.invoke(
                        HoverCursorState(
                            visible = true,
                            screenX = event.x,
                            screenY = event.y,
                            tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION)
                        )
                    )
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    onHoverChange?.invoke(HoverCursorState(visible = false))
                }
            }
            return true
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(0)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val isEraserNib = toolType == MotionEvent.TOOL_TYPE_ERASER
        val now = System.currentTimeMillis()

        // Side button state check
        val sideDown = isStylus && (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        if (sideDown != sideButtonHeld) {
            sideButtonHeld = sideDown
            onSideButtonActive?.invoke(sideDown)
        }

        // Palm rejection: ignore finger contacts if stylus is active/recent and finger drawing is off
        if (!isStylus && event.pointerCount == 1 && !fingerDrawingEnabled && activeTool != ToolType.HAND) {
            if (now - lastStylusActiveMs < 600L || isStylusDown) {
                return true
            }
        }

        if (isStylus) {
            lastStylusActiveMs = now
            motionPredictor?.record(event)
            return handleStylusTouch(event, isEraserNib)
        }

        // Multi-touch finger gestures (pan, zoom, rotate, 2/3/4-finger tap)
        return handleFingerInput(event)
    }

    private fun handleStylusTouch(event: MotionEvent, isEraserNib: Boolean): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(event)
                onHoverChange?.invoke(HoverCursorState(visible = false))
                isStylusDown = true
                longPressTriggered = false
                longPressDownX = event.x
                longPressDownY = event.y
                mainHandler.removeCallbacks(longPressRunnable)
                mainHandler.postDelayed(longPressRunnable, longPressTimeoutMs)

                val pt = extractStylusPoint(event, -1)
                lastCanvasX = pt.x
                lastCanvasY = pt.y
                onStrokeStart?.invoke(pt, isEraserNib)
                if (shouldUseFrontBufferInk()) {
                    frontBufferedRenderer?.renderFrontBufferedLayer(
                        FrontStrokeSegment(pt.x, pt.y, pt.x, pt.y, activeBrushSizePx * 0.5f, activeBrushColorArgb)
                    )
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isStylusDown || longPressTriggered) return true
                if (hypot(event.x - longPressDownX, event.y - longPressDownY) > touchSlopPx) {
                    mainHandler.removeCallbacks(longPressRunnable)
                }
                for (h in 0 until event.historySize) {
                    val hp = extractStylusPoint(event, h)
                    onStrokeMove?.invoke(hp, isEraserNib)
                    if (shouldUseFrontBufferInk()) {
                        frontBufferedRenderer?.renderFrontBufferedLayer(
                            FrontStrokeSegment(
                                lastCanvasX, lastCanvasY, hp.x, hp.y,
                                activeBrushSizePx * 0.5f * hp.pressure.coerceAtLeast(0.2f),
                                activeBrushColorArgb
                            )
                        )
                    }
                    lastCanvasX = hp.x
                    lastCanvasY = hp.y
                }
                val cur = extractStylusPoint(event, -1)
                onStrokeMove?.invoke(cur, isEraserNib)
                if (shouldUseFrontBufferInk()) {
                    frontBufferedRenderer?.renderFrontBufferedLayer(
                        FrontStrokeSegment(
                            lastCanvasX, lastCanvasY, cur.x, cur.y,
                            activeBrushSizePx * 0.5f * cur.pressure.coerceAtLeast(0.2f),
                            activeBrushColorArgb
                        )
                    )
                    // Motion prediction point for ultra-low perceived latency
                    motionPredictor?.predict()?.let { pred ->
                        val pp = screenToCanvas(pred.x, pred.y)
                        frontBufferedRenderer?.renderFrontBufferedLayer(
                            FrontStrokeSegment(
                                cur.x, cur.y, pp.first, pp.second,
                                activeBrushSizePx * 0.4f * cur.pressure.coerceAtLeast(0.2f),
                                activeBrushColorArgb
                            )
                        )
                    }
                }
                lastCanvasX = cur.x
                lastCanvasY = cur.y
            }
            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (isStylusDown && !longPressTriggered) {
                    val cur = extractStylusPoint(event, -1)
                    onStrokeMove?.invoke(cur, isEraserNib)
                    onStrokeEnd?.invoke(isEraserNib)
                    requestCommitRedraw()
                }
                isStylusDown = false
            }
            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (isStylusDown) {
                    onStrokeCancel?.invoke()
                    frontBufferedRenderer?.cancel()
                }
                isStylusDown = false
            }
        }
        return true
    }

    private fun handleFingerInput(event: MotionEvent): Boolean {
        val now = System.currentTimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                maxPointerCountInGesture = 1
                gestureDownTimeMs = now
                gestureMoved = false
                if (fingerDrawingEnabled || activeTool != ToolType.BRUSH) {
                    if (fingerDrawingEnabled && activeTool in listOf(ToolType.BRUSH, ToolType.ERASER, ToolType.SMUDGE, ToolType.BLUR)) {
                        isFingerDrawingDown = true
                        val pt = extractStylusPoint(event, -1)
                        lastCanvasX = pt.x
                        lastCanvasY = pt.y
                        onStrokeStart?.invoke(pt, false)
                    } else if (activeTool == ToolType.HAND) {
                        prevMidX = event.x
                        prevMidY = event.y
                    } else {
                        // Single finger acts like tool if finger drawing enabled
                        if (fingerDrawingEnabled) {
                            isFingerDrawingDown = true
                            val pt = extractStylusPoint(event, -1)
                            onStrokeStart?.invoke(pt, false)
                        }
                    }
                } else {
                    // Single finger pan when finger drawing is disabled
                    prevMidX = event.x
                    prevMidY = event.y
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (isFingerDrawingDown) {
                    onStrokeCancel?.invoke()
                    frontBufferedRenderer?.cancel()
                    isFingerDrawingDown = false
                }
                multiTouchActive = true
                maxPointerCountInGesture = max(maxPointerCountInGesture, event.pointerCount)
                if (event.pointerCount >= 2) {
                    val (mx, my) = midpoint(event)
                    prevMidX = mx
                    prevMidY = my
                    prevDist = pointerDistance(event)
                    prevAngle = pointerAngle(event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val (mx, my) = midpoint(event)
                    val dist = pointerDistance(event)
                    val angle = pointerAngle(event)
                    val dx = mx - prevMidX
                    val dy = my - prevMidY
                    if (hypot(dx, dy) > 6f || abs(dist - prevDist) > 6f) {
                        gestureMoved = true
                    }
                    if (prevDist > 10f && dist > 10f) {
                        val scaleFactor = dist / prevDist
                        var dAngle = angle - prevAngle
                        if (dAngle > 180f) dAngle -= 360f
                        if (dAngle < -180f) dAngle += 360f
                        val newZoom = (viewport.zoom * scaleFactor).coerceIn(0.01f, 64f)
                        viewport = viewport.copy(
                            zoom = newZoom,
                            panX = viewport.panX + dx,
                            panY = viewport.panY + dy,
                            rotationDeg = viewport.rotationDeg + dAngle
                        )
                        onViewportChanged?.invoke(viewport)
                        requestCommitRedraw()
                    }
                    prevMidX = mx
                    prevMidY = my
                    prevDist = dist
                    prevAngle = angle
                } else if (isFingerDrawingDown) {
                    for (h in 0 until event.historySize) {
                        val hp = extractStylusPoint(event, h)
                        onStrokeMove?.invoke(hp, false)
                    }
                    val cur = extractStylusPoint(event, -1)
                    onStrokeMove?.invoke(cur, false)
                    lastCanvasX = cur.x
                    lastCanvasY = cur.y
                } else if (!fingerDrawingEnabled || activeTool == ToolType.HAND) {
                    val dx = event.x - prevMidX
                    val dy = event.y - prevMidY
                    if (hypot(dx, dy) > 4f) {
                        gestureMoved = true
                        viewport = viewport.copy(panX = viewport.panX + dx, panY = viewport.panY + dy)
                        onViewportChanged?.invoke(viewport)
                        requestCommitRedraw()
                    }
                    prevMidX = event.x
                    prevMidY = event.y
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) {
                    multiTouchActive = false
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isFingerDrawingDown) {
                    val cur = extractStylusPoint(event, -1)
                    onStrokeMove?.invoke(cur, false)
                    onStrokeEnd?.invoke(false)
                    requestCommitRedraw()
                    isFingerDrawingDown = false
                } else if (!gestureMoved && maxPointerCountInGesture in 2..4 && (now - gestureDownTimeMs) < 350L) {
                    onMultiFingerTap?.invoke(maxPointerCountInGesture)
                }
                multiTouchActive = false
                maxPointerCountInGesture = 0
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isFingerDrawingDown) {
                    onStrokeCancel?.invoke()
                    isFingerDrawingDown = false
                }
                multiTouchActive = false
                maxPointerCountInGesture = 0
            }
        }
        return true
    }

    private fun shouldUseFrontBufferInk(): Boolean {
        return activeTool == ToolType.BRUSH && !sideButtonHeld
    }

    private fun extractStylusPoint(event: MotionEvent, historyIdx: Int): StylusPoint {
        val sx = if (historyIdx >= 0) event.getHistoricalX(0, historyIdx) else event.x
        val sy = if (historyIdx >= 0) event.getHistoricalY(0, historyIdx) else event.y
        val rawP = if (historyIdx >= 0) event.getHistoricalPressure(0, historyIdx) else event.pressure
        val tilt = if (historyIdx >= 0) event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, historyIdx)
        else event.getAxisValue(MotionEvent.AXIS_TILT)
        val orient = if (historyIdx >= 0) event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, 0, historyIdx)
        else event.getAxisValue(MotionEvent.AXIS_ORIENTATION)
        val ts = if (historyIdx >= 0) event.getHistoricalEventTime(historyIdx) else event.eventTime

        val (cx, cy) = screenToCanvas(sx, sy)
        return StylusPoint(
            x = cx,
            y = cy,
            pressure = pressureEvaluator(rawP.coerceIn(0f, 1f)),
            tilt = tilt,
            orientation = orient,
            timestampMs = ts
        )
    }

    fun screenToCanvas(sx: Float, sy: Float): Pair<Float, Float> {
        val bmp = compositeBitmap ?: return sx to sy
        val viewCx = width * 0.5f + viewport.panX
        val viewCy = height * 0.5f + viewport.panY
        var dx = sx - viewCx
        var dy = sy - viewCy
        val rad = Math.toRadians(-viewport.rotationDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val rx = dx * cosA - dy * sinA
        val ry = dx * sinA + dy * cosA
        val mx = if (viewport.mirrorX) -rx else rx
        val cx = mx / viewport.zoom + bmp.width * 0.5f
        val cy = ry / viewport.zoom + bmp.height * 0.5f
        return cx to cy
    }

    private fun midpoint(e: MotionEvent): Pair<Float, Float> {
        return ((e.getX(0) + e.getX(1)) * 0.5f) to ((e.getY(0) + e.getY(1)) * 0.5f)
    }

    private fun pointerDistance(e: MotionEvent): Float {
        return hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))
    }

    private fun pointerAngle(e: MotionEvent): Float {
        return Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
    }

    // --- OpenGL ES 2.0 Helpers ---
    private fun ensureGlReady() {
        if (glInitialized) return
        texProgram = createProgram(TEX_VERTEX_SHADER, TEX_FRAGMENT_SHADER)
        lineProgram = createProgram(LINE_VERTEX_SHADER, LINE_FRAGMENT_SHADER)
        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        canvasTextureId = texIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, canvasTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val quadData = floatArrayOf(
            0f, 0f, 0f, 0f,
            1f, 0f, 1f, 0f,
            0f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )
        quadBuffer = ByteBuffer.allocateDirect(quadData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(quadData); position(0) }
        glInitialized = true
    }

    private fun buildCanvasMvp(bufferInfo: BufferInfo, transform: FloatArray): FloatArray? {
        val bmp = compositeBitmap ?: return null
        val ortho = FloatArray(16)
        Matrix.orthoM(ortho, 0, 0f, bufferInfo.width.toFloat(), bufferInfo.height.toFloat(), 0f, -1f, 1f)
        val mvpBase = FloatArray(16)
        Matrix.multiplyMM(mvpBase, 0, transform, 0, ortho, 0)

        val model = FloatArray(16)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, bufferInfo.width * 0.5f + viewport.panX, bufferInfo.height * 0.5f + viewport.panY, 0f)
        Matrix.rotateM(model, 0, viewport.rotationDeg, 0f, 0f, 1f)
        val sx = if (viewport.mirrorX) -viewport.zoom else viewport.zoom
        Matrix.scaleM(model, 0, sx, viewport.zoom, 1f)
        Matrix.translateM(model, 0, -bmp.width * 0.5f, -bmp.height * 0.5f, 0f)

        val mvp = FloatArray(16)
        Matrix.multiplyMM(mvp, 0, mvpBase, 0, model, 0)
        return mvp
    }

    private fun drawCompositeQuadGl(bufferInfo: BufferInfo, transform: FloatArray) {
        val bmp = compositeBitmap ?: return
        val mvp = buildCanvasMvp(bufferInfo, transform) ?: return
        val quadData = floatArrayOf(
            0f, 0f, 0f, 0f,
            bmp.width.toFloat(), 0f, 1f, 0f,
            0f, bmp.height.toFloat(), 0f, 1f,
            bmp.width.toFloat(), bmp.height.toFloat(), 1f, 1f
        )
        val buf = quadBuffer ?: return
        buf.clear()
        buf.put(quadData)
        buf.position(0)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, canvasTextureId)
        if (textureDirty) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            textureDirty = false
        }

        GLES20.glUseProgram(texProgram)
        val mvpLoc = GLES20.glGetUniformLocation(texProgram, "uMVP")
        GLES20.glUniformMatrix4fv(mvpLoc, 1, false, mvp, 0)
        val posLoc = GLES20.glGetAttribLocation(texProgram, "aPos")
        val uvLoc = GLES20.glGetAttribLocation(texProgram, "aUv")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glEnableVertexAttribArray(uvLoc)
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, buf)
        buf.position(2)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 16, buf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(uvLoc)
    }

    private fun drawStrokeSegmentGl(bufferInfo: BufferInfo, transform: FloatArray, seg: FrontStrokeSegment) {
        val mvp = buildCanvasMvp(bufferInfo, transform) ?: return
        val r = seg.radius.coerceAtLeast(1f)
        val dx = seg.x2 - seg.x1
        val dy = seg.y2 - seg.y1
        val len = hypot(dx, dy)
        val nx = if (len > 0.01f) -dy / len * r else 0f
        val ny = if (len > 0.01f) dx / len * r else r
        val verts = if (len > 0.01f) {
            floatArrayOf(
                seg.x1 + nx, seg.y1 + ny,
                seg.x1 - nx, seg.y1 - ny,
                seg.x2 + nx, seg.y2 + ny,
                seg.x2 - nx, seg.y2 - ny
            )
        } else {
            floatArrayOf(
                seg.x1 - r, seg.y1 - r,
                seg.x1 + r, seg.y1 - r,
                seg.x1 - r, seg.y1 + r,
                seg.x1 + r, seg.y1 + r
            )
        }
        val fb = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(verts); position(0) }

        GLES20.glUseProgram(lineProgram)
        val mvpLoc = GLES20.glGetUniformLocation(lineProgram, "uMVP")
        GLES20.glUniformMatrix4fv(mvpLoc, 1, false, mvp, 0)
        val colorLoc = GLES20.glGetUniformLocation(lineProgram, "uColor")
        val a = ((seg.colorArgb ushr 24) and 0xFF) / 255f
        val cr = ((seg.colorArgb ushr 16) and 0xFF) / 255f
        val cg = ((seg.colorArgb ushr 8) and 0xFF) / 255f
        val cb = (seg.colorArgb and 0xFF) / 255f
        GLES20.glUniform4f(colorLoc, cr, cg, cb, a.coerceAtLeast(0.4f))

        val posLoc = GLES20.glGetAttribLocation(lineProgram, "aPos")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 8, fb)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(posLoc)
    }

    private fun createProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        return GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES20.glCreateShader(type).also { s ->
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
        }
    }

    companion object {
        private const val TEX_VERTEX_SHADER = """
            uniform mat4 uMVP;
            attribute vec2 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uMVP * vec4(aPos, 0.0, 1.0);
            }
        """

        private const val TEX_FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTex;
            varying vec2 vUv;
            void main() {
                gl_FragColor = texture2D(uTex, vUv);
            }
        """

        private const val LINE_VERTEX_SHADER = """
            uniform mat4 uMVP;
            attribute vec2 aPos;
            void main() {
                gl_Position = uMVP * vec4(aPos, 0.0, 1.0);
            }
        """

        private const val LINE_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """
    }
}

@Composable
fun LowLatencyCanvasHost(
    compositeBitmap: Bitmap?,
    renderRevision: Long,
    viewport: ViewportTransform,
    activeBrushSizePx: Float,
    activeBrushColorArgb: Int,
    activeTool: ToolType,
    fingerDrawingEnabled: Boolean,
    pressureEvaluator: (Float) -> Float,
    onStrokeStart: (StylusPoint, Boolean) -> Unit,
    onStrokeMove: (StylusPoint, Boolean) -> Unit,
    onStrokeEnd: (Boolean) -> Unit,
    onStrokeCancel: () -> Unit,
    onHoverChange: (HoverCursorState) -> Unit,
    onStylusLongPress: (Float, Float) -> Unit,
    onMultiFingerTap: (Int) -> Unit,
    onViewportChanged: (ViewportTransform) -> Unit,
    onSideButtonActive: (Boolean) -> Unit,
    onSurfaceMeasured: (Int, Int) -> Unit,
    onCanvasSurfaceRef: (DbdflGlCanvasSurfaceView) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            DbdflGlCanvasSurfaceView(ctx).also { view ->
                onCanvasSurfaceRef(view)
            }
        },
        update = { view ->
            view.compositeBitmap = compositeBitmap
            view.viewport = viewport
            view.activeBrushSizePx = activeBrushSizePx
            view.activeBrushColorArgb = activeBrushColorArgb
            view.activeTool = activeTool
            view.fingerDrawingEnabled = fingerDrawingEnabled
            view.pressureEvaluator = pressureEvaluator
            view.onStrokeStart = onStrokeStart
            view.onStrokeMove = onStrokeMove
            view.onStrokeEnd = onStrokeEnd
            view.onStrokeCancel = onStrokeCancel
            view.onHoverChange = onHoverChange
            view.onStylusLongPress = onStylusLongPress
            view.onMultiFingerTap = onMultiFingerTap
            view.onViewportChanged = onViewportChanged
            view.onSideButtonActive = onSideButtonActive
            view.onSurfaceMeasured = onSurfaceMeasured
            if (renderRevision >= 0L) {
                view.requestCommitRedraw()
            }
        }
    )
}
