package com.example.core.model

import androidx.compose.ui.graphics.Color

enum class AppLanguage(val code: String, val label: String) {
    TR("tr", "Türkçe"),
    EN("en", "English")
}

enum class ThemeMode {
    LIGHT, DARK, AMOLED, SYSTEM
}

enum class Handedness {
    RIGHT, LEFT
}

enum class ProjectType(val id: String) {
    DRAWING("drawing"),
    DESIGN("design"),
    PRESENTATION("presentation"),
    COMIC("comic"),
    ANIMATION("animation")
}

enum class UnitType(val label: String) {
    PX("px"),
    MM("mm"),
    CM("cm"),
    INCH("inç")
}

data class CanvasPreset(
    val id: String,
    val nameTr: String,
    val nameEn: String,
    val widthPx: Int,
    val heightPx: Int,
    val dpi: Int = 300,
    val category: ProjectType = ProjectType.DRAWING
)

object DefaultPresets {
    val all = listOf(
        CanvasPreset("tab_wallpaper", "Galaxy Tab S10 FE (2304×1440)", "Galaxy Tab S10 FE (2304×1440)", 2304, 1440, 249),
        CanvasPreset("ig_post", "Instagram Gönderi (1080×1080)", "Instagram Post (1080×1080)", 1080, 1080, 72, ProjectType.DESIGN),
        CanvasPreset("ig_story", "Instagram Hikaye (1080×1920)", "Instagram Story (1080×1920)", 1080, 1920, 72, ProjectType.DESIGN),
        CanvasPreset("yt_thumb", "YouTube Küçük Resim (1280×720)", "YouTube Thumbnail (1280×720)", 1280, 720, 72, ProjectType.DESIGN),
        CanvasPreset("a4_300", "A4 300 DPI (2480×3508)", "A4 300 DPI (2480×3508)", 2480, 3508, 300),
        CanvasPreset("a5_300", "A5 300 DPI (1748×2480)", "A5 300 DPI (1748×2480)", 1748, 2480, 300),
        CanvasPreset("ppt_16_9", "Sunum 16:9 (1920×1080)", "Presentation 16:9 (1920×1080)", 1920, 1080, 150, ProjectType.PRESENTATION),
        CanvasPreset("logo", "Logo Kare (2000×2000)", "Logo Square (2000×2000)", 2000, 2000, 300, ProjectType.DESIGN),
        CanvasPreset("poster", "Poster (2480×3508)", "Poster (2480×3508)", 2480, 3508, 300, ProjectType.DESIGN),
        CanvasPreset("biz_card", "Kartvizit 300 DPI (1050×600)", "Business Card 300 DPI (1050×600)", 1050, 600, 300, ProjectType.DESIGN),
        CanvasPreset("webtoon", "Webtoon Dikey (800×4000)", "Webtoon Vertical (800×4000)", 800, 4000, 300, ProjectType.COMIC)
    )
}

enum class ToolType(val id: String) {
    BRUSH("brush"),
    ERASER("eraser"),
    SMUDGE("smudge"),
    BLUR("blur"),
    FILL("fill"),
    GRADIENT("gradient"),
    EYEDROPPER("eyedropper"),
    SELECTION("selection"),
    TRANSFORM("transform"),
    LIQUIFY("liquify"),
    TEXT("text"),
    SHAPES("shapes"),
    GUIDES("guides"),
    HAND("hand")
}

enum class BrushKind(val id: String) {
    ROUND("round"),
    TECHNICAL_PEN("technical_pen"),
    PENCIL("pencil"),
    INK("ink"),
    AIRBRUSH("airbrush"),
    MARKER("marker"),
    WATERCOLOR("watercolor"),
    OIL_PAINT("oil_paint"),
    CHARCOAL("charcoal"),
    CALLIGRAPHY("calligraphy"),
    TEXTURED("textured")
}

enum class BrushTextureType(val id: String) {
    NONE("none"),
    PAPER_GRAIN("paper_grain"),
    CHARCOAL_GRAIN("charcoal_grain"),
    CANVAS_WEAVE("canvas_weave"),
    STIPPLE("stipple"),
    WATER_BLOOM("water_bloom")
}

enum class BrushNibShape(val id: String) {
    CIRCLE("circle"),
    ELLIPSE("ellipse"),
    CHISEL("chisel"),
    SQUARE("square"),
    BRISTLE("bristle"),
    STAR("star")
}

