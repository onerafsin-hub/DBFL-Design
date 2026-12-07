package com.example.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.*
import com.example.core.settings.SettingsRepository
import com.example.ui.editor.StudioSlider
import com.example.ui.theme.AccentColorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepo: SettingsRepository,
    onBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showAirActionsPage by remember { mutableStateOf(false) }
    var showCalibrationPage by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    val exportSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val json = settingsRepo.exportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(it)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                snackbarHostState.showSnackbar("Ayarlar dışa aktarıldı.")
            }
        }
    }

    val importSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(it)?.use { inp -> String(inp.readBytes(), Charsets.UTF_8) }
                }
                val ok = raw != null && settingsRepo.importJson(raw)
                snackbarHostState.showSnackbar(if (ok) "Ayarlar içe aktarıldı." else "Ayarlar dosyası okunamadı.")
            }
        }
    }

    if (showAirActionsPage) {
        AirActionsHelpScreen(onBack = { showAirActionsPage = false })
        return
    }
    if (showCalibrationPage) {
        PressureCalibrationScreen(
            currentGain = settings.pressureGain,
            onSaveGain = { gain ->
                scope.launch { settingsRepo.update { it.copy(pressureGain = gain) } }
                showCalibrationPage = false
            },
            onBack = { showCalibrationPage = false }
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(strings.settings) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.close)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Appearance & Theme
            CollapsibleSettingsSection(title = strings.themeTitle, initiallyExpanded = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ThemeMode.LIGHT to strings.themeLight,
                        ThemeMode.DARK to strings.themeDark,
                        ThemeMode.AMOLED to strings.themeAmoled,
                        ThemeMode.SYSTEM to strings.themeSystem
                    ).forEach { (mode, lbl) ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { scope.launch { settingsRepo.update { it.copy(themeMode = mode) } } },
                            label = { Text(lbl) }
                        )
                    }
                }

                Text(strings.accentColor, style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(AccentColorOptions) { c ->
                        val argb = c.toArgb().toLong() and 0xFFFFFFFFL
                        val selected = (settings.accentColorArgb and 0xFFFFFFFFL) == argb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.Gray, CircleShape)
                                .clickable {
                                    scope.launch { settingsRepo.update { it.copy(accentColorArgb = 0xFF000000L or argb) } }
                                }
                        )
                    }
                }

                SettingsSwitchRow(strings.dynamicColor, settings.useDynamicColor) { chk ->
                    scope.launch { settingsRepo.update { it.copy(useDynamicColor = chk) } }
                }

                StudioSlider(strings.uiScale, settings.uiScale, 0.85f..1.25f, "${(settings.uiScale * 100).roundToInt()}%") { v ->
                    scope.launch { settingsRepo.update { it.copy(uiScale = v) } }
                }
                StudioSlider(strings.iconSize, settings.iconSizeDp, 18f..30f, "${settings.iconSizeDp.roundToInt()} dp") { v ->
                    scope.launch { settingsRepo.update { it.copy(iconSizeDp = v) } }
                }
                StudioSlider(strings.panelOpacity, settings.panelOpacity, 0.45f..1f, "${(settings.panelOpacity * 100).roundToInt()}%") { v ->
                    scope.launch { settingsRepo.update { it.copy(panelOpacity = v) } }
                }
                StudioSlider(strings.fontSize, settings.fontScale, 0.85f..1.25f, "${(settings.fontScale * 100).roundToInt()}%") { v ->
                    scope.launch { settingsRepo.update { it.copy(fontScale = v) } }
                }
            }

            // 2. Gestures & S Pen
            CollapsibleSettingsSection(title = strings.gesturesAndStylus, initiallyExpanded = true) {
                Text(strings.handedness, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.handedness == Handedness.RIGHT,
                        onClick = { scope.launch { settingsRepo.update { it.copy(handedness = Handedness.RIGHT) } } },
                        label = { Text(strings.rightHanded) }
                    )
                    FilterChip(
                        selected = settings.handedness == Handedness.LEFT,
                        onClick = { scope.launch { settingsRepo.update { it.copy(handedness = Handedness.LEFT) } } },
                        label = { Text(strings.leftHanded) }
                    )
                }

                SettingsSwitchRow(
                    title = strings.fingerDrawing,
                    checked = settings.fingerDrawingEnabled,
                    subtitle = strings.palmRejectionHint
                ) { chk ->
                    scope.launch { settingsRepo.update { it.copy(fingerDrawingEnabled = chk) } }
                }

                GestureActionSelector(strings.twoFingerTap, settings.twoFingerTapAction) { act ->
                    scope.launch { settingsRepo.update { it.copy(twoFingerTapAction = act) } }
                }
                GestureActionSelector(strings.threeFingerTap, settings.threeFingerTapAction) { act ->
                    scope.launch { settingsRepo.update { it.copy(threeFingerTapAction = act) } }
                }
                GestureActionSelector(strings.fourFingerTap, settings.fourFingerTapAction) { act ->
                    scope.launch { settingsRepo.update { it.copy(fourFingerTapAction = act) } }
                }

                Text(strings.stylusSideButton, style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(StylusButtonAction.entries) { act ->
                        FilterChip(
                            selected = settings.stylusButtonAction == act,
                            onClick = { scope.launch { settingsRepo.update { it.copy(stylusButtonAction = act) } } },
                            label = { Text(act.name) }
                        )
                    }
                }

                // Air Actions Help Entry + Calibration Entry
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = { showAirActionsPage = true },
                        modifier = Modifier.weight(1f).testTag("open_air_actions_btn")
                    ) {
                        Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.airActionsTitle)
                    }
                    FilledTonalButton(
                        onClick = { showCalibrationPage = true },
                        modifier = Modifier.weight(1f).testTag("open_pressure_cal_btn")
                    ) {
                        Icon(Icons.Filled.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.pressureCalibration)
                    }
                }
            }

            // 3. Draggable Pressure Curve Editor
            CollapsibleSettingsSection(title = strings.pressureCurve, initiallyExpanded = false) {
                DraggablePressureCurveEditor(
                    points = settings.pressureCurve,
                    onChange = { next ->
                        scope.launch { settingsRepo.update { it.copy(pressureCurve = next) } }
                    },
                    onReset = {
                        scope.launch { settingsRepo.update { it.copy(pressureCurve = AppSettings().pressureCurve) } }
                    }
                )
            }

            // 4. Toolbar Drag/Reorder & Add/Remove
            CollapsibleSettingsSection(title = strings.toolbarCustomize, initiallyExpanded = false) {
                settings.toolbarTools.forEachIndexed { idx, tool ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(strings.toolName(tool), style = MaterialTheme.typography.bodyMedium)
                        Row {
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val list = settings.toolbarTools.toMutableList()
                                    val item = list.removeAt(idx)
                                    list.add(idx - 1, item)
                                    scope.launch { settingsRepo.update { it.copy(toolbarTools = list) } }
                                }
                            ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null) }
                            IconButton(
                                enabled = idx < settings.toolbarTools.lastIndex,
                                onClick = {
                                    val list = settings.toolbarTools.toMutableList()
                                    val item = list.removeAt(idx)
                                    list.add(idx + 1, item)
                                    scope.launch { settingsRepo.update { it.copy(toolbarTools = list) } }
                                }
                            ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null) }
                            IconButton(
                                enabled = settings.toolbarTools.size > 3,
                                onClick = {
                                    val list = settings.toolbarTools.filterNot { it == tool }
                                    scope.launch { settingsRepo.update { it.copy(toolbarTools = list) } }
                                }
                            ) { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = null) }
                        }
                    }
                }
                val missing = ToolType.entries.filterNot { it in settings.toolbarTools }
                if (missing.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(missing) { m ->
                            AssistChip(
                                onClick = {
                                    scope.launch { settingsRepo.update { it.copy(toolbarTools = it.toolbarTools + m) } }
                                },
                                label = { Text("+ ${strings.toolName(m)}") }
                            )
                        }
                    }
                }
            }

            // 5. Canvas & Grid & Performance
            CollapsibleSettingsSection(title = strings.canvasDefaults, initiallyExpanded = false) {
                StudioSlider(strings.gridSpacing, settings.gridSpacingPx.toFloat(), 16f..256f, "${settings.gridSpacingPx} px") { v ->
                    scope.launch { settingsRepo.update { it.copy(gridSpacingPx = v.roundToInt()) } }
                }
                StudioSlider(strings.autoSaveInterval, settings.autoSaveIntervalSec.toFloat(), 15f..300f, "${settings.autoSaveIntervalSec} sn") { v ->
                    scope.launch { settingsRepo.update { it.copy(autoSaveIntervalSec = v.roundToInt()) } }
                }
                StudioSlider(strings.maxUndoSteps, settings.maxUndoSteps.toFloat(), 20f..200f, "${settings.maxUndoSteps}") { v ->
                    scope.launch { settingsRepo.update { it.copy(maxUndoSteps = v.roundToInt()) } }
                }
                Text(strings.canvasBgColor, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(0xFFFFFFFFL, 0xFFF5F0E6L, 0xFF1F2937L, 0xFF000000L).forEach { bg ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(bg))
                                .border(2.dp, if (settings.defaultCanvasBgArgb == bg) MaterialTheme.colorScheme.primary else Color.Gray, RoundedCornerShape(8.dp))
                                .clickable { scope.launch { settingsRepo.update { it.copy(defaultCanvasBgArgb = bg) } } }
                        )
                    }
                }
            }

            // 6. Security, Language, Reset & Export/Import Settings
            CollapsibleSettingsSection(title = "${strings.languageLabel} & ${strings.appLock}", initiallyExpanded = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { scope.launch { settingsRepo.update { it.copy(language = lang) } } },
                            label = { Text(lang.label) }
                        )
                    }
                }

                SettingsSwitchRow(strings.appLock, settings.appLockEnabled) { chk ->
                    if (chk) {
                        showPinDialog = true
                    } else {
                        scope.launch { settingsRepo.update { it.copy(appLockEnabled = false, appLockPinHash = "") } }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { exportSettingsLauncher.launch("dbdfl_settings.json") },
                        modifier = Modifier.weight(1f)
                    ) { Text(strings.exportSettings) }
                    OutlinedButton(
                        onClick = { importSettingsLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.weight(1f)
                    ) { Text(strings.importSettings) }
                }

                Button(
                    onClick = {
                        scope.launch {
                            settingsRepo.resetDefaults()
                            snackbarHostState.showSnackbar("Ayarlar sıfırlandı.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.resetSettings)
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (showPinDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(strings.appLock) },
            text = {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it },
                    label = { Text("Yeni PIN (min 4 karakter)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = newPin.length >= 4,
                    onClick = {
                        val hash = ProjectCryptoManager.hashPin(newPin)
                        scope.launch {
                            settingsRepo.update { it.copy(appLockEnabled = true, appLockPinHash = hash) }
                        }
                        showPinDialog = false
                    }
                ) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun CollapsibleSettingsSection(
    title: String,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
            if (expanded) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun GestureActionSelector(
    label: String,
    current: GestureAction,
    onSelect: (GestureAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(GestureAction.entries) { act ->
                FilterChip(selected = current == act, onClick = { onSelect(act) }, label = { Text(act.name) })
            }
        }
    }
}

@Composable
fun DraggablePressureCurveEditor(
    points: List<PressurePoint>,
    onChange: (List<PressurePoint>) -> Unit,
    onReset: () -> Unit
) {
    val strings = LocalAppStrings.current
    var activeIdx by remember { mutableIntStateOf(-1) }
    val primary = MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(points) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            activeIdx = points.indices.minByOrNull { idx ->
                                val px = points[idx].x * w
                                val py = (1f - points[idx].y) * h
                                hypot(px - start.x, py - start.y)
                            } ?: -1
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            if (activeIdx in points.indices) {
                                val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                val next = points.toMutableList()
                                val fixedX = when (activeIdx) {
                                    0 -> 0f
                                    points.lastIndex -> 1f
                                    else -> nx.coerceIn(0.05f, 0.95f)
                                }
                                next[activeIdx] = PressurePoint(fixedX, ny)
                                onChange(next.sortedBy { it.x })
                            }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            // Grid
            for (i in 1..3) {
                val gx = w * i / 4f
                val gy = h * i / 4f
                drawLine(Color.Gray.copy(alpha = 0.25f), Offset(gx, 0f), Offset(gx, h), 1f)
                drawLine(Color.Gray.copy(alpha = 0.25f), Offset(0f, gy), Offset(w, gy), 1f)
            }
            val sorted = points.sortedBy { it.x }
            val path = Path()
            sorted.forEachIndexed { i, pt ->
                val sx = pt.x * w
                val sy = (1f - pt.y) * h
                if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
            }
            drawPath(path, primary, style = Stroke(width = 4f))
            sorted.forEach { pt ->
                val sx = pt.x * w
                val sy = (1f - pt.y) * h
                drawCircle(Color.White, 10f, Offset(sx, sy))
                drawCircle(primary, 7f, Offset(sx, sy))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onReset) { Text(strings.reset) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PressureCalibrationScreen(
    currentGain: Float,
    onSaveGain: (Float) -> Unit,
    onBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    var gain by remember { mutableFloatStateOf(currentGain) }
    var lastRawPressure by remember { mutableFloatStateOf(0f) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(strings.pressureCalibration) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.close) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "S Pen ile aşağıdaki alana hafif ve güçlü bastırarak gerçek zamanlı basınç tepkisini test edin.",
                style = MaterialTheme.typography.bodyMedium
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull()
                                if (ch != null && ch.pressed) {
                                    lastRawPressure = ch.pressure
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Ham Basınç: ${(lastRawPressure * 100).roundToInt()}%  •  Kalibreli: ${((lastRawPressure * gain).coerceIn(0f, 1f) * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (lastRawPressure * gain).coerceIn(0f, 1f) },
                        modifier = Modifier.width(240.dp).height(10.dp).clip(CircleShape)
                    )
                }
            }
            StudioSlider("Basınç Hassasiyeti (Gain)", gain, 0.5f..2.0f, "${(gain * 100).roundToInt()}%") { gain = it }
            Button(onClick = { onSaveGain(gain) }, modifier = Modifier.align(Alignment.End)) {
                Text(strings.save)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirActionsHelpScreen(onBack: () -> Unit) {
    val strings = LocalAppStrings.current
    val shortcuts = listOf(
        Triple("Ctrl + Z", "Geri Al", "S Pen'i sola salla"),
        Triple("Ctrl + Y", "Yinele", "S Pen'i sağa salla"),
        Triple("]  (Sağ Köşeli)", "Fırçayı Büyüt", "S Pen'i yukarı salla"),
        Triple("[  (Sol Köşeli)", "Fırçayı Küçült", "S Pen'i aşağı salla"),
        Triple("E / B", "Silgi / Fırça Geçişi", "S Pen tuşuna çift bas"),
        Triple("I", "Damlalık", "Daire çiz (saat yönü)"),
        Triple("V", "Taşı / Dönüştür", "Daire çiz (saat yönü tersi)"),
        Triple("Space", "El Aracı (Kaydır)", "Uzun bas / Özel eylem"),
        Triple("Ctrl + S", "Projeyi Kaydet", "Tek basma (özel)"),
        Triple("Tab", "Arayüzü Gizle (Odak Modu)", "Sarsma / Özel eylem"),
        Triple("Ctrl + 0", "Tuvali Ekrana Sığdır", "Çift sarsma")
    )

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(strings.airActionsTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.close) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = strings.airActionsDesc,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }

            shortcuts.forEach { (key, action, airMotion) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(action, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Önerilen Hava Eylemi: $airMotion", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        ) {
                            Text(
                                key,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
