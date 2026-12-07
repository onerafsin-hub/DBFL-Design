package com.example.ui.editor

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.*
import com.example.studio.canvas.LowLatencyCanvasHost
import kotlinx.coroutines.launch
import javax.crypto.SecretKey
import kotlin.math.roundToInt

@Composable
fun CanvasWorkspaceScreen(
    viewModel: CanvasViewModel,
    settings: AppSettings,
    projectId: String,
    projectKey: SecretKey?,
    onBackToGallery: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(projectId) {
        viewModel.openProject(projectId, projectKey)
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // Apply FLAG_SECURE when encrypted project is open
    DisposableEffect(state.project?.isEncrypted) {
        val window = (context as? Activity)?.window
        if (state.project?.isEncrypted == true) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    LaunchedEffect(state.statusToast) {
        state.statusToast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    BackHandler {
        viewModel.saveNow(showToast = false)
        onBackToGallery()
    }

    val importImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { viewModel.importImageAsLayer(it) } }

    var showMoreMenu by remember { mutableStateOf(false) }
    var textDialogInput by remember { mutableStateOf("") }
    var showSaveSelectionDialog by remember { mutableStateOf(false) }

    val toolbarOnRight = settings.handedness == Handedness.LEFT
    val showToolTip = !state.focusMode && !settings.dismissedTips.contains(state.activeTool.id)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF141720))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val ctrl = keyEvent.isCtrlPressed
                when {
                    ctrl && keyEvent.key == Key.Z -> { viewModel.undo(); true }
                    ctrl && keyEvent.key == Key.Y -> { viewModel.redo(); true }
                    ctrl && keyEvent.key == Key.S -> { viewModel.saveNow(); true }
                    ctrl && keyEvent.key == Key.Zero -> { viewModel.fitCanvas(); true }
                    keyEvent.key == Key.Tab -> { viewModel.toggleFocusMode(); true }
                    keyEvent.key == Key.B -> { viewModel.selectTool(ToolType.BRUSH); true }
                    keyEvent.key == Key.E -> { viewModel.selectTool(ToolType.ERASER); true }
                    keyEvent.key == Key.I -> { viewModel.selectTool(ToolType.EYEDROPPER); true }
                    keyEvent.key == Key.V -> { viewModel.selectTool(ToolType.TRANSFORM); true }
                    keyEvent.key == Key.Spacebar -> { viewModel.selectTool(ToolType.HAND); true }
                    keyEvent.key == Key.LeftBracket -> { viewModel.adjustBrushSizeBy(-6f); true }
                    keyEvent.key == Key.RightBracket -> { viewModel.adjustBrushSizeBy(6f); true }
                    else -> false
                }
            }
    ) {
        // Low-latency OpenGL ES SurfaceView canvas
        LowLatencyCanvasHost(
            compositeBitmap = state.compositeBitmap,
            renderRevision = state.renderRevision,
            viewport = state.viewport,
            activeBrushSizePx = state.activeBrush.size,
            activeBrushColorArgb = state.activeColorArgb,
            activeTool = state.effectiveTool,
            fingerDrawingEnabled = settings.fingerDrawingEnabled,
            pressureEvaluator = settings::evaluatePressure,
            onStrokeStart = viewModel::onStrokeStart,
            onStrokeMove = viewModel::onStrokeMove,
            onStrokeEnd = viewModel::onStrokeEnd,
            onStrokeCancel = viewModel::onStrokeCancel,
            onHoverChange = viewModel::updateHover,
            onStylusLongPress = viewModel::showRadialMenuAt,
            onMultiFingerTap = { count -> viewModel.handleMultiFingerTap(count, settings) },
            onViewportChanged = viewModel::updateViewport,
            onSideButtonActive = { held -> viewModel.handleSideButton(held, settings.stylusButtonAction) },
            onSurfaceMeasured = viewModel::onSurfaceMeasured,
            onCanvasSurfaceRef = {},
            modifier = Modifier.fillMaxSize()
        )

        // Graphic Overlays: Grid, Symmetry, Guides, QuickShape, Selection, Hover Ring, Eyedropper Loupe
        CanvasGraphicOverlays(
            state = state,
            gridColorArgb = settings.gridColorArgb,
            gridSpacingPx = settings.gridSpacingPx,
            onUpdateQuickShape = viewModel::updateQuickShape,
            onUpdateMeshPoint = viewModel::updateMeshPoint,
            modifier = Modifier.fillMaxSize()
        )

        // Focus Mode exit hint pill
        if (state.focusMode) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clickable { viewModel.toggleFocusMode() }
            ) {
                Text(
                    strings.focusModeHint,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // Top Minimal Bar
        AnimatedVisibility(
            visible = !state.focusMode,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = settings.panelOpacity),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = { viewModel.saveNow(showToast = false); onBackToGallery() },
                            modifier = Modifier.testTag("canvas_gallery_btn")
                        ) {
                            Icon(Icons.Filled.GridView, contentDescription = strings.gallery)
                        }
                        IconButton(
                            onClick = viewModel::undo,
                            enabled = state.canUndo,
                            modifier = Modifier.testTag("canvas_undo_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = strings.undo)
                        }
                        IconButton(
                            onClick = viewModel::redo,
                            enabled = state.canRedo,
                            modifier = Modifier.testTag("canvas_redo_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = strings.redo)
                        }
                        IconButton(onClick = viewModel::fitCanvas, modifier = Modifier.testTag("canvas_fit_btn")) {
                            Icon(Icons.Filled.FitScreen, contentDescription = strings.fitCanvas)
                        }
                        IconButton(onClick = viewModel::toggleMirrorView) {
                            Icon(
                                Icons.Filled.Flip,
                                contentDescription = strings.mirrorView,
                                tint = if (state.viewport.mirrorX) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        Text(
                            "${(state.viewport.zoom * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { viewModel.setShowBrushStudio(true) },
                            modifier = Modifier.testTag("canvas_brushes_btn")
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, contentDescription = strings.brushes)
                        }
                        IconButton(
                            onClick = viewModel::toggleReferenceWindow,
                            modifier = Modifier.testTag("canvas_ref_window_btn")
                        ) {
                            Icon(
                                Icons.Outlined.PictureInPictureAlt,
                                contentDescription = strings.referenceWindow,
                                tint = if (state.showReferenceWindow) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        IconButton(
                            onClick = viewModel::toggleLayersPanel,
                            modifier = Modifier.testTag("canvas_layers_btn")
                        ) {
                            Icon(
                                Icons.Filled.Layers,
                                contentDescription = strings.layers,
                                tint = if (state.showLayersPanel) MaterialTheme.colorScheme.primary else LocalContentColor.current
                            )
                        }
                        IconButton(
                            onClick = viewModel::toggleColorPanel,
                            modifier = Modifier.testTag("canvas_color_btn")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(state.activeColorArgb))
                                    .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("canvas_settings_btn")) {
                            Icon(Icons.Outlined.Settings, contentDescription = strings.settings)
                        }
                        Button(
                            onClick = { viewModel.setShowExportDialog(true) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("canvas_export_btn")
                        ) {
                            Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.export, style = MaterialTheme.typography.labelMedium)
                        }

                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = null)
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(text = { Text(strings.save) }, onClick = { showMoreMenu = false; viewModel.saveNow() })
                                DropdownMenuItem(text = { Text(strings.importImage) }, onClick = {
                                    showMoreMenu = false
                                    importImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                })
                                DropdownMenuItem(text = { Text(strings.versionHistory) }, onClick = { showMoreMenu = false; viewModel.openVersionHistory() })
                                DropdownMenuItem(text = { Text(strings.showGrid) }, onClick = { showMoreMenu = false; viewModel.toggleGrid() })
                                DropdownMenuItem(text = { Text("Odak Modu (Tab)") }, onClick = { showMoreMenu = false; viewModel.toggleFocusMode() })
                                if (state.project?.isEncrypted == true && projectKey != null && state.project?.biometricEnabled == false) {
                                    DropdownMenuItem(text = { Text(strings.enableFingerprintUnlock) }, onClick = {
                                        showMoreMenu = false
                                        val proj = state.project ?: return@DropdownMenuItem
                                        val act = context as? FragmentActivity ?: return@DropdownMenuItem
                                        val cipher = runCatching { ProjectCryptoManager.createEncryptCipherForBiometric(proj.id) }.getOrNull()
                                            ?: return@DropdownMenuItem
                                        val prompt = BiometricPrompt(
                                            act,
                                            ContextCompat.getMainExecutor(act),
                                            object : BiometricPrompt.AuthenticationCallback() {
                                                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                                    val authed = result.cryptoObject?.cipher ?: return
                                                    val (wrapped, iv) = ProjectCryptoManager.wrapProjectKeyWithBiometricCipher(projectKey, authed)
                                                    scope.launch {
                                                        viewModel.projectRepo.enableBiometricForProject(proj.id, wrapped, iv)
                                                    }
                                                }
                                            }
                                        )
                                        val info = BiometricPrompt.PromptInfo.Builder()
                                            .setTitle(strings.enableFingerprintUnlock)
                                            .setNegativeButtonText(strings.cancel)
                                            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                                            .build()
                                        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }

        // Vertical Toolbar + Floating Brush Sliders (swaps side in left-handed mode)
        AnimatedVisibility(
            visible = !state.focusMode,
            modifier = Modifier
                .align(if (toolbarOnRight) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(top = 60.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!toolbarOnRight) {
                    VerticalStudioToolbar(
                        tools = settings.toolbarTools,
                        activeTool = state.effectiveTool,
                        iconSizeDp = settings.iconSizeDp,
                        panelOpacity = settings.panelOpacity,
                        onSelectTool = viewModel::selectTool
                    )
                    FloatingBrushSliders(
                        brushSize = state.activeBrush.size,
                        brushOpacity = state.activeBrush.opacity,
                        onLeftSide = true,
                        panelOpacity = settings.panelOpacity,
                        onSizeChange = { s -> viewModel.updateActiveBrush { it.copy(size = s) } },
                        onOpacityChange = { o -> viewModel.updateActiveBrush { it.copy(opacity = o) } }
                    )
                } else {
                    FloatingBrushSliders(
                        brushSize = state.activeBrush.size,
                        brushOpacity = state.activeBrush.opacity,
                        onLeftSide = false,
                        panelOpacity = settings.panelOpacity,
                        onSizeChange = { s -> viewModel.updateActiveBrush { it.copy(size = s) } },
                        onOpacityChange = { o -> viewModel.updateActiveBrush { it.copy(opacity = o) } }
                    )
                    VerticalStudioToolbar(
                        tools = settings.toolbarTools,
                        activeTool = state.effectiveTool,
                        iconSizeDp = settings.iconSizeDp,
                        panelOpacity = settings.panelOpacity,
                        onSelectTool = viewModel::selectTool
                    )
                }
            }
        }

        // Collapsible tool-specific sub-controls bar at bottom
        AnimatedVisibility(
            visible = !state.focusMode && hasSubOptions(state.activeTool),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
        ) {
            ToolSubOptionsBar(
                state = state,
                viewModel = viewModel,
                onSaveSelection = { showSaveSelectionDialog = true }
            )
        }

        // QuickShape commit/cancel bar
        if (state.quickShape != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(strings.quickShapeActive, style = MaterialTheme.typography.titleSmall)
                    val qs = state.quickShape!!
                    Slider(
                        value = qs.radiusX,
                        valueRange = 20f..800f,
                        onValueChange = { nr ->
                            viewModel.updateQuickShape(qs.copy(radiusX = nr, radiusY = if (qs.type == QuickShapeType.CIRCLE) nr else qs.radiusY))
                        },
                        modifier = Modifier.width(140.dp)
                    )
                    OutlinedButton(onClick = viewModel::cancelQuickShape) { Text(strings.cancel) }
                    Button(onClick = viewModel::commitQuickShape) { Text(strings.apply) }
                }
            }
        }

        // First-use dismissible tooltip for active tool
        if (showToolTip) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 68.dp, start = 140.dp, end = 140.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.TipsAndUpdates, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        "${strings.toolName(state.activeTool)}: ${strings.toolTip(state.activeTool)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        val toolId = state.activeTool.id
                        scope.launch {
                            viewModel.settingsRepo.update { s -> s.copy(dismissedTips = s.dismissedTips + toolId) }
                        }
                    }) { Text(strings.gotIt) }
                }
            }
        }

        // Right/Opposite expandable Layers Panel
        AnimatedVisibility(
            visible = !state.focusMode && state.showLayersPanel,
            modifier = Modifier
                .align(if (toolbarOnRight) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(top = 64.dp, start = 12.dp, end = 12.dp)
        ) {
            LayersPanel(
                layers = state.layers,
                activeLayerId = state.activeLayerId,
                layerLimitWarning = state.layerLimitWarning,
                recommendedMaxLayers = state.memoryBudget?.recommendedMaxLayers ?: 32,
                panelOpacity = settings.panelOpacity,
                onSelectLayer = viewModel::selectLayer,
                onAddLayer = viewModel::addLayer,
                onUpdateLayer = viewModel::updateLayer,
                onToggleMask = viewModel::toggleLayerMask,
                onDuplicateLayer = viewModel::duplicateLayer,
                onDeleteLayer = viewModel::deleteLayer,
                onMoveOrder = viewModel::moveLayerOrder,
                onMergeDown = viewModel::mergeDown,
                onMergeVisible = viewModel::mergeVisible,
                onClose = viewModel::toggleLayersPanel
            )
        }

        // Right/Opposite expandable Color Studio Panel
        AnimatedVisibility(
            visible = !state.focusMode && state.showColorPanel,
            modifier = Modifier
                .align(if (toolbarOnRight) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(top = 64.dp, start = 12.dp, end = 12.dp)
        ) {
            ColorStudioPanel(
                activeColorArgb = state.activeColorArgb,
                recentColors = settings.recentColors,
                palettes = state.palettes,
                panelOpacity = settings.panelOpacity,
                onColorSelected = viewModel::setActiveColor,
                onExtractFromCanvas = viewModel::extractPaletteFromComposite,
                onCreatePalette = viewModel::createPalette,
                onImportPalette = viewModel::importPaletteUri,
                onExportPalette = viewModel::exportPaletteUri,
                onClose = viewModel::toggleColorPanel
            )
        }

        // Floating Reference Window
        if (state.showReferenceWindow) {
            FloatingReferenceWindow(
                referenceBitmap = state.referenceBitmap,
                onLoadImage = viewModel::loadReferenceImage,
                onPickColor = viewModel::setActiveColor,
                onClose = viewModel::toggleReferenceWindow
            )
        }

        // Radial Quick Menu (Stylus Long Press)
        state.radialMenuPos?.let { pos ->
            RadialQuickMenuOverlay(
                center = pos,
                slots = settings.quickMenuSlots,
                onSelectTool = viewModel::selectTool,
                onDismiss = viewModel::dismissRadialMenu
            )
        }

        // Progress overlay for heavy operations
        if (state.isBusy) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 10.dp,
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text(state.busyMessage ?: "İşleniyor...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
        )
    }

    // Brush Studio Bottom Sheet
    if (state.showBrushStudio) {
        BrushStudioSheet(
            activeBrush = state.activeBrush,
            allBrushes = state.allBrushes,
            onSelectBrush = viewModel::selectBrush,
            onUpdateBrush = viewModel::updateActiveBrush,
            onSaveNewBrush = viewModel::saveBrushAsCustom,
            onImportDbrush = viewModel::importDbrush,
            onExportDbrush = viewModel::exportDbrush,
            onDismiss = { viewModel.setShowBrushStudio(false) }
        )
    }

    // Export Dialog
    if (state.showExportDialog && state.project != null) {
        ExportDialog(
            projectTitle = state.project!!.title,
            projectDpi = state.project!!.dpi,
            onSaveToGallery = viewModel::exportToGallery,
            onSaveToSaf = viewModel::exportToSafUri,
            onShare = viewModel::createShareIntent,
            onDismiss = { viewModel.setShowExportDialog(false) }
        )
    }

    // Version History Dialog
    if (state.showVersionHistory) {
        VersionHistoryDialog(
            versions = state.versions,
            onRestore = viewModel::restoreVersion,
            onDismiss = viewModel::closeVersionHistory
        )
    }

    // Crash Recovery Dialog
    if (state.crashRecoveryAvailable) {
        AlertDialog(
            onDismissRequest = viewModel::discardCrashRecovery,
            title = { Text(strings.crashRecoveryTitle) },
            text = { Text(strings.crashRecoveryMessage) },
            confirmButton = { Button(onClick = viewModel::recoverCrashSession) { Text(strings.recover) } },
            dismissButton = { TextButton(onClick = viewModel::discardCrashRecovery) { Text(strings.discard) } }
        )
    }

    // Pending Text Layer Dialog
    state.pendingTextPos?.let { pos ->
        AlertDialog(
            onDismissRequest = { viewModel.placeTextOnLayer("", pos) },
            title = { Text(strings.addTextLayer) },
            text = {
                OutlinedTextField(value = textDialogInput, onValueChange = { textDialogInput = it }, label = { Text("Metin") })
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.placeTextOnLayer(textDialogInput, pos)
                    textDialogInput = ""
                }) { Text(strings.addTextLayer) }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.placeTextOnLayer("", pos); textDialogInput = "" }) { Text(strings.cancel) }
            }
        )
    }

    // Save Selection Dialog
    if (showSaveSelectionDialog) {
        var selName by remember { mutableStateOf("Seçim 1") }
        AlertDialog(
            onDismissRequest = { showSaveSelectionDialog = false },
            title = { Text(strings.saveSelection) },
            text = { OutlinedTextField(value = selName, onValueChange = { selName = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveCurrentSelection(selName)
                    showSaveSelectionDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveSelectionDialog = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
private fun VerticalStudioToolbar(
    tools: List<ToolType>,
    activeTool: ToolType,
    iconSizeDp: Float,
    panelOpacity: Float,
    onSelectTool: (ToolType) -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = panelOpacity),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .padding(start = 10.dp, end = 4.dp)
            .width(56.dp)
            .heightIn(max = 520.dp)
    ) {
        LazyColumn(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(tools, key = { it.id }) { tool ->
                val selected = tool == activeTool
                IconButton(
                    onClick = { onSelectTool(tool) },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .testTag("tool_${tool.id}")
                ) {
                    Icon(
                        imageVector = iconForTool(tool),
                        contentDescription = strings.toolName(tool),
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(iconSizeDp.dp)
                    )
                }
            }
        }
    }
}

private fun hasSubOptions(tool: ToolType): Boolean = tool in setOf(
    ToolType.FILL, ToolType.GRADIENT, ToolType.SELECTION,
    ToolType.TRANSFORM, ToolType.LIQUIFY, ToolType.GUIDES
)

@Composable
private fun ToolSubOptionsBar(
    state: CanvasEditorState,
    viewModel: CanvasViewModel,
    onSaveSelection: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shadowElevation = 8.dp,
        modifier = Modifier.widthIn(max = 680.dp)
    ) {
        LazyRow(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (state.activeTool) {
                ToolType.FILL -> {
                    item {
                        Text("${strings.tolerance}: ${state.fillTolerance}", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = state.fillTolerance.toFloat(),
                            valueRange = 0f..140f,
                            onValueChange = { viewModel.setFillParams(tol = it.roundToInt()) },
                            modifier = Modifier.width(120.dp)
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.fillGapClosing > 0,
                            onClick = { viewModel.setFillParams(gap = if (state.fillGapClosing > 0) 0 else 2) },
                            label = { Text(strings.closeGaps) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.fillSampleAllLayers,
                            onClick = { viewModel.setFillParams(allLayers = !state.fillSampleAllLayers) },
                            label = { Text(strings.sampleAllLayers) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.fillFromReference,
                            onClick = { viewModel.setFillParams(fromRef = !state.fillFromReference) },
                            label = { Text(strings.fillFromReference) }
                        )
                    }
                }
                ToolType.GRADIENT -> {
                    items(GradientType.entries) { gt ->
                        FilterChip(
                            selected = state.gradientType == gt,
                            onClick = { viewModel.setGradientType(gt) },
                            label = { Text(gt.name) }
                        )
                    }
                }
                ToolType.SELECTION -> {
                    items(SelectionSubTool.entries) { st ->
                        FilterChip(
                            selected = state.selectionSubTool == st,
                            onClick = { viewModel.setSelectionParams(sub = st) },
                            label = { Text(st.name) }
                        )
                    }
                    items(SelectionCombineMode.entries) { cm ->
                        FilterChip(
                            selected = state.selectionCombineMode == cm,
                            onClick = { viewModel.setSelectionParams(mode = cm) },
                            label = { Text(cm.name) }
                        )
                    }
                    item {
                        OutlinedButton(onClick = viewModel::invertSelection) { Text(strings.invertSelection) }
                    }
                    item {
                        OutlinedButton(onClick = onSaveSelection) { Text(strings.saveSelection) }
                    }
                    item {
                        OutlinedButton(onClick = viewModel::clearSelection) { Text(strings.clearSelection) }
                    }
                }
                ToolType.TRANSFORM -> {
                    items(TransformSubMode.entries) { tm ->
                        FilterChip(
                            selected = state.transformMode == tm,
                            onClick = { viewModel.setTransformMode(tm) },
                            label = { Text(tm.name) }
                        )
                    }
                    item {
                        OutlinedButton(onClick = { viewModel.updateTransformParams(flipH = true) }) { Text("Yatay Çevir") }
                    }
                    item {
                        OutlinedButton(onClick = { viewModel.updateTransformParams(flipV = true) }) { Text("Dikey Çevir") }
                    }
                    item {
                        Text("Ölçek", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = state.transformPreviewScale,
                            valueRange = 0.25f..2.5f,
                            onValueChange = { viewModel.updateTransformParams(scale = it) },
                            modifier = Modifier.width(100.dp)
                        )
                    }
                    item {
                        Text("Döndür", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = state.transformPreviewRot,
                            valueRange = -180f..180f,
                            onValueChange = { viewModel.updateTransformParams(rot = it) },
                            modifier = Modifier.width(100.dp)
                        )
                    }
                    item {
                        Button(onClick = viewModel::commitTransformSession) { Text(strings.apply) }
                    }
                }
                ToolType.LIQUIFY -> {
                    items(LiquifySubMode.entries) { lm ->
                        FilterChip(
                            selected = state.liquifyMode == lm,
                            onClick = { viewModel.setLiquifyParams(mode = lm) },
                            label = { Text(lm.name) }
                        )
                    }
                    item {
                        Text("${strings.size}: ${state.liquifyRadius.roundToInt()}", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = state.liquifyRadius,
                            valueRange = 20f..200f,
                            onValueChange = { viewModel.setLiquifyParams(radius = it) },
                            modifier = Modifier.width(110.dp)
                        )
                    }
                }
                ToolType.GUIDES -> {
                    items(GuideType.entries) { gt ->
                        FilterChip(
                            selected = state.guideType == gt,
                            onClick = { viewModel.setGuide(gt) },
                            label = { Text(gt.name) }
                        )
                    }
                    items(SymmetryMode.entries) { sm ->
                        FilterChip(
                            selected = state.symmetryMode == sm,
                            onClick = { viewModel.setSymmetry(sm) },
                            label = { Text("Sym:${sm.name}") }
                        )
                    }
                }
                else -> {}
            }
        }
    }
}

fun iconForTool(tool: ToolType): ImageVector = when (tool) {
    ToolType.BRUSH -> Icons.Filled.Brush
    ToolType.ERASER -> Icons.Filled.AutoFixNormal
    ToolType.SMUDGE -> Icons.Filled.Gesture
    ToolType.BLUR -> Icons.Filled.BlurOn
    ToolType.FILL -> Icons.Filled.FormatColorFill
    ToolType.GRADIENT -> Icons.Filled.Gradient
    ToolType.EYEDROPPER -> Icons.Filled.Colorize
    ToolType.SELECTION -> Icons.Filled.SelectAll
    ToolType.TRANSFORM -> Icons.Filled.Transform
    ToolType.LIQUIFY -> Icons.Filled.Waves
    ToolType.TEXT -> Icons.Filled.TextFields
    ToolType.SHAPES -> Icons.Filled.Category
    ToolType.GUIDES -> Icons.Filled.Straighten
    ToolType.HAND -> Icons.Filled.PanTool
}