data class BrushPreset(
    val id: String,
    val name: String,
    val kind: BrushKind,
    val size: Float = 24f,
    val opacity: Float = 1f,
    val flow: Float = 1f,
    val hardness: Float = 0.85f,
    val spacing: Float = 0.12f,
    val pressureToSize: Float = 0.8f,
    val pressureToOpacity: Float = 0.25f,
    val tiltToShape: Float = 0.4f,
    val tiltToDirection: Boolean = true,
    val scatter: Float = 0f,
    val angleJitter: Float = 0f,
    val colorJitter: Float = 0f,
    val stabilizer: Int = 25,
    val streamLine: Float = 0.25f,
    val stringMode: Boolean = false,
    val stringLengthPx: Float = 36f,
    val texture: BrushTextureType = BrushTextureType.NONE,
    val nibShape: BrushNibShape = BrushNibShape.CIRCLE,
    val isCustom: Boolean = false
)

object BuiltInBrushes {
    val defaults = listOf(
        BrushPreset("round", "Yuvarlak Fırça", BrushKind.ROUND, size = 28f, hardness = 0.88f, spacing = 0.08f, pressureToSize = 0.85f),
        BrushPreset("tech_pen", "Teknik Kalem", BrushKind.TECHNICAL_PEN, size = 8f, hardness = 1.0f, spacing = 0.04f, pressureToSize = 0.2f, pressureToOpacity = 0f, streamLine = 0.6f, stabilizer = 45),
        BrushPreset("pencil", "Kurşun Kalem", BrushKind.PENCIL, size = 12f, opacity = 0.82f, hardness = 0.6f, spacing = 0.09f, pressureToSize = 0.5f, pressureToOpacity = 0.65f, tiltToShape = 0.85f, scatter = 0.12f, texture = BrushTextureType.PAPER_GRAIN),
        BrushPreset("ink", "Mürekkep", BrushKind.INK, size = 18f, hardness = 0.98f, spacing = 0.05f, pressureToSize = 0.95f, pressureToOpacity = 0.05f, streamLine = 0.55f, stabilizer = 40),
        BrushPreset("airbrush", "Airbrush", BrushKind.AIRBRUSH, size = 72f, opacity = 0.55f, flow = 0.35f, hardness = 0.05f, spacing = 0.08f, pressureToSize = 0.3f, pressureToOpacity = 0.85f),
        BrushPreset("marker", "Marker", BrushKind.MARKER, size = 36f, opacity = 0.78f, flow = 0.85f, hardness = 0.9f, spacing = 0.06f, pressureToSize = 0.2f, tiltToShape = 0.5f, nibShape = BrushNibShape.CHISEL),
        BrushPreset("watercolor", "Suluboya", BrushKind.WATERCOLOR, size = 54f, opacity = 0.45f, flow = 0.5f, hardness = 0.35f, spacing = 0.12f, pressureToSize = 0.7f, pressureToOpacity = 0.7f, scatter = 0.15f, colorJitter = 0.08f, texture = BrushTextureType.WATER_BLOOM),
        BrushPreset("oil_paint", "Yağlı Boya", BrushKind.OIL_PAINT, size = 46f, opacity = 0.95f, flow = 0.9f, hardness = 0.72f, spacing = 0.1f, pressureToSize = 0.75f, angleJitter = 0.15f, colorJitter = 0.05f, texture = BrushTextureType.CANVAS_WEAVE, nibShape = BrushNibShape.BRISTLE),
        BrushPreset("charcoal", "Karakalem", BrushKind.CHARCOAL, size = 32f, opacity = 0.8f, hardness = 0.4f, spacing = 0.14f, pressureToSize = 0.65f, pressureToOpacity = 0.75f, tiltToShape = 0.9f, scatter = 0.25f, angleJitter = 0.4f, texture = BrushTextureType.CHARCOAL_GRAIN),
        BrushPreset("calligraphy", "Kaligrafi", BrushKind.CALLIGRAPHY, size = 26f, hardness = 0.98f, spacing = 0.04f, pressureToSize = 0.8f, tiltToShape = 0.7f, streamLine = 0.65f, stabilizer = 50, nibShape = BrushNibShape.ELLIPSE),
        BrushPreset("textured", "Dokulu Fırça", BrushKind.TEXTURED, size = 42f, opacity = 0.88f, hardness = 0.75f, spacing = 0.18f, pressureToSize = 0.7f, scatter = 0.3f, angleJitter = 0.6f, texture = BrushTextureType.STIPPLE, nibShape = BrushNibShape.BRISTLE)
    )
}

