package com.example.ui.editor

import android.app.Application
import android.graphics.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.*
import com.example.core.settings.SettingsRepository
import com.example.data.db.AppDatabase
import com.example.data.db.ProjectEntity
import com.example.data.storage.LayerDocumentData
import com.example.data.storage.ProjectRepository
import com.example.data.storage.VersionSnapshotInfo
import com.example.studio.canvas.*
import com.example.studio.engine.ColorPaletteEngine
import com.example.studio.engine.ExportImportEngine
import com.example.studio.engine.LayerCompositor
import com.example.studio.engine.PixelToolsEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.crypto.SecretKey
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class NamedSelection(
    val id: String,
    val name: String,
    val mask: Bitmap
)

data class CanvasEditorState(
    val project: ProjectEntity? = null,
    val layers: List<LayerDocumentData> = emptyList(),
    val activeLayerId: String? = null,
    val compositeBitmap: Bitmap? = null,
    val renderRevision: Long = 0L,
    val activeTool: ToolType = ToolType.BRUSH,
    val sideButtonOverrideTool: ToolType? = null,
    val activeBrush: BrushPreset = BuiltInBrushes.defaults.first(),
    val allBrushes: List<BrushPreset> = BuiltInBrushes.defaults,
    val activeColorArgb: Int = 0xFF111827.toInt(),
    val secondaryColorArgb: Int = 0xFFFFFFFF.toInt(),
    val viewport: ViewportTransform = ViewportTransform(),
    val hoverState: HoverCursorState = HoverCursorState(),
    val focusMode: Boolean = false,
    val showLayersPanel: Boolean = false,
    val showColorPanel: Boolean = false,
    val showBrushStudio: Boolean = false,
    val showExportDialog: Boolean = false,
    val showVersionHistory: Boolean = false,
    val versions: List<VersionSnapshotInfo> = emptyList(),
    val radialMenuPos: Pair<Float, Float>? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val statusToast: String? = null,
    val crashRecoveryAvailable: Boolean = false,
    val memoryBudget: LayerMemoryBudget? = null,
    val layerLimitWarning: Boolean = false,
    // Tool sub-settings
    val fillTolerance: Int = 36,
    val fillGapClosing: Int = 1,
    val fillSampleAllLayers: Boolean = false,
    val fillFromReference: Boolean = false,
    val gradientType: GradientType = GradientType.LINEAR,
    val selectionSubTool: SelectionSubTool = SelectionSubTool.RECTANGLE,
    val selectionCombineMode: SelectionCombineMode = SelectionCombineMode.REPLACE,
    val selectionFeather: Int = 0,
    val selectionMask: Bitmap? = null,
    val savedSelections: List<NamedSelection> = emptyList(),
    val transformMode: TransformSubMode = TransformSubMode.FREE,
    val liquifyMode: LiquifySubMode = LiquifySubMode.PUSH,
    val liquifyRadius: Float = 80f,
    val liquifyStrength: Float = 0.5f,
    val symmetryMode: SymmetryMode = SymmetryMode.NONE,
    val symmetrySlices: Int = 6,
    val guideType: GuideType = GuideType.NONE,
    val guideVanishingPoints: List<PointF> = emptyList(),
    val showGrid: Boolean = false,
    val quickShape: QuickShapeResult? = null,
    val eyedropperLoupe: Triple<Float, Float, Int>? = null,
    // Reference floating window
    val showReferenceWindow: Boolean = false,
    val referenceBitmap: Bitmap? = null,
    // Palettes
    val palettes: List<Pair<String, Pair<String, List<Int>>>> = emptyList(),
    // Text tool draft
    val pendingTextPos: PointF? = null,
    // Active selection path preview
    val activeSelectionPoints: List<PointF> = emptyList(),
    // Gradient drag preview
    val gradientDragLine: Pair<PointF, PointF>? = null,
    // Mesh warp control points (4x4 = 16 points)
    val transformMeshPoints: List<PointF>? = null,
    val transformPreviewOffset: PointF = PointF(0f, 0f),
    val transformPreviewScale: Float = 1f,
    val transformPreviewRot: Float = 0f,
    val transformPreviewSkewX: Float = 0f
) {
    val effectiveTool: ToolType
        get() = sideButtonOverrideTool ?: activeTool
}

class CanvasViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    val projectRepo = ProjectRepository(application, db)
    val settingsRepo = SettingsRepository(application)

    private val _state = MutableStateFlow(CanvasEditorState())
    val state: StateFlow<CanvasEditorState> = _state.asStateFlow()

    private val brushEngine = BrushEngine()
    private val stabilizer = StrokeStabilizer()
    private val undoManager = UndoRedoManager(100)
    private var currentDiffRecorder: TileDiffRecorder? = null
    private var currentStrokeRawPoints = mutableListOf<StylusPoint>()
    private var lastStylusPoint: StylusPoint? = null
    private var encryptionKey: SecretKey? = null
    private var autoSaveJob: Job? = null
    private var dirtySinceLastSave = false
    private var surfaceWidth = 1280
    private var surfaceHeight = 800

    private val mainHandler = Handler(Looper.getMainLooper())
    private var quickShapeIdleRunnable: Runnable? = null
    private var isDrawingStroke = false
    private var quickShapeTriggeredThisStroke = false

    // Transform working snapshot
    private var transformBackupBitmap: Bitmap? = null
    private var activeTransformLayerId: String? = null

    init {
        viewModelScope.launch {
            projectRepo.customBrushes.collect { list ->
                val custom = list.mapNotNull { ProjectRepository.deserializeBrush(it.jsonPayload) }
                _state.update { it.copy(allBrushes = BuiltInBrushes.defaults + custom) }
            }
        }
        viewModelScope.launch {
            projectRepo.palettes.collect { list ->
                val parsed = list.map { ent ->
                    val arr = JSONArray(ent.colorsJson)
                    val cols = (0 until arr.length()).map { idx -> arr.getInt(idx) }
                    ent.id to (ent.name to cols)
                }
                _state.update { it.copy(palettes = parsed) }
            }
        }
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { s ->
                undoManager.setMaxSteps(s.maxUndoSteps)
                restartAutoSave(s.autoSaveIntervalSec)
            }
        }
    }

    fun openProject(projectId: String, key: SecretKey?) {
        encryptionKey = key
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Proje yükleniyor...") }
            val bundle = projectRepo.loadProjectBundle(projectId, key, fromRecovery = false)
            if (bundle != null) {
                applyLoadedBundle(bundle)
                if (bundle.project.hasDirtyRecovery) {
                    _state.update { it.copy(crashRecoveryAvailable = true) }
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = null) }
        }
    }

    fun recoverCrashSession() {
        val proj = _state.value.project ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, crashRecoveryAvailable = false) }
            val recovered = projectRepo.loadProjectBundle(proj.id, encryptionKey, fromRecovery = true)
            if (recovered != null) {
                applyLoadedBundle(recovered)
                dirtySinceLastSave = true
            }
            _state.update { it.copy(isBusy = false) }
        }
    }

    fun discardCrashRecovery() {
        val proj = _state.value.project ?: return
        viewModelScope.launch {
            projectRepo.clearRecoveryFlag(proj.id)
            _state.update { it.copy(crashRecoveryAvailable = false) }
        }
    }

    private fun applyLoadedBundle(bundle: com.example.data.storage.LoadedProjectBundle) {
        val w = bundle.project.widthPx
        val h = bundle.project.heightPx
        val comp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        LayerCompositor.composite(w, h, bundle.project.bgColorArgb.toInt(), true, bundle.layers, comp)
        undoManager.clear()
        val budget = computeLayerMemoryBudget(getApplication(), w, h)
        val fitZoom = computeFitZoom(w, h, surfaceWidth, surfaceHeight)
        val vp = listOf(PointF(w * 0.5f, h * 0.5f), PointF(w * 0.15f, h * 0.45f), PointF(w * 0.85f, h * 0.45f))
        _state.update {
            it.copy(
                project = bundle.project,
                layers = bundle.layers,
                activeLayerId = bundle.activeLayerId ?: bundle.layers.firstOrNull()?.id,
                compositeBitmap = comp,
                renderRevision = it.renderRevision + 1L,
                viewport = ViewportTransform(zoom = fitZoom),
                memoryBudget = budget,
                layerLimitWarning = bundle.layers.size >= budget.hardWarnThreshold,
                guideVanishingPoints = vp,
                canUndo = false,
                canRedo = false
            )
        }
    }

    fun onSurfaceMeasured(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val firstMeasure = surfaceWidth != w || surfaceHeight != h
        surfaceWidth = w
        surfaceHeight = h
        if (firstMeasure && _state.value.project != null && _state.value.viewport.panX == 0f && _state.value.viewport.panY == 0f) {
            fitCanvas()
        }
    }

    private fun computeFitZoom(cw: Int, ch: Int, vw: Int, vh: Int): Float {
        if (cw <= 0 || ch <= 0 || vw <= 0 || vh <= 0) return 1f
        return min(vw * 0.86f / cw, vh * 0.86f / ch).coerceIn(0.05f, 4f)
    }

    fun fitCanvas() {
        val proj = _state.value.project ?: return
        val z = computeFitZoom(proj.widthPx, proj.heightPx, surfaceWidth, surfaceHeight)
        _state.update { it.copy(viewport = ViewportTransform(zoom = z)) }
    }

    fun toggleMirrorView() {
        _state.update { it.copy(viewport = it.viewport.copy(mirrorX = !it.viewport.mirrorX)) }
    }

    fun updateViewport(vp: ViewportTransform) {
        _state.update { it.copy(viewport = vp) }
    }

    fun updateHover(hover: HoverCursorState) {
        _state.update { it.copy(hoverState = hover) }
    }

    fun toggleFocusMode() {
        _state.update { it.copy(focusMode = !it.focusMode) }
    }

    fun toggleLayersPanel() {
        _state.update { it.copy(showLayersPanel = !it.showLayersPanel, showColorPanel = false) }
    }

    fun toggleColorPanel() {
        _state.update { it.copy(showColorPanel = !it.showColorPanel, showLayersPanel = false) }
    }

    fun setShowBrushStudio(show: Boolean) {
        _state.update { it.copy(showBrushStudio = show) }
    }

    fun setShowExportDialog(show: Boolean) {
        _state.update { it.copy(showExportDialog = show) }
    }

    fun openVersionHistory() {
        val proj = _state.value.project ?: return
        viewModelScope.launch {
            val vers = projectRepo.getVersionSnapshots(proj.id)
            _state.update { it.copy(showVersionHistory = true, versions = vers) }
        }
    }

    fun closeVersionHistory() {
        _state.update { it.copy(showVersionHistory = false) }
    }

    fun restoreVersion(fileName: String) {
        val proj = _state.value.project ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, showVersionHistory = false) }
            val loaded = projectRepo.loadProjectBundle(proj.id, encryptionKey, snapshotFileName = fileName)
            if (loaded != null) applyLoadedBundle(loaded)
            _state.update { it.copy(isBusy = false, statusToast = "Sürüm geri yüklendi") }
        }
    }

    fun selectTool(tool: ToolType) {
        if (_state.value.activeTool == ToolType.TRANSFORM && tool != ToolType.TRANSFORM) {
            commitTransformSession()
        }
        _state.update {
            it.copy(
                activeTool = tool,
                quickShape = null,
                radialMenuPos = null,
                activeSelectionPoints = emptyList()
            )
        }
        if (tool == ToolType.TRANSFORM) {
            beginTransformSession()
        }
    }

    fun handleSideButton(held: Boolean, configuredAction: StylusButtonAction) {
        if (configuredAction == StylusButtonAction.UNDO) {
            if (held) undo()
            return
        }
        val overrideTool = if (held) {
            when (configuredAction) {
                StylusButtonAction.EYEDROPPER -> ToolType.EYEDROPPER
                StylusButtonAction.ERASER -> ToolType.ERASER
                StylusButtonAction.HAND -> ToolType.HAND
                StylusButtonAction.UNDO -> null
            }
        } else null
        _state.update { it.copy(sideButtonOverrideTool = overrideTool) }
    }

    fun handleMultiFingerTap(pointerCount: Int, settings: AppSettings) {
        val action = when (pointerCount) {
            2 -> settings.twoFingerTapAction
            3 -> settings.threeFingerTapAction
            4 -> settings.fourFingerTapAction
            else -> GestureAction.NONE
        }
        when (action) {
            GestureAction.UNDO -> undo()
            GestureAction.REDO -> redo()
            GestureAction.FOCUS_MODE -> toggleFocusMode()
            GestureAction.EYEDROPPER -> selectTool(ToolType.EYEDROPPER)
            GestureAction.CLEAR_LAYER -> clearActiveLayer()
            GestureAction.QUICK_MENU -> _state.update { it.copy(radialMenuPos = (surfaceWidth * 0.5f) to (surfaceHeight * 0.5f)) }
            GestureAction.FIT_CANVAS -> fitCanvas()
            GestureAction.NONE -> {}
        }
    }

    fun showRadialMenuAt(x: Float, y: Float) {
        _state.update { it.copy(radialMenuPos = x to y) }
    }

    fun dismissRadialMenu() {
        _state.update { it.copy(radialMenuPos = null) }
    }

    fun selectBrush(brush: BrushPreset) {
        _state.update { it.copy(activeBrush = brush) }
    }

    fun updateActiveBrush(transform: (BrushPreset) -> BrushPreset) {
        _state.update { st ->
            val updated = transform(st.activeBrush)
            st.copy(activeBrush = updated)
        }
    }

    fun adjustBrushSizeBy(delta: Float) {
        updateActiveBrush { it.copy(size = (it.size + delta).coerceIn(1f, 300f)) }
    }

    fun saveBrushAsCustom(brush: BrushPreset) {
        val custom = brush.copy(id = UUID.randomUUID().toString(), isCustom = true)
        viewModelScope.launch {
            projectRepo.saveCustomBrush(custom)
            _state.update { it.copy(activeBrush = custom, statusToast = "${custom.name} kaydedildi") }
        }
    }

    fun setActiveColor(argb: Int) {
        _state.update { it.copy(activeColorArgb = argb) }
        viewModelScope.launch {
            settingsRepo.update { s ->
                val rec = (listOf(argb) + s.recentColors.filter { it != argb }).take(16)
                s.copy(recentColors = rec)
            }
        }
    }

    // --- Stylus / Canvas Drawing Lifecycle ---
    fun onStrokeStart(pt: StylusPoint, isEraserNib: Boolean) {
        val st = _state.value
        val tool = if (isEraserNib) ToolType.ERASER else st.effectiveTool

        when (tool) {
            ToolType.BRUSH, ToolType.ERASER, ToolType.SMUDGE, ToolType.BLUR -> {
                val layer = getEditableActiveLayer() ?: return
                val bmp = layer.bitmap ?: return
                isDrawingStroke = true
                quickShapeTriggeredThisStroke = false
                currentDiffRecorder = TileDiffRecorder(layer.id, bmp)
                stabilizer.reset()
                currentStrokeRawPoints.clear()
                currentStrokeRawPoints.add(pt)
                val snapped = applyGuideSnap(pt, st)
                val filtered = stabilizer.filter(snapped, st.activeBrush)
                lastStylusPoint = filtered
                brushEngine.drawStrokeSegment(
                    targetBitmap = bmp,
                    from = filtered,
                    to = filtered,
                    brush = st.activeBrush,
                    colorArgb = st.activeColorArgb,
                    isEraser = tool == ToolType.ERASER,
                    isSmudge = tool == ToolType.SMUDGE,
                    isBlur = tool == ToolType.BLUR,
                    alphaLock = layer.alphaLock,
                    selectionMask = st.selectionMask,
                    symmetryMode = st.symmetryMode,
                    radialSlices = st.symmetrySlices,
                    diffRecorder = currentDiffRecorder
                )
                recomposite()
            }
            ToolType.EYEDROPPER -> {
                sampleColorAt(pt.x, pt.y)
            }
            ToolType.FILL -> {
                performFloodFillAt(pt.x.toInt(), pt.y.toInt())
            }
            ToolType.GRADIENT -> {
                val p = PointF(pt.x, pt.y)
                _state.update { it.copy(gradientDragLine = p to p) }
            }
            ToolType.SELECTION -> {
                if (st.selectionSubTool == SelectionSubTool.MAGIC_WAND || st.selectionSubTool == SelectionSubTool.COLOR_RANGE) {
                    applySelectionFromPoints(listOf(PointF(pt.x, pt.y)))
                } else {
                    _state.update { it.copy(activeSelectionPoints = listOf(PointF(pt.x, pt.y))) }
                }
            }
            ToolType.LIQUIFY -> {
                val layer = getEditableActiveLayer() ?: return
                val bmp = layer.bitmap ?: return
                currentDiffRecorder = TileDiffRecorder(layer.id, bmp)
                lastStylusPoint = pt
            }
            ToolType.TEXT -> {
                _state.update { it.copy(pendingTextPos = PointF(pt.x, pt.y)) }
            }
            ToolType.SHAPES -> {
                currentStrokeRawPoints.clear()
                currentStrokeRawPoints.add(pt)
            }
            ToolType.TRANSFORM -> {
                lastStylusPoint = pt
            }
            ToolType.GUIDES, ToolType.HAND -> {}
        }
    }

    fun onStrokeMove(pt: StylusPoint, isEraserNib: Boolean) {
        val st = _state.value
        val tool = if (isEraserNib) ToolType.ERASER else st.effectiveTool

        when (tool) {
            ToolType.BRUSH, ToolType.ERASER, ToolType.SMUDGE, ToolType.BLUR -> {
                if (!isDrawingStroke || quickShapeTriggeredThisStroke) return
                val layer = getEditableActiveLayer() ?: return
                val bmp = layer.bitmap ?: return
                currentStrokeRawPoints.add(pt)

                // QuickShape stationary hold detection (for Brush tool)
                if (tool == ToolType.BRUSH && currentStrokeRawPoints.size >= 8) {
                    scheduleQuickShapeCheck(pt)
                }

                val snapped = applyGuideSnap(pt, st)
                val filtered = stabilizer.filter(snapped, st.activeBrush)
                val prev = lastStylusPoint ?: filtered
                brushEngine.drawStrokeSegment(
                    targetBitmap = bmp,
                    from = prev,
                    to = filtered,
                    brush = st.activeBrush,
                    colorArgb = st.activeColorArgb,
                    isEraser = tool == ToolType.ERASER,
                    isSmudge = tool == ToolType.SMUDGE,
                    isBlur = tool == ToolType.BLUR,
                    alphaLock = layer.alphaLock,
                    selectionMask = st.selectionMask,
                    symmetryMode = st.symmetryMode,
                    radialSlices = st.symmetrySlices,
                    diffRecorder = currentDiffRecorder
                )
                lastStylusPoint = filtered
                // Recomposite throttled during move (GL front buffer shows instant ink!)
                if (currentStrokeRawPoints.size % 6 == 0) recomposite()
            }
            ToolType.EYEDROPPER -> {
                sampleColorAt(pt.x, pt.y)
            }
            ToolType.GRADIENT -> {
                val start = st.gradientDragLine?.first ?: PointF(pt.x, pt.y)
                _state.update { it.copy(gradientDragLine = start to PointF(pt.x, pt.y)) }
            }
            ToolType.SELECTION -> {
                if (st.selectionSubTool != SelectionSubTool.MAGIC_WAND && st.selectionSubTool != SelectionSubTool.COLOR_RANGE) {
                    _state.update { it.copy(activeSelectionPoints = it.activeSelectionPoints + PointF(pt.x, pt.y)) }
                }
            }
            ToolType.LIQUIFY -> {
                val layer = getEditableActiveLayer() ?: return
                val bmp = layer.bitmap ?: return
                val prev = lastStylusPoint ?: pt
                PixelToolsEngine.applyLiquify(
                    bitmap = bmp,
                    mode = st.liquifyMode,
                    cx = pt.x,
                    cy = pt.y,
                    dx = pt.x - prev.x,
                    dy = pt.y - prev.y,
                    radius = st.liquifyRadius,
                    strength = st.liquifyStrength,
                    diffRecorder = currentDiffRecorder
                )
                lastStylusPoint = pt
                recomposite()
            }
            ToolType.TRANSFORM -> {
                val prev = lastStylusPoint ?: pt
                val dx = pt.x - prev.x
                val dy = pt.y - prev.y
                _state.update {
                    it.copy(
                        transformPreviewOffset = PointF(
                            it.transformPreviewOffset.x + dx,
                            it.transformPreviewOffset.y + dy
                        )
                    )
                }
                previewTransformLive()
                lastStylusPoint = pt
            }
            ToolType.SHAPES -> {
                currentStrokeRawPoints.add(pt)
            }
            else -> {}
        }
    }

    fun onStrokeEnd(isEraserNib: Boolean) {
        cancelQuickShapeCheck()
        val st = _state.value
        val tool = if (isEraserNib) ToolType.ERASER else st.effectiveTool

        when (tool) {
            ToolType.BRUSH, ToolType.ERASER, ToolType.SMUDGE, ToolType.BLUR -> {
                isDrawingStroke = false
                if (!quickShapeTriggeredThisStroke) {
                    currentDiffRecorder?.finish()?.let { diff ->
                        undoManager.push(diff)
                        dirtySinceLastSave = true
                    }
                }
                currentDiffRecorder = null
                recomposite()
                updateUndoFlags()
                triggerRecoverySnapshotAsync()
            }
            ToolType.EYEDROPPER -> {
                _state.update { it.copy(eyedropperLoupe = null) }
            }
            ToolType.GRADIENT -> {
                val line = st.gradientDragLine ?: return
                _state.update { it.copy(gradientDragLine = null) }
                val layer = getEditableActiveLayer() ?: return
                val bmp = layer.bitmap ?: return
                val rec = TileDiffRecorder(layer.id, bmp)
                PixelToolsEngine.applyGradient(
                    targetBitmap = bmp,
                    type = st.gradientType,
                    startX = line.first.x, startY = line.first.y,
                    endX = line.second.x, endY = line.second.y,
                    colorStart = st.activeColorArgb,
                    colorEnd = st.secondaryColorArgb,
                    selectionMask = st.selectionMask,
                    diffRecorder = rec
                )
                rec.finish()?.let { undoManager.push(it); dirtySinceLastSave = true }
                recomposite()
                updateUndoFlags()
            }
            ToolType.SELECTION -> {
                if (st.activeSelectionPoints.size >= 2) {
                    applySelectionFromPoints(st.activeSelectionPoints)
                }
                _state.update { it.copy(activeSelectionPoints = emptyList()) }
            }
            ToolType.LIQUIFY -> {
                currentDiffRecorder?.finish()?.let { diff ->
                    undoManager.push(diff)
                    dirtySinceLastSave = true
                }
                currentDiffRecorder = null
                recomposite()
                updateUndoFlags()
            }
            ToolType.SHAPES -> {
                if (currentStrokeRawPoints.size >= 2) {
                    val f = currentStrokeRawPoints.first()
                    val l = currentStrokeRawPoints.last()
                    val shape = QuickShapeResult(
                        type = QuickShapeType.RECTANGLE,
                        start = PointF(min(f.x, l.x), min(f.y, l.y)),
                        end = PointF(max(f.x, l.x), max(f.y, l.y)),
                        center = PointF((f.x + l.x) * 0.5f, (f.y + l.y) * 0.5f),
                        radiusX = kotlin.math.abs(l.x - f.x) * 0.5f,
                        radiusY = kotlin.math.abs(l.y - f.y) * 0.5f,
                        rotationDeg = 0f,
                        polygonPoints = listOf(
                            PointF(min(f.x, l.x), min(f.y, l.y)),
                            PointF(max(f.x, l.x), min(f.y, l.y)),
                            PointF(max(f.x, l.x), max(f.y, l.y)),
                            PointF(min(f.x, l.x), max(f.y, l.y))
                        )
                    )
                    _state.update { it.copy(quickShape = shape) }
                }
            }
            else -> {}
        }
    }

    fun onStrokeCancel() {
        cancelQuickShapeCheck()
        isDrawingStroke = false
        currentDiffRecorder?.finish()?.let { diff ->
            val bmp = getEditableActiveLayer()?.bitmap
            if (bmp != null) UndoRedoManager.applyPatches(bmp, diff.patches, useAfter = false)
        }
        currentDiffRecorder = null
        recomposite()
    }

    private fun scheduleQuickShapeCheck(anchorPt: StylusPoint) {
        cancelQuickShapeCheck()
        val r = Runnable {
            if (!isDrawingStroke || currentStrokeRawPoints.size < 8) return@Runnable
            val latest = currentStrokeRawPoints.last()
            if (hypot(latest.x - anchorPt.x, latest.y - anchorPt.y) < 10f) {
                val detected = QuickShapeDetector.detect(currentStrokeRawPoints)
                if (detected != null) {
                    quickShapeTriggeredThisStroke = true
                    isDrawingStroke = false
                    // Revert the freehand stroke and display editable QuickShape overlay!
                    currentDiffRecorder?.finish()?.let { diff ->
                        val bmp = getEditableActiveLayer()?.bitmap
                        if (bmp != null) UndoRedoManager.applyPatches(bmp, diff.patches, useAfter = false)
                    }
                    currentDiffRecorder = null
                    recomposite()
                    _state.update { it.copy(quickShape = detected) }
                }
            }
        }
        quickShapeIdleRunnable = r
        mainHandler.postDelayed(r, 440L)
    }

    private fun cancelQuickShapeCheck() {
        quickShapeIdleRunnable?.let { mainHandler.removeCallbacks(it) }
        quickShapeIdleRunnable = null
    }

    fun updateQuickShape(shape: QuickShapeResult) {
        _state.update { it.copy(quickShape = shape) }
    }

    fun commitQuickShape() {
        val st = _state.value
        val shape = st.quickShape ?: return
        val layer = getEditableActiveLayer() ?: return
        val bmp = layer.bitmap ?: return
        val rec = TileDiffRecorder(layer.id, bmp)
        brushEngine.drawQuickShape(bmp, shape, st.activeBrush, st.activeColorArgb, layer.alphaLock, rec)
        rec.finish()?.let { undoManager.push(it); dirtySinceLastSave = true }
        _state.update { it.copy(quickShape = null) }
        recomposite()
        updateUndoFlags()
    }

    fun cancelQuickShape() {
        _state.update { it.copy(quickShape = null) }
    }

    private fun applyGuideSnap(pt: StylusPoint, st: CanvasEditorState): StylusPoint {
        val proj = st.project ?: return pt
        val cx = proj.widthPx * 0.5f
        val cy = proj.heightPx * 0.5f
        return when (st.guideType) {
            GuideType.RULER -> pt.copy(y = cy)
            GuideType.CIRCLE -> {
                val r = min(proj.widthPx, proj.heightPx) * 0.3f
                val ang = kotlin.math.atan2((pt.y - cy).toDouble(), (pt.x - cx).toDouble())
                pt.copy(x = cx + (r * kotlin.math.cos(ang)).toFloat(), y = cy + (r * kotlin.math.sin(ang)).toFloat())
            }
            GuideType.ELLIPSE -> {
                val rx = proj.widthPx * 0.36f
                val ry = proj.heightPx * 0.22f
                val ang = kotlin.math.atan2((pt.y - cy).toDouble(), (pt.x - cx).toDouble())
                pt.copy(x = cx + (rx * kotlin.math.cos(ang)).toFloat(), y = cy + (ry * kotlin.math.sin(ang)).toFloat())
            }
            else -> pt
        }
    }

    private fun sampleColorAt(x: Float, y: Float) {
        val comp = _state.value.compositeBitmap ?: return
        val px = x.toInt().coerceIn(0, comp.width - 1)
        val py = y.toInt().coerceIn(0, comp.height - 1)
        val sampled = comp.getPixel(px, py)
        setActiveColor(sampled)
        _state.update { it.copy(eyedropperLoupe = Triple(x, y, sampled)) }
    }

    private fun performFloodFillAt(x: Int, y: Int) {
        val st = _state.value
        val layer = getEditableActiveLayer() ?: return
        val bmp = layer.bitmap ?: return
        val refLayer = st.layers.firstOrNull { it.type == LayerType.REFERENCE && it.bitmap != null }
        val boundaryBmp = when {
            st.fillFromReference && refLayer?.bitmap != null -> refLayer.bitmap
            st.fillSampleAllLayers && st.compositeBitmap != null -> st.compositeBitmap
            else -> bmp
        }
        viewModelScope.launch(Dispatchers.Default) {
            _state.update { it.copy(isBusy = true, busyMessage = "Boyanıyor...") }
            val rec = TileDiffRecorder(layer.id, bmp)
            PixelToolsEngine.floodFill(
                targetBitmap = bmp,
                boundaryBitmap = boundaryBmp,
                startX = x,
                startY = y,
                fillColor = st.activeColorArgb,
                tolerance = st.fillTolerance,
                gapClosingPx = st.fillGapClosing,
                selectionMask = st.selectionMask,
                diffRecorder = rec
            )
            rec.finish()?.let { undoManager.push(it); dirtySinceLastSave = true }
            withContext(Dispatchers.Main) {
                _state.update { it.copy(isBusy = false, busyMessage = null) }
                recomposite()
                updateUndoFlags()
            }
        }
    }

    private fun applySelectionFromPoints(points: List<PointF>) {
        val st = _state.value
        val proj = st.project ?: return
        val source = st.compositeBitmap ?: getEditableActiveLayer()?.bitmap
        val mask = PixelToolsEngine.buildShapeSelectionMask(
            width = proj.widthPx,
            height = proj.heightPx,
            existingMask = st.selectionMask,
            combineMode = st.selectionCombineMode,
            subTool = st.selectionSubTool,
            points = points,
            sampleSource = source,
            tolerance = st.fillTolerance,
            featherPx = st.selectionFeather
        )
        _state.update { it.copy(selectionMask = mask) }
    }

    fun invertSelection() {
        val mask = _state.value.selectionMask ?: return
        _state.update { it.copy(selectionMask = PixelToolsEngine.invertSelectionMask(mask)) }
    }

    fun clearSelection() {
        _state.update { it.copy(selectionMask = null, activeSelectionPoints = emptyList()) }
    }

    fun saveCurrentSelection(name: String) {
        val mask = _state.value.selectionMask ?: return
        val saved = NamedSelection(UUID.randomUUID().toString(), name.ifBlank { "Seçim" }, mask.copy(Bitmap.Config.ARGB_8888, false))
        _state.update { it.copy(savedSelections = it.savedSelections + saved, statusToast = "Seçim kaydedildi") }
    }

    fun loadSavedSelection(id: String) {
        val found = _state.value.savedSelections.firstOrNull { it.id == id } ?: return
        _state.update { it.copy(selectionMask = found.mask.copy(Bitmap.Config.ARGB_8888, true)) }
    }

    // --- Transform & Mesh Warp ---
    private fun beginTransformSession() {
        val layer = getEditableActiveLayer() ?: return
        val bmp = layer.bitmap ?: return
        transformBackupBitmap?.recycle()
        transformBackupBitmap = bmp.copy(Bitmap.Config.ARGB_8888, false)
        activeTransformLayerId = layer.id
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val mesh = mutableListOf<PointF>()
        for (row in 0..3) {
            for (col in 0..3) {
                mesh.add(PointF(w * col / 3f, h * row / 3f))
            }
        }
        _state.update {
            it.copy(
                transformMeshPoints = mesh,
                transformPreviewOffset = PointF(0f, 0f),
                transformPreviewScale = 1f,
                transformPreviewRot = 0f,
                transformPreviewSkewX = 0f
            )
        }
    }

    fun updateTransformParams(scale: Float? = null, rot: Float? = null, skewX: Float? = null, flipH: Boolean = false, flipV: Boolean = false) {
        val backup = transformBackupBitmap ?: return
        val layer = _state.value.layers.firstOrNull { it.id == activeTransformLayerId } ?: return
        val bmp = layer.bitmap ?: return
        if (flipH || flipV) {
            val m = Matrix().apply {
                setScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f, bmp.width * 0.5f, bmp.height * 0.5f)
            }
            PixelToolsEngine.applyTransformToBitmap(backup, bmp, m, null, null)
            transformBackupBitmap?.recycle()
            transformBackupBitmap = bmp.copy(Bitmap.Config.ARGB_8888, false)
            recomposite()
            return
        }
        _state.update {
            it.copy(
                transformPreviewScale = scale ?: it.transformPreviewScale,
                transformPreviewRot = rot ?: it.transformPreviewRot,
                transformPreviewSkewX = skewX ?: it.transformPreviewSkewX
            )
        }
        previewTransformLive()
    }

    fun updateMeshPoint(index: Int, pt: PointF) {
        val current = _state.value.transformMeshPoints?.toMutableList() ?: return
        if (index !in current.indices) return
        current[index] = pt
        _state.update { it.copy(transformMeshPoints = current) }
        previewTransformLive()
    }

    private fun previewTransformLive() {
        val st = _state.value
        val backup = transformBackupBitmap ?: return
        val layer = st.layers.firstOrNull { it.id == activeTransformLayerId } ?: return
        val bmp = layer.bitmap ?: return
        if (st.transformMode == TransformSubMode.MESH_WARP) {
            PixelToolsEngine.applyTransformToBitmap(backup, bmp, Matrix(), st.transformMeshPoints, null)
        } else {
            val cx = bmp.width * 0.5f
            val cy = bmp.height * 0.5f
            val m = Matrix().apply {
                postTranslate(-cx, -cy)
                postScale(st.transformPreviewScale, st.transformPreviewScale)
                postSkew(st.transformPreviewSkewX, 0f)
                postRotate(st.transformPreviewRot)
                postTranslate(cx + st.transformPreviewOffset.x, cy + st.transformPreviewOffset.y)
            }
            PixelToolsEngine.applyTransformToBitmap(backup, bmp, m, null, null)
        }
        recomposite()
    }

    fun commitTransformSession() {
        val backup = transformBackupBitmap ?: return
        val layerId = activeTransformLayerId ?: return
        val layer = _state.value.layers.firstOrNull { it.id == layerId } ?: return
        val bmp = layer.bitmap ?: return
        // Record full diff between backup and transformed bmp
        val rec = TileDiffRecorder(layer.id, backup.copy(Bitmap.Config.ARGB_8888, true))
        val tempRec = TileDiffRecorder(layer.id, backup)
        tempRec.markFullBitmapDirty()
        // Swap pixels via patch
        val w = bmp.width
        val h = bmp.height
        val before = IntArray(w * h)
        val after = IntArray(w * h)
        backup.getPixels(before, 0, w, 0, 0, w, h)
        bmp.getPixels(after, 0, w, 0, 0, w, h)
        if (!before.contentEquals(after)) {
            undoManager.push(UndoAction.PixelDiff(layer.id, listOf(TilePatch(0, 0, w, h, before, after))))
            dirtySinceLastSave = true
        }
        backup.recycle()
        transformBackupBitmap = null
        activeTransformLayerId = null
        _state.update { it.copy(transformMeshPoints = null) }
        updateUndoFlags()
    }

    // --- Undo / Redo ---
    fun undo() {
        val action = undoManager.popUndo() ?: return
        applyUndoAction(action, isRedo = false)
    }

    fun redo() {
        val action = undoManager.popRedo() ?: return
        applyUndoAction(action, isRedo = true)
    }

    private fun applyUndoAction(action: UndoAction, isRedo: Boolean) {
        when (action) {
            is UndoAction.PixelDiff -> {
                val target = _state.value.layers.firstOrNull { it.id == action.layerId }?.bitmap
                if (target != null) {
                    UndoRedoManager.applyPatches(target, action.patches, useAfter = isRedo)
                    dirtySinceLastSave = true
                    recomposite()
                }
            }
            is UndoAction.LayerSnapshotReplace -> {}
        }
        updateUndoFlags()
    }

    private fun updateUndoFlags() {
        _state.update { it.copy(canUndo = undoManager.canUndo(), canRedo = undoManager.canRedo()) }
    }

    // --- Layers Operations ---
    private fun getEditableActiveLayer(): LayerDocumentData? {
        val st = _state.value
        val active = st.layers.firstOrNull { it.id == st.activeLayerId } ?: return null
        if (active.locked || active.type == LayerType.FOLDER || active.type == LayerType.ADJUSTMENT) return null
        return active
    }

    fun selectLayer(id: String) {
        _state.update { it.copy(activeLayerId = id) }
    }

    fun addLayer(type: LayerType = LayerType.RASTER, name: String? = null) {
        val st = _state.value
        val proj = st.project ?: return
        val newId = UUID.randomUUID().toString()
        val bmp = if (type == LayerType.RASTER || type == LayerType.REFERENCE) {
            Bitmap.createBitmap(proj.widthPx, proj.heightPx, Bitmap.Config.ARGB_8888)
        } else null

        val layer = LayerDocumentData(
            id = newId,
            name = name ?: when (type) {
                LayerType.RASTER -> "Katman ${st.layers.size + 1}"
                LayerType.FOLDER -> "Klasör"
                LayerType.TEXT -> "Metin Katmanı"
                LayerType.ADJUSTMENT -> "Ayarlama"
                LayerType.FILL -> "Dolgu Katmanı"
                LayerType.REFERENCE -> "Referans Katmanı"
            },
            type = type,
            blendMode = BlendModeType.NORMAL,
            opacity = 1f,
            visible = true,
            locked = false,
            alphaLock = false,
            clippingMask = false,
            hasMask = false,
            fillColorArgb = st.activeColorArgb,
            textColorArgb = st.activeColorArgb,
            bitmap = bmp
        )
        val next = listOf(layer) + st.layers
        val warn = st.memoryBudget?.let { next.size >= it.hardWarnThreshold } ?: false
        _state.update { it.copy(layers = next, activeLayerId = newId, layerLimitWarning = warn) }
        recomposite()
        dirtySinceLastSave = true
    }

    fun placeTextOnLayer(text: String, pos: PointF) {
        if (text.isBlank()) {
            _state.update { it.copy(pendingTextPos = null) }
            return
        }
        val st = _state.value
        val newId = UUID.randomUUID().toString()
        val layer = LayerDocumentData(
            id = newId,
            name = text.take(16),
            type = LayerType.TEXT,
            blendMode = BlendModeType.NORMAL,
            opacity = 1f,
            visible = true,
            locked = false,
            alphaLock = false,
            clippingMask = false,
            hasMask = false,
            textContent = text,
            textSize = st.activeBrush.size.coerceAtLeast(24f) * 2f,
            textColorArgb = st.activeColorArgb,
            textX = pos.x,
            textY = pos.y
        )
        _state.update { it.copy(layers = listOf(layer) + it.layers, activeLayerId = newId, pendingTextPos = null) }
        recomposite()
        dirtySinceLastSave = true
    }

    fun updateLayer(layerId: String, transform: (LayerDocumentData) -> LayerDocumentData) {
        _state.update { st ->
            st.copy(layers = st.layers.map { if (it.id == layerId) transform(it) else it })
        }
        recomposite()
        dirtySinceLastSave = true
    }

    fun toggleLayerMask(layerId: String) {
        val proj = _state.value.project ?: return
        updateLayer(layerId) { l ->
            if (l.hasMask) {
                l.copy(hasMask = false)
            } else {
                val m = Bitmap.createBitmap(proj.widthPx, proj.heightPx, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.WHITE)
                }
                l.copy(hasMask = true, maskBitmap = m)
            }
        }
    }

    fun duplicateLayer(layerId: String) {
        val st = _state.value
        val idx = st.layers.indexOfFirst { it.id == layerId }
        if (idx < 0) return
        val src = st.layers[idx]
        val copy = src.copy(
            id = UUID.randomUUID().toString(),
            name = "${src.name} (Kopya)",
            bitmap = src.bitmap?.copy(Bitmap.Config.ARGB_8888, true),
            maskBitmap = src.maskBitmap?.copy(Bitmap.Config.ARGB_8888, true)
        )
        val next = st.layers.toMutableList().apply { add(idx, copy) }
        _state.update { it.copy(layers = next, activeLayerId = copy.id) }
        recomposite()
    }

    fun deleteLayer(layerId: String) {
        val st = _state.value
        if (st.layers.size <= 1) return
        val next = st.layers.filterNot { it.id == layerId }
        _state.update {
            it.copy(
                layers = next,
                activeLayerId = if (it.activeLayerId == layerId) next.firstOrNull()?.id else it.activeLayerId
            )
        }
        recomposite()
    }

    fun moveLayerOrder(fromIdx: Int, toIdx: Int) {
        val st = _state.value
        if (fromIdx !in st.layers.indices || toIdx !in st.layers.indices || fromIdx == toIdx) return
        val next = st.layers.toMutableList()
        val item = next.removeAt(fromIdx)
        next.add(toIdx, item)
        _state.update { it.copy(layers = next) }
        recomposite()
    }

    fun mergeDown(layerId: String) {
        val st = _state.value
        val proj = st.project ?: return
        val idx = st.layers.indexOfFirst { it.id == layerId }
        if (idx < 0 || idx + 1 >= st.layers.size) return
        val upper = st.layers[idx]
        val lower = st.layers[idx + 1]
        if (lower.bitmap == null) return
        val merged = lower.bitmap.copy(Bitmap.Config.ARGB_8888, true)
        LayerCompositor.composite(proj.widthPx, proj.heightPx, Color.TRANSPARENT, false, listOf(upper, lower), merged)
        val next = st.layers.toMutableList()
        next[idx + 1] = lower.copy(bitmap = merged)
        next.removeAt(idx)
        _state.update { it.copy(layers = next, activeLayerId = lower.id) }
        recomposite()
    }

    fun mergeVisible() {
        val st = _state.value
        val proj = st.project ?: return
        val mergedBmp = Bitmap.createBitmap(proj.widthPx, proj.heightPx, Bitmap.Config.ARGB_8888)
        LayerCompositor.composite(proj.widthPx, proj.heightPx, Color.TRANSPARENT, false, st.layers.filter { it.visible }, mergedBmp)
        val hidden = st.layers.filter { !it.visible }
        val flat = LayerDocumentData(
            id = UUID.randomUUID().toString(),
            name = "Birleştirilmiş",
            type = LayerType.RASTER,
            blendMode = BlendModeType.NORMAL,
            opacity = 1f,
            visible = true,
            locked = false,
            alphaLock = false,
            clippingMask = false,
            hasMask = false,
            bitmap = mergedBmp
        )
        _state.update { it.copy(layers = listOf(flat) + hidden, activeLayerId = flat.id) }
        recomposite()
    }

    fun clearActiveLayer() {
        val layer = getEditableActiveLayer() ?: return
        val bmp = layer.bitmap ?: return
        val rec = TileDiffRecorder(layer.id, bmp)
        rec.markFullBitmapDirty()
        bmp.eraseColor(Color.TRANSPARENT)
        rec.finish()?.let { undoManager.push(it); dirtySinceLastSave = true }
        recomposite()
        updateUndoFlags()
    }

    fun importImageAsLayer(uri: Uri) {
        val proj = _state.value.project ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Görsel içe aktarılıyor...") }
            val bmp = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)?.copy(Bitmap.Config.ARGB_8888, true)
                }
            }
            if (bmp != null) {
                val canvasBmp = Bitmap.createBitmap(proj.widthPx, proj.heightPx, Bitmap.Config.ARGB_8888)
                val scale = min(proj.widthPx.toFloat() / bmp.width, proj.heightPx.toFloat() / bmp.height)
                val dw = bmp.width * scale
                val dh = bmp.height * scale
                val left = (proj.widthPx - dw) * 0.5f
                val top = (proj.heightPx - dh) * 0.5f
                Canvas(canvasBmp).drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                bmp.recycle()
                val newLayer = LayerDocumentData(
                    id = UUID.randomUUID().toString(),
                    name = "Görsel",
                    type = LayerType.RASTER,
                    blendMode = BlendModeType.NORMAL,
                    opacity = 1f,
                    visible = true,
                    locked = false,
                    alphaLock = false,
                    clippingMask = false,
                    hasMask = false,
                    bitmap = canvasBmp
                )
                _state.update { it.copy(layers = listOf(newLayer) + it.layers, activeLayerId = newLayer.id) }
                recomposite()
                dirtySinceLastSave = true
            }
            _state.update { it.copy(isBusy = false, busyMessage = null) }
        }
    }

    fun loadReferenceImage(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                }
            }
            if (bmp != null) {
                _state.update { it.copy(referenceBitmap = bmp, showReferenceWindow = true) }
            }
        }
    }

    fun toggleReferenceWindow() {
        _state.update { it.copy(showReferenceWindow = !it.showReferenceWindow) }
    }

    // --- Tool Sub-Settings Updates ---
    fun setFillParams(tol: Int? = null, gap: Int? = null, allLayers: Boolean? = null, fromRef: Boolean? = null) {
        _state.update {
            it.copy(
                fillTolerance = tol ?: it.fillTolerance,
                fillGapClosing = gap ?: it.fillGapClosing,
                fillSampleAllLayers = allLayers ?: it.fillSampleAllLayers,
                fillFromReference = fromRef ?: it.fillFromReference
            )
        }
    }

    fun setGradientType(type: GradientType) { _state.update { it.copy(gradientType = type) } }

    fun setSelectionParams(sub: SelectionSubTool? = null, mode: SelectionCombineMode? = null, feather: Int? = null) {
        _state.update {
            it.copy(
                selectionSubTool = sub ?: it.selectionSubTool,
                selectionCombineMode = mode ?: it.selectionCombineMode,
                selectionFeather = feather ?: it.selectionFeather
            )
        }
    }

    fun setTransformMode(mode: TransformSubMode) { _state.update { it.copy(transformMode = mode) } }
    fun setLiquifyParams(mode: LiquifySubMode? = null, radius: Float? = null, strength: Float? = null) {
        _state.update {
            it.copy(
                liquifyMode = mode ?: it.liquifyMode,
                liquifyRadius = radius ?: it.liquifyRadius,
                liquifyStrength = strength ?: it.liquifyStrength
            )
        }
    }

    fun setSymmetry(mode: SymmetryMode, slices: Int = _state.value.symmetrySlices) {
        _state.update { it.copy(symmetryMode = mode, symmetrySlices = slices) }
    }

    fun setGuide(type: GuideType) {
        _state.update { it.copy(guideType = type) }
    }

    fun toggleGrid() {
        _state.update { it.copy(showGrid = !it.showGrid) }
    }

    // --- Palettes & Brush Import/Export ---
    fun extractPaletteFromComposite() {
        val comp = _state.value.compositeBitmap ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val cols = ColorPaletteEngine.extractPaletteFromBitmap(comp, 8)
            if (cols.isNotEmpty()) {
                projectRepo.savePalette(UUID.randomUUID().toString(), "Tuval Paleti", cols)
                _state.update { it.copy(statusToast = "Görselden palet çıkarıldı") }
            }
        }
    }

    fun createPalette(name: String, colors: List<Int>) {
        viewModelScope.launch {
            projectRepo.savePalette(UUID.randomUUID().toString(), name.ifBlank { "Yeni Palet" }, colors)
        }
    }

    fun importPaletteUri(uri: Uri, extHint: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
            val lower = extHint.lowercase()
            val (name, colors) = when {
                lower.endsWith("gpl") -> ColorPaletteEngine.importGpl(bytes)
                lower.endsWith("aco") -> "ACO Palet" to ColorPaletteEngine.importAco(bytes)
                lower.endsWith("ase") -> "ASE Palet" to ColorPaletteEngine.importAse(bytes)
                else -> {
                    val gpl = ColorPaletteEngine.importGpl(bytes)
                    if (gpl.second.isNotEmpty()) gpl else ("Palet" to ColorPaletteEngine.importAco(bytes))
                }
            }
            if (colors.isNotEmpty()) {
                projectRepo.savePalette(UUID.randomUUID().toString(), name, colors)
                _state.update { it.copy(statusToast = "${colors.size} renk içe aktarıldı") }
            }
        }
    }

    fun exportPaletteUri(uri: Uri, name: String, colors: List<Int>, format: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val bytes = when (format) {
                "gpl" -> ColorPaletteEngine.exportGpl(name, colors)
                "aco" -> ColorPaletteEngine.exportAco(colors)
                else -> ColorPaletteEngine.exportAse(colors)
            }
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            _state.update { it.copy(statusToast = "Palet dışa aktarıldı") }
        }
    }

    fun importDbrush(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                String(it.readBytes(), Charsets.UTF_8)
            } ?: return@launch
            val brush = ProjectRepository.deserializeBrush(raw) ?: return@launch
            projectRepo.saveCustomBrush(brush)
            _state.update { it.copy(activeBrush = brush, statusToast = "${brush.name} içe aktarıldı") }
        }
    }

    fun exportDbrush(uri: Uri, brush: BrushPreset) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = ProjectRepository.serializeBrush(brush).toByteArray(Charsets.UTF_8)
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(raw) }
            _state.update { it.copy(statusToast = "${brush.name}.dbrush dışa aktarıldı") }
        }
    }

    // --- Export ---
    fun exportToGallery(format: ExportFormat, transparentBg: Boolean, quality: Int, scalePercent: Int, dpi: Int) {
        val st = _state.value
        val proj = st.project ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Dışa aktarılıyor...") }
            val bmp = ExportImportEngine.renderExportBitmap(
                proj.widthPx, proj.heightPx, proj.bgColorArgb.toInt(), transparentBg, scalePercent, st.layers
            )
            val uri = ExportImportEngine.saveToGalleryMediaStore(getApplication(), proj.title, bmp, format, quality, dpi)
            bmp.recycle()
            _state.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    showExportDialog = false,
                    statusToast = if (uri != null) "Galeriye kaydedildi (Pictures/DBDFL Design)" else "Kaydedilemedi"
                )
            }
        }
    }

    fun exportToSafUri(uri: Uri, format: ExportFormat, transparentBg: Boolean, quality: Int, scalePercent: Int, dpi: Int) {
        val st = _state.value
        val proj = st.project ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Dışa aktarılıyor...") }
            val bmp = ExportImportEngine.renderExportBitmap(
                proj.widthPx, proj.heightPx, proj.bgColorArgb.toInt(), transparentBg, scalePercent, st.layers
            )
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    ExportImportEngine.writeExportToStream(bmp, format, quality, dpi, out)
                }
            }
            bmp.recycle()
            _state.update {
                it.copy(isBusy = false, busyMessage = null, showExportDialog = false, statusToast = "Dosya kaydedildi")
            }
        }
    }

    suspend fun createShareIntent(format: ExportFormat, transparentBg: Boolean, quality: Int, scalePercent: Int, dpi: Int): android.content.Intent? {
        val st = _state.value
        val proj = st.project ?: return null
        _state.update { it.copy(isBusy = true, busyMessage = "Paylaşım hazırlanıyor...") }
        val bmp = ExportImportEngine.renderExportBitmap(
            proj.widthPx, proj.heightPx, proj.bgColorArgb.toInt(), transparentBg, scalePercent, st.layers
        )
        val intent = ExportImportEngine.createShareIntent(getApplication(), proj.title, bmp, format, quality, dpi)
        bmp.recycle()
        _state.update { it.copy(isBusy = false, busyMessage = null, showExportDialog = false) }
        return intent
    }

    // --- Save / Auto-Save / Recovery ---
    fun saveNow(showToast: Boolean = true) {
        val st = _state.value
        val proj = st.project ?: return
        val comp = st.compositeBitmap ?: return
        viewModelScope.launch {
            if (showToast) _state.update { it.copy(isBusy = true, busyMessage = "Kaydediliyor...") }
            val thumb = createScaledThumb(comp)
            projectRepo.saveProjectBundle(proj, st.layers, st.activeLayerId, thumb, encryptionKey, createSnapshot = true, isRecoverySave = false)
            thumb.recycle()
            dirtySinceLastSave = false
            _state.update {
                it.copy(
                    isBusy = false,
                    busyMessage = null,
                    statusToast = if (showToast) "Kaydedildi" else null
                )
            }
        }
    }

    private fun triggerRecoverySnapshotAsync() {
        val st = _state.value
        val proj = st.project ?: return
        val comp = st.compositeBitmap ?: return
        viewModelScope.launch {
            val thumb = createScaledThumb(comp)
            projectRepo.saveProjectBundle(proj, st.layers, st.activeLayerId, thumb, encryptionKey, createSnapshot = false, isRecoverySave = true)
            thumb.recycle()
        }
    }

    private fun createScaledThumb(comp: Bitmap): Bitmap {
        val scale = minOf(360f / comp.width, 240f / comp.height, 1f)
        val tw = (comp.width * scale).toInt().coerceAtLeast(64)
        val th = (comp.height * scale).toInt().coerceAtLeast(64)
        return Bitmap.createScaledBitmap(comp, tw, th, true)
    }

    private fun restartAutoSave(intervalSec: Int) {
        autoSaveJob?.cancel()
        if (intervalSec <= 0) return
        autoSaveJob = viewModelScope.launch {
            while (isActive) {
                delay(intervalSec * 1000L)
                if (dirtySinceLastSave && _state.value.project != null) {
                    saveNow(showToast = false)
                }
            }
        }
    }

    fun clearToast() {
        _state.update { it.copy(statusToast = null) }
    }

    private fun recomposite() {
        val st = _state.value
        val proj = st.project ?: return
        val comp = st.compositeBitmap ?: return
        LayerCompositor.composite(proj.widthPx, proj.heightPx, proj.bgColorArgb.toInt(), true, st.layers, comp)
        _state.update { it.copy(renderRevision = it.renderRevision + 1L) }
    }

    override fun onCleared() {
        super.onCleared()
        autoSaveJob?.cancel()
        cancelQuickShapeCheck()
    }
}
