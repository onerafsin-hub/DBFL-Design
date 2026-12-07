package com.example.ui.editor

import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.ColorHarmonyMode
import com.example.studio.engine.ColorPaletteEngine
import kotlin.math.*

@Composable
fun ColorStudioPanel(
    activeColorArgb: Int,
    recentColors: List<Int>,
    palettes: List<Pair<String, Pair<String, List<Int>>>>,
    panelOpacity: Float,
    onColorSelected: (Int) -> Unit,
    onExtractFromCanvas: () -> Unit,
    onCreatePalette: (String, List<Int>) -> Unit,
    onImportPalette: (Uri, String) -> Unit,
    onExportPalette: (Uri, String, List<Int>, String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var tabIndex by remember { mutableIntStateOf(0) }
    var sliderMode by remember { mutableIntStateOf(0) } // 0=HSB, 1=RGB, 2=CMYK
    var harmonyMode by remember { mutableStateOf(ColorHarmonyMode.COMPLEMENTARY) }

    val hsv = remember(activeColorArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(activeColorArgb, it) }
    }
    var hue by remember(activeColorArgb) { mutableFloatStateOf(hsv[0]) }
    var sat by remember(activeColorArgb) { mutableFloatStateOf(hsv[1]) }
    var valV by remember(activeColorArgb) { mutableFloatStateOf(hsv[2]) }
    var hexText by remember(activeColorArgb) {
        mutableStateOf(String.format("#%06X", 0xFFFFFF and activeColorArgb))
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onImportPalette(it, it.lastPathSegment ?: "palette.gpl") }
    }
    var pendingExportPalette by remember { mutableStateOf<Triple<String, List<Int>, String>?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val p = pendingExportPalette
        if (uri != null && p != null) {
            onExportPalette(uri, p.first, p.second, p.third)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = panelOpacity),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shadowElevation = 10.dp,
        modifier = modifier.width(320.dp).fillMaxHeight(0.84f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(activeColorArgb))
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    Text(strings.colors, style = MaterialTheme.typography.titleMedium)
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = strings.close) }
            }

            TabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text(strings.colorWheel) })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text(strings.harmonies) })
                Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text(strings.palettes) })
            }

            when (tabIndex) {
                0 -> {
                    // HSV Wheel + SV Square
                    HsvWheelWithSquare(
                        hue = hue,
                        sat = sat,
                        value = valV,
                        onChange = { h, s, v ->
                            hue = h; sat = s; valV = v
                            onColorSelected(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))
                        }
                    )

                    // Recent colors
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(recentColors) { c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    .clickable { onColorSelected(c) }
                            )
                        }
                    }

                    // HEX + Sliders mode
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = hexText,
                            onValueChange = { txt ->
                                hexText = txt
                                if (txt.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                                    runCatching { AndroidColor.parseColor(txt) }.getOrNull()?.let(onColorSelected)
                                }
                            },
                            label = { Text("HEX") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        listOf("HSB", "RGB", "CMYK").forEachIndexed { i, lbl ->
                            FilterChip(selected = sliderMode == i, onClick = { sliderMode = i }, label = { Text(lbl) })
                        }
                    }

                    when (sliderMode) {
                        0 -> {
                            StudioSlider("H", hue, 0f..360f, "${hue.roundToInt()}°") { h ->
                                onColorSelected(AndroidColor.HSVToColor(floatArrayOf(h, sat, valV)))
                            }
                            StudioSlider("S", sat * 100f, 0f..100f, "${(sat * 100).roundToInt()}%") { s ->
                                onColorSelected(AndroidColor.HSVToColor(floatArrayOf(hue, s / 100f, valV)))
                            }
                            StudioSlider("B", valV * 100f, 0f..100f, "${(valV * 100).roundToInt()}%") { v ->
                                onColorSelected(AndroidColor.HSVToColor(floatArrayOf(hue, sat, v / 100f)))
                            }
                        }
                        1 -> {
                            val r = AndroidColor.red(activeColorArgb)
                            val g = AndroidColor.green(activeColorArgb)
                            val b = AndroidColor.blue(activeColorArgb)
                            StudioSlider("R", r.toFloat(), 0f..255f, "$r") { nr -> onColorSelected(AndroidColor.rgb(nr.roundToInt(), g, b)) }
                            StudioSlider("G", g.toFloat(), 0f..255f, "$g") { ng -> onColorSelected(AndroidColor.rgb(r, ng.roundToInt(), b)) }
                            StudioSlider("B", b.toFloat(), 0f..255f, "$b") { nb -> onColorSelected(AndroidColor.rgb(r, g, nb.roundToInt())) }
                        }
                        2 -> {
                            val cmyk = ColorPaletteEngine.rgbToCmyk(activeColorArgb)
                            StudioSlider("C", cmyk[0].toFloat(), 0f..100f, "${cmyk[0]}%") { nc ->
                                onColorSelected(ColorPaletteEngine.cmykToRgb(nc.roundToInt(), cmyk[1], cmyk[2], cmyk[3]))
                            }
                            StudioSlider("M", cmyk[1].toFloat(), 0f..100f, "${cmyk[1]}%") { nm ->
                                onColorSelected(ColorPaletteEngine.cmykToRgb(cmyk[0], nm.roundToInt(), cmyk[2], cmyk[3]))
                            }
                            StudioSlider("Y", cmyk[2].toFloat(), 0f..100f, "${cmyk[2]}%") { ny ->
                                onColorSelected(ColorPaletteEngine.cmykToRgb(cmyk[0], cmyk[1], ny.roundToInt(), cmyk[3]))
                            }
                            StudioSlider("K", cmyk[3].toFloat(), 0f..100f, "${cmyk[3]}%") { nk ->
                                onColorSelected(ColorPaletteEngine.cmykToRgb(cmyk[0], cmyk[1], cmyk[2], nk.roundToInt()))
                            }
                        }
                    }
                }
                1 -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ColorHarmonyMode.entries) { m ->
                            FilterChip(selected = harmonyMode == m, onClick = { harmonyMode = m }, label = { Text(m.name) })
                        }
                    }
                    val harmonic = ColorPaletteEngine.computeHarmonies(activeColorArgb, harmonyMode)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        harmonic.forEach { hc ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(hc))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                    .clickable { onColorSelected(hc) }
                            )
                        }
                    }
                    Button(
                        onClick = { onCreatePalette("Uyum (${harmonyMode.name})", harmonic) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Uyumdan Palet Oluştur")
                    }
                }
                2 -> {
                    var newPalName by remember { mutableStateOf("Yeni Palet") }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onExtractFromCanvas, modifier = Modifier.weight(1f)) {
                            Text(strings.extractFromImage, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text(strings.importPalette, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newPalName,
                            onValueChange = { newPalName = it },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onCreatePalette(newPalName, recentColors.take(8)) }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    }
                    palettes.forEach { (_, pair) ->
                        val (pName, cols) = pair
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(pName, style = MaterialTheme.typography.labelLarge)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOf("gpl", "ase", "aco").forEach { ext ->
                                            TextButton(
                                                onClick = {
                                                    pendingExportPalette = Triple(pName, cols, ext)
                                                    exportLauncher.launch("${pName}.$ext")
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) { Text(".$ext", style = MaterialTheme.typography.labelSmall) }
                                        }
                                    }
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    items(cols) { c ->
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(c))
                                                .clickable { onColorSelected(c) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HsvWheelWithSquare(
    hue: Float,
    sat: Float,
    value: Float,
    onChange: (Float, Float, Float) -> Unit
) {
    val curHue by rememberUpdatedState(hue)
    val curSat by rememberUpdatedState(sat)
    val curVal by rememberUpdatedState(value)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(200.dp)
                .pointerInput(Unit) {
                    fun handleOffset(pos: Offset) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val r = hypot(dx, dy)
                        val outerR = min(cx, cy)
                        val innerR = outerR * 0.72f
                        if (r >= innerR * 0.92f) {
                            val angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                            onChange(angle, curSat, curVal)
                        } else {
                            val sqHalf = innerR * 0.62f
                            val sx = ((pos.x - (cx - sqHalf)) / (sqHalf * 2f)).coerceIn(0f, 1f)
                            val vy = (1f - (pos.y - (cy - sqHalf)) / (sqHalf * 2f)).coerceIn(0f, 1f)
                            onChange(curHue, sx, vy)
                        }
                    }
                    detectTapGestures { handleOffset(it) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val pos = change.position
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val r = hypot(dx, dy)
                        val outerR = min(cx, cy)
                        val innerR = outerR * 0.72f
                        if (r >= innerR * 0.92f) {
                            val angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                            onChange(angle, curSat, curVal)
                        } else {
                            val sqHalf = innerR * 0.62f
                            val sx = ((pos.x - (cx - sqHalf)) / (sqHalf * 2f)).coerceIn(0f, 1f)
                            val vy = (1f - (pos.y - (cy - sqHalf)) / (sqHalf * 2f)).coerceIn(0f, 1f)
                            onChange(curHue, sx, vy)
                        }
                    }
                }
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = min(cx, cy)
            val ringWidth = outerR * 0.24f
            val wheelR = outerR - ringWidth * 0.5f

            val hueColors = (0..360 step 30).map { h ->
                Color(AndroidColor.HSVToColor(floatArrayOf(h.toFloat(), 1f, 1f)))
            }
            drawCircle(
                brush = Brush.sweepGradient(hueColors, Offset(cx, cy)),
                radius = wheelR,
                center = Offset(cx, cy),
                style = Stroke(width = ringWidth)
            )

            // Hue indicator dot
            val rad = Math.toRadians(hue.toDouble())
            drawCircle(
                color = Color.White,
                radius = ringWidth * 0.35f,
                center = Offset(cx + (wheelR * cos(rad)).toFloat(), cy + (wheelR * sin(rad)).toFloat()),
                style = Stroke(width = 2.5.dp.toPx())
            )

            // Inner SV square
            val sqHalf = outerR * 0.72f * 0.62f
            val left = cx - sqHalf
            val top = cy - sqHalf
            val sqSize = sqHalf * 2f
            val pureHueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor), startX = left, endX = left + sqSize),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(sqSize, sqSize)
            )
            drawRect(
                brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = top, endY = top + sqSize),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(sqSize, sqSize)
            )

            // SV handle
            val hx = left + sat * sqSize
            val hy = top + (1f - value) * sqSize
            drawCircle(color = Color.White, radius = 6.dp.toPx(), center = Offset(hx, hy), style = Stroke(width = 2.dp.toPx()))
        }
    }
}