enum class BlendModeType(val id: String, val nameTr: String, val nameEn: String) {
    NORMAL("normal", "Normal", "Normal"),
    MULTIPLY("multiply", "Çarp", "Multiply"),
    SCREEN("screen", "Ekran", "Screen"),
    OVERLAY("overlay", "Bindirme", "Overlay"),
    SOFT_LIGHT("soft_light", "Yumuşak Işık", "Soft Light"),
    HARD_LIGHT("hard_light", "Sert Işık", "Hard Light"),
    COLOR_DODGE("color_dodge", "Renk Soldur", "Color Dodge"),
    COLOR_BURN("color_burn", "Renk Yak", "Color Burn"),
    LINEAR_DODGE("linear_dodge", "Doğrusal Soldur", "Linear Dodge"),
    LINEAR_BURN("linear_burn", "Doğrusal Yak", "Linear Burn"),
    LIGHTEN("lighten", "Aydınlat", "Lighten"),
    DARKEN("darken", "Koyulaştır", "Darken"),
    DIFFERENCE("difference", "Fark", "Difference"),
    EXCLUSION("exclusion", "Dışlama", "Exclusion"),
    HUE("hue", "Ton", "Hue"),
    SATURATION("saturation", "Doygunluk", "Saturation"),
    COLOR("color", "Renk", "Color"),
    LUMINOSITY("luminosity", "Parlaklık", "Luminosity"),
    PLUS("plus", "Ekle", "Add"),
    SUBTRACT("subtract", "Çıkar", "Subtract"),
    DIVIDE("divide", "Böl", "Divide"),
    PIN_LIGHT("pin_light", "Nokta Işık", "Pin Light"),
    VIVID_LIGHT("vivid_light", "Canlı Işık", "Vivid Light"),
    LINEAR_LIGHT("linear_light", "Doğrusal Işık", "Linear Light"),
    DARKER_COLOR("darker_color", "Daha Koyu Renk", "Darker Color"),
    LIGHTER_COLOR("lighter_color", "Daha Açık Renk", "Lighter Color")
}

enum class LayerType(val id: String) {
    RASTER("raster"),
    FOLDER("folder"),
    TEXT("text"),
    ADJUSTMENT("adjustment"),
    FILL("fill"),
    REFERENCE("reference")
}

enum class AdjustmentType(val id: String, val nameTr: String, val nameEn: String) {
    BRIGHTNESS_CONTRAST("brightness_contrast", "Parlaklık / Kontrast", "Brightness / Contrast"),
    HUE_SATURATION("hue_saturation", "Ton / Doygunluk", "Hue / Saturation"),
    GRAYSCALE("grayscale", "Siyah Beyaz", "Grayscale"),
    INVERT("invert", "Renkleri Ters Çevir", "Invert")
}

enum class SelectionSubTool(val id: String) {
    RECTANGLE("rectangle"),
    ELLIPSE("ellipse"),
    LASSO("lasso"),
    POLYGON("polygon"),
    MAGIC_WAND("magic_wand"),
    COLOR_RANGE("color_range")
}

enum class SelectionCombineMode(val id: String) {
    REPLACE("replace"),
    ADD("add"),
    SUBTRACT("subtract"),
    INTERSECT("intersect")
}

enum class TransformSubMode(val id: String) {
    FREE("free"),
    SKEW("skew"),
    PERSPECTIVE("perspective"),
    MESH_WARP("mesh_warp")
}

enum class LiquifySubMode(val id: String) {
    PUSH("push"),
    TWIRL("twirl"),
    BLOAT("bloat"),
    PINCH("pinch")
}

enum class GradientType(val id: String) {
    LINEAR("linear"),
    RADIAL("radial"),
    ANGULAR("angular"),
    DIAMOND("diamond")
}

enum class SymmetryMode(val id: String) {
    NONE("none"),
    VERTICAL("vertical"),
    HORIZONTAL("horizontal"),
    QUADRANT("quadrant"),
    OCTANT("octant"),
    RADIAL("radial"),
    KALEIDOSCOPE("kaleidoscope")
}

enum class GuideType(val id: String) {
    NONE("none"),
    RULER("ruler"),
    CIRCLE("circle"),
    ELLIPSE("ellipse"),
    PERSPECTIVE_1("perspective_1"),
    PERSPECTIVE_2("perspective_2"),
    PERSPECTIVE_3("perspective_3"),
    ISOMETRIC("isometric")
}

