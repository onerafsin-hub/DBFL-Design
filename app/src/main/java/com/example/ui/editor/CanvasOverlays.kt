package com.example.ui.editor

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.*
import com.example.studio.canvas.*
import kotlin.math.*

@Composable
fun CanvasGraphicOverlays(
    state: CanvasEditorState,
    gridColorArgb: Long,
    gridSpacingPx: Int,
    onUpdateQuickShape: (QuickShapeResult) -> Unit,
    onUpdateMeshPoint: (Int, PointF) -> Unit,
    modifier: Modifier = Modifier
) {
    val proj = state.project ?: return
    val vp = state.viewport

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val viewCx = size.width * 0.5f + vp.panX
            val viewCy = size.height * 0.5f + vp.panY

            fun canvasToScreen(cx: Float, cy: Float): Offset {
                var dx = (cx - proj.widthPx * 0.5f) * vp.zoom
                if (vp.mirrorX) dx = -dx
                val dy = (cy - proj.heightPx * 0.5f) * vp.zoom
                val rad = Math.toRadians(vp.rotationDeg.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                return Offset(viewCx + dx * cosA - dy * sinA, viewCy + dx * sinA + dy * cosA)
            }

            // Grid overlay
            if (state.showGrid && gridSpacingPx >= 8) {
                val gColor = Color(gridColorArgb)
                var x = 0
                while (x <= proj.widthPx) {
                    drawLine(gColor, canvasToScreen(x.toFloat(), 0f), canvasToScreen(x.toFloat(), proj.heightPx.toFloat()), strokeWidth = 1f)
                    x += gridSpacingPx
                }
                var y = 0
                while (y <= proj.heightPx) {
                    drawLine(gColor, canvasToScreen(0f, y.toFloat()), canvasToScreen(proj.widthPx.toFloat(), y.toFloat()), strokeWidth = 1f)
                    y += gridSpacingPx
                }
            }

            // Symmetry axes
            if (state.symmetryMode != SymmetryMode.NONE) {
                val cx = proj.widthPx * 0.5f
                val cy = proj.heightPx * 0.5f
                val axisColor = Color(0xAA22D3EE)
                when (state.symmetryMode) {
                    SymmetryMode.VERTICAL -> drawLine(axisColor, canvasToScreen(cx, 0f), canvasToScreen(cx, proj.heightPx.toFloat()), 2f)
                    SymmetryMode.HORIZONTAL -> drawLine(axisColor, canvasToScreen(0f, cy), canvasToScreen(proj.widthPx.toFloat(), cy), 2f)
                    SymmetryMode.QUADRANT -> {
                        drawLine(axisColor, canvasToScreen(cx, 0f), canvasToScreen(cx, proj.heightPx.toFloat()), 2f)
                        drawLine(axisColor, canvasToScreen(0f, cy), canvasToScreen(proj.widthPx.toFloat(), cy), 2f)
                    }
                    SymmetryMode.OCTANT, SymmetryMode.RADIAL, SymmetryMode.KALEIDOSCOPE -> {
                        val n = if (state.symmetryMode == SymmetryMode.OCTANT) 8 else state.symmetrySlices
                        val r = max(proj.widthPx, proj.heightPx).toFloat()
                        val centerS = canvasToScreen(cx, cy)
                        for (i in 0 until n) {
                            val a = 2.0 * PI * i / n
                            drawLine(axisColor, centerS, canvasToScreen(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat()), 1.5f)
                        }
                    }
                    SymmetryMode.NONE -> {}
                }
            }

            // Guides
            val guideColor = Color(0xBBFFB020)
            when (state.guideType) {
                GuideType.RULER -> {
                    drawLine(guideColor, canvasToScreen(0f, proj.heightPx * 0.5f), canvasToScreen(proj.widthPx.toFloat(), proj.heightPx * 0.5f), 3f)
                }
                GuideType.CIRCLE -> {
                    val center = canvasToScreen(proj.widthPx * 0.5f, proj.heightPx * 0.5f)
                    val r = min(proj.widthPx, proj.heightPx) * 0.3f * vp.zoom
                    drawCircle(guideColor, r, center, style = Stroke(2.5f))
                }
                GuideType.ELLIPSE -> {
                    val topLeft = canvasToScreen(proj.widthPx * 0.14f, proj.heightPx * 0.28f)
                    drawOval(
                        color = guideColor,
                        topLeft = topLeft,
                        size = androidx.compose.ui.geometry.Size(proj.widthPx * 0.72f * vp.zoom, proj.heightPx * 0.44f * vp.zoom),
                        style = Stroke(2.5f)
                    )
                }
                GuideType.ISOMETRIC -> {
                    val step = 120
                    for (offset in -proj.widthPx..proj.widthPx * 2 step step) {
                        val p1 = canvasToScreen(offset.toFloat(), 0f)
                        val p2 = canvasToScreen(offset + proj.heightPx * 1.732f, proj.heightPx.toFloat())
                        val p3 = canvasToScreen(offset - proj.heightPx * 1.732f, proj.heightPx.toFloat())
                        drawLine(guideColor.copy(alpha = 0.45f), p1, p2, 1.2f)
                        drawLine(guideColor.copy(alpha = 0.45f), p1, p3, 1.2f)
                    }
                }
                GuideType.PERSPECTIVE_1, GuideType.PERSPECTIVE_2, GuideType.PERSPECTIVE_3 -> {
                    val count = when (state.guideType) {
                        GuideType.PERSPECTIVE_1 -> 1
                        GuideType.PERSPECTIVE_2 -> 2
                        else -> 3
                    }
                    state.guideVanishingPoints.take(count).forEach { vpPt ->
                        val sPt = canvasToScreen(vpPt.x, vpPt.y)
                        drawCircle(guideColor, 8f, sPt)
                        for (deg in 0 until 360 step 30) {
                            val rad = Math.toRadians(deg.toDouble())
                            val ex = vpPt.x + (max(proj.widthPx, proj.heightPx) * 1.5f * cos(rad)).toFloat()
                            val ey = vpPt.y + (max(proj.widthPx, proj.heightPx) * 1.5f * sin(rad)).toFloat()
                            drawLine(guideColor.copy(alpha = 0.35f), sPt, canvasToScreen(ex, ey), 1.2f)
                        }
                    }
                }
                GuideType.NONE -> {}
            }

            // Active freehand selection path preview
            if (state.activeSelectionPoints.size >= 2) {
                val path = Path()
                val first = canvasToScreen(state.activeSelectionPoints.first().x, state.activeSelectionPoints.first().y)
                path.moveTo(first.x, first.y)
                state.activeSelectionPoints.drop(1).forEach { pt ->
                    val sp = canvasToScreen(pt.x, pt.y)
                    path.lineTo(sp.x, sp.y)
                }
                drawPath(
                    path,
                    color = Color.White,
                    style = Stroke(width = 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                )
            }

            // Gradient drag line preview
            state.gradientDragLine?.let { (a, b) ->
                val sa = canvasToScreen(a.x, a.y)
                val sb = canvasToScreen(b.x, b.y)
                drawLine(Color.White, sa, sb, 3f)
                drawCircle(Color(state.activeColorArgb), 10f, sa)
                drawCircle(Color(state.secondaryColorArgb), 10f, sb)
            }

            // QuickShape preview overlay
            state.quickShape?.let { qs ->
                val qsColor = Color(0xFF22D3EE)
                when (qs.type) {
                    QuickShapeType.LINE -> {
                        drawLine(qsColor, canvasToScreen(qs.start.x, qs.start.y), canvasToScreen(qs.end.x, qs.end.y), 3.5f)
                    }
                    QuickShapeType.CIRCLE, QuickShapeType.ELLIPSE -> {
                        val tl = canvasToScreen(qs.center.x - qs.radiusX, qs.center.y - qs.radiusY)
                        drawOval(
                            qsColor,
                            topLeft = tl,
                            size = androidx.compose.ui.geometry.Size(qs.radiusX * 2f * vp.zoom, qs.radiusY * 2f * vp.zoom),
                            style = Stroke(3.5f)
                        )
                    }
                    QuickShapeType.RECTANGLE, QuickShapeType.POLYGON -> {
                        val pts = qs.polygonPoints.map { canvasToScreen(it.x, it.y) }
                        if (pts.size >= 2) {
                            val p = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                pts.drop(1).forEach { lineTo(it.x, it.y) }
                                close()
                            }
                            drawPath(p, qsColor, style = Stroke(3.5f))
                        }
                    }
                    QuickShapeType.NONE -> {}
                }
            }

            // S Pen hover brush cursor ring
            if (state.hoverState.visible) {
                val r = (state.activeBrush.size * 0.5f * vp.zoom).coerceIn(3f, 220f)
                val hx = state.hoverState.screenX
                val hy = state.hoverState.screenY
                rotate(Math.toDegrees(state.hoverState.orientation.toDouble()).toFloat(), Offset(hx, hy)) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = r,
                        center = Offset(hx, hy),
                        style = Stroke(width = 2f)
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.5f),
                        radius = (r - 1.5f).coerceAtLeast(1f),
                        center = Offset(hx, hy),
                        style = Stroke(width = 1f)
                    )
                }
            }
        }

        // Mesh Warp draggable handles
        if (state.activeTool == ToolType.TRANSFORM && state.transformMode == TransformSubMode.MESH_WARP) {
            state.transformMeshPoints?.forEachIndexed { idx, pt ->
                // Position handles roughly in canvas space -> screen
                // Users can also drag via simple sliders or node buttons
                // Using BoxWithConstraints for accurate screen coords
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val viewCx = constraints.maxWidth * 0.5f + vp.panX
                    val viewCy = constraints.maxHeight * 0.5f + vp.panY
                    val sx = viewCx + (pt.x - proj.widthPx * 0.5f) * vp.zoom
                    val sy = viewCy + (pt.y - proj.heightPx * 0.5f) * vp.zoom
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((sx - 16).roundToInt(), (sy - 16).roundToInt()) }
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
                            .border(2.dp, Color.White, CircleShape)
                            .pointerInput(idx) {
                                detectDragGestures { change, drag ->
                                    change.consume()
                                    onUpdateMeshPoint(idx, PointF(pt.x + drag.x / vp.zoom, pt.y + drag.y / vp.zoom))
                                }
                            }
                    )
                }
            }
        }

        // Eyedropper Zoom Loupe
        state.eyedropperLoupe?.let { (_, _, colorInt) ->
            Surface(
                shape = CircleShape,
                border = BorderStroke(4.dp, Color(colorInt)),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 68.dp)
                    .size(72.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color(colorInt)), contentAlignment = Alignment.Center) {
                    Text(
                        String.format("#%06X", 0xFFFFFF and colorInt),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (AndroidColor.luminance(colorInt) > 0.5f) Color.Black else Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun FloatingBrushSliders(
    brushSize: Float,
    brushOpacity: Float,
    onLeftSide: Boolean,
    panelOpacity: Float,
    onSizeChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = panelOpacity),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        shadowElevation = 6.dp,
        modifier = modifier
            .padding(horizontal = 8.dp)
            .width(46.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("${brushSize.roundToInt()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(110.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val norm = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            onSizeChange((1f + norm * 299f).coerceIn(1f, 300f))
                        }
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight((brushSize / 300f).coerceIn(0.05f, 1f))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                )
                Icon(Icons.Filled.Brush, contentDescription = "Boyut", modifier = Modifier.align(Alignment.Center).size(16.dp), tint = Color.White)
            }

            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(110.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val norm = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            onOpacityChange(norm.coerceIn(0.02f, 1f))
                        }
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(brushOpacity.coerceIn(0.05f, 1f))
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f))
                )
                Icon(Icons.Filled.Opacity, contentDescription = "Opaklık", modifier = Modifier.align(Alignment.Center).size(16.dp), tint = Color.White)
            }
            Text("${(brushOpacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun RadialQuickMenuOverlay(
    center: Pair<Float, Float>,
    slots: List<ToolType>,
    onSelectTool: (ToolType) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(onClick = onDismiss)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val cx = center.first.coerceIn(140f, (constraints.maxWidth - 140).toFloat())
            val cy = center.second.coerceIn(140f, (constraints.maxHeight - 140).toFloat())
            val radiusPx = 115f

            slots.take(8).forEachIndexed { idx, tool ->
                val ang = 2.0 * PI * idx / slots.size.coerceAtMost(8) - PI / 2.0
                val tx = cx + (radiusPx * cos(ang)).toFloat()
                val ty = cy + (radiusPx * sin(ang)).toFloat()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .offset { IntOffset((tx - 52).roundToInt(), (ty - 24).roundToInt()) }
                        .widthIn(min = 96.dp)
                        .clickable { onSelectTool(tool) }
                ) {
                    Text(
                        text = strings.toolName(tool),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .offset { IntOffset((cx - 24).roundToInt(), (cy - 24).roundToInt()) }
                    .size(48.dp)
                    .clickable(onClick = onDismiss)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = strings.close, tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
fun FloatingReferenceWindow(
    referenceBitmap: Bitmap?,
    onLoadImage: (android.net.Uri) -> Unit,
    onPickColor: (Int) -> Unit,
    onClose: () -> Unit
) {
    val strings = LocalAppStrings.current
    var offsetX by remember { mutableFloatStateOf(140f) }
    var offsetY by remember { mutableFloatStateOf(110f) }
    var imgScale by remember { mutableFloatStateOf(1f) }
    var imgPanX by remember { mutableFloatStateOf(0f) }
    var imgPanY by remember { mutableFloatStateOf(0f) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(onLoadImage)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        shadowElevation = 12.dp,
        modifier = Modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .size(width = 240.dp, height = 220.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            offsetX += drag.x
                            offsetY += drag.y
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.referenceWindow, style = MaterialTheme.typography.labelMedium)
                Row {
                    IconButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = strings.loadReferenceImage, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = strings.close, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                    .pointerInput(referenceBitmap) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            imgScale = (imgScale * zoom).coerceIn(0.5f, 6f)
                            imgPanX += pan.x
                            imgPanY += pan.y
                        }
                    }
                    .pointerInput(referenceBitmap) {
                        detectDragGestures { _, _ -> }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (referenceBitmap != null) {
                    Image(
                        bitmap = referenceBitmap.asImageBitmap(),
                        contentDescription = strings.referenceWindow,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = imgScale,
                                scaleY = imgScale,
                                translationX = imgPanX,
                                translationY = imgPanY
                            )
                            .pointerInput(referenceBitmap) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val change = ev.changes.firstOrNull()
                                        if (change != null && change.pressed) {
                                            val nx = (change.position.x / size.width).coerceIn(0f, 0.999f)
                                            val ny = (change.position.y / size.height).coerceIn(0f, 0.999f)
                                            val px = (nx * referenceBitmap.width).toInt()
                                            val py = (ny * referenceBitmap.height).toInt()
                                            onPickColor(referenceBitmap.getPixel(px, py))
                                        }
                                    }
                                }
                            }
                    )
                } else {
                    TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(strings.loadReferenceImage)
                    }
                }
            }
        }
    }
}