enum class QuickShapeType {
    NONE, LINE, CIRCLE, ELLIPSE, RECTANGLE, POLYGON
}

enum class GestureAction(val id: String) {
    NONE("none"),
    UNDO("undo"),
    REDO("redo"),
    FOCUS_MODE("focus_mode"),
    EYEDROPPER("eyedropper"),
    CLEAR_LAYER("clear_layer"),
    QUICK_MENU("quick_menu"),
    FIT_CANVAS("fit_canvas")
}

enum class StylusButtonAction(val id: String) {
    EYEDROPPER("eyedropper"),
    ERASER("eraser"),
    HAND("hand"),
    UNDO("undo")
}

enum class ColorHarmonyMode(val id: String) {
    COMPLEMENTARY("complementary"),
    ANALOGOUS("analogous"),
    TRIADIC("triadic"),
    TETRADIC("tetradic")
}

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    PNG("png", "image/png", "PNG"),
    JPG("jpg", "image/jpeg", "JPG"),
    WEBP("webp", "image/webp", "WEBP"),
    PDF("pdf", "application/pdf", "PDF")
}

data class PressurePoint(val x: Float, val y: Float)

data class AppSettings(
    val language: AppLanguage = AppLanguage.TR,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentColorArgb: Long = 0xFF22D3EE,
    val useDynamicColor: Boolean = false,
    val uiScale: Float = 1.0f,
    val iconSizeDp: Float = 22f,
    val panelOpacity: Float = 0.92f,
    val fontScale: Float = 1.0f,
    val handedness: Handedness = Handedness.RIGHT,
    val fingerDrawingEnabled: Boolean = false,
    val twoFingerTapAction: GestureAction = GestureAction.UNDO,
    val threeFingerTapAction: GestureAction = GestureAction.REDO,
    val fourFingerTapAction: GestureAction = GestureAction.FOCUS_MODE,
    val stylusButtonAction: StylusButtonAction = StylusButtonAction.EYEDROPPER,
    val pressureCurve: List<PressurePoint> = listOf(
        PressurePoint(0f, 0f),
        PressurePoint(0.25f, 0.22f),
        PressurePoint(0.75f, 0.80f),
        PressurePoint(1f, 1f)
    ),
    val pressureGain: Float = 1.0f,
    val defaultCanvasBgArgb: Long = 0xFFFFFFFF,
    val gridColorArgb: Long = 0x448088A0,
    val gridSpacingPx: Int = 64,
    val showGridByDefault: Boolean = false,
    val autoSaveIntervalSec: Int = 45,
    val maxUndoSteps: Int = 100,
    val appLockEnabled: Boolean = false,
    val appLockPinHash: String = "",
    val toolbarTools: List<ToolType> = listOf(
        ToolType.BRUSH,
        ToolType.ERASER,
        ToolType.SMUDGE,
        ToolType.BLUR,
        ToolType.FILL,
        ToolType.GRADIENT,
        ToolType.EYEDROPPER,
        ToolType.SELECTION,
        ToolType.TRANSFORM,
        ToolType.LIQUIFY,
        ToolType.TEXT,
        ToolType.SHAPES,
        ToolType.GUIDES,
        ToolType.HAND
    ),
    val quickMenuSlots: List<ToolType> = listOf(
        ToolType.BRUSH,
        ToolType.ERASER,
        ToolType.EYEDROPPER,
        ToolType.SELECTION,
        ToolType.TRANSFORM,
        ToolType.FILL,
        ToolType.SMUDGE,
        ToolType.HAND
    ),
    val dismissedTips: Set<String> = emptySet(),
    val recentColors: List<Int> = listOf(
        0xFF111827.toInt(),
        0xFFFFFFFF.toInt(),
        0xFFFF6B6B.toInt(),
        0xFF22D3EE.toInt(),
        0xFFFFB020.toInt(),
        0xFF10B981.toInt(),
        0xFF6366F1.toInt(),
        0xFFEC4899.toInt()
    )
) {
    fun evaluatePressure(rawPressure: Float): Float {
        val p = (rawPressure * pressureGain).coerceIn(0f, 1f)
        if (pressureCurve.size < 2) return p
        val sorted = pressureCurve.sortedBy { it.x }
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (p <= b.x || i == sorted.size - 2) {
                val span = (b.x - a.x).coerceAtLeast(0.0001f)
                val t = ((p - a.x) / span).coerceIn(0f, 1f)
                return (a.y + (b.y - a.y) * t).coerceIn(0f, 1f)
            }
        }
        return p
    }
}
