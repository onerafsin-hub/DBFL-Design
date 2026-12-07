package com.example.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "dbdfl_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = longPreferencesKey("accent_color")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val UI_SCALE = floatPreferencesKey("ui_scale")
        val ICON_SIZE = floatPreferencesKey("icon_size")
        val PANEL_OPACITY = floatPreferencesKey("panel_opacity")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val HANDEDNESS = stringPreferencesKey("handedness")
        val FINGER_DRAWING = booleanPreferencesKey("finger_drawing")
        val TAP_2 = stringPreferencesKey("tap_2")
        val TAP_3 = stringPreferencesKey("tap_3")
        val TAP_4 = stringPreferencesKey("tap_4")
        val STYLUS_BTN = stringPreferencesKey("stylus_btn")
        val PRESSURE_CURVE = stringPreferencesKey("pressure_curve")
        val PRESSURE_GAIN = floatPreferencesKey("pressure_gain")
        val CANVAS_BG = longPreferencesKey("canvas_bg")
        val GRID_COLOR = longPreferencesKey("grid_color")
        val GRID_SPACING = intPreferencesKey("grid_spacing")
        val SHOW_GRID = booleanPreferencesKey("show_grid")
        val AUTO_SAVE_SEC = intPreferencesKey("auto_save_sec")
        val MAX_UNDO = intPreferencesKey("max_undo")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val APP_LOCK_HASH = stringPreferencesKey("app_lock_hash")
        val TOOLBAR_TOOLS = stringPreferencesKey("toolbar_tools")
        val QUICK_MENU = stringPreferencesKey("quick_menu")
        val DISMISSED_TIPS = stringSetPreferencesKey("dismissed_tips")
        val RECENT_COLORS = stringPreferencesKey("recent_colors")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> parsePreferences(prefs) }

    private fun parsePreferences(prefs: Preferences): AppSettings {
        val defaults = AppSettings()
        val lang = prefs[Keys.LANGUAGE]?.let { code ->
            AppLanguage.entries.firstOrNull { it.code == code }
        } ?: defaults.language

        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: defaults.themeMode

        val handedness = prefs[Keys.HANDEDNESS]?.let { name ->
            Handedness.entries.firstOrNull { it.name == name }
        } ?: defaults.handedness

        val curve = prefs[Keys.PRESSURE_CURVE]?.let { json ->
            runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { idx ->
                    val o = arr.getJSONObject(idx)
                    PressurePoint(o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
                }
            }.getOrNull()
        }?.takeIf { it.size >= 2 } ?: defaults.pressureCurve

        val toolbar = prefs[Keys.TOOLBAR_TOOLS]?.split(",")?.mapNotNull { id ->
            ToolType.entries.firstOrNull { it.id == id }
        }?.takeIf { it.isNotEmpty() } ?: defaults.toolbarTools

        val quickMenu = prefs[Keys.QUICK_MENU]?.split(",")?.mapNotNull { id ->
            ToolType.entries.firstOrNull { it.id == id }
        }?.takeIf { it.isNotEmpty() } ?: defaults.quickMenuSlots

        val recentColors = prefs[Keys.RECENT_COLORS]?.split(",")?.mapNotNull {
            it.toIntOrNull()
        }?.takeIf { it.isNotEmpty() } ?: defaults.recentColors

        return AppSettings(
            language = lang,
            themeMode = theme,
            accentColorArgb = prefs[Keys.ACCENT_COLOR] ?: defaults.accentColorArgb,
            useDynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: defaults.useDynamicColor,
            uiScale = prefs[Keys.UI_SCALE] ?: defaults.uiScale,
            iconSizeDp = prefs[Keys.ICON_SIZE] ?: defaults.iconSizeDp,
            panelOpacity = prefs[Keys.PANEL_OPACITY] ?: defaults.panelOpacity,
            fontScale = prefs[Keys.FONT_SCALE] ?: defaults.fontScale,
            handedness = handedness,
            fingerDrawingEnabled = prefs[Keys.FINGER_DRAWING] ?: defaults.fingerDrawingEnabled,
            twoFingerTapAction = prefs[Keys.TAP_2]?.let { id -> GestureAction.entries.firstOrNull { it.id == id } } ?: defaults.twoFingerTapAction,
            threeFingerTapAction = prefs[Keys.TAP_3]?.let { id -> GestureAction.entries.firstOrNull { it.id == id } } ?: defaults.threeFingerTapAction,
            fourFingerTapAction = prefs[Keys.TAP_4]?.let { id -> GestureAction.entries.firstOrNull { it.id == id } } ?: defaults.fourFingerTapAction,
            stylusButtonAction = prefs[Keys.STYLUS_BTN]?.let { id -> StylusButtonAction.entries.firstOrNull { it.id == id } } ?: defaults.stylusButtonAction,
            pressureCurve = curve,
            pressureGain = prefs[Keys.PRESSURE_GAIN] ?: defaults.pressureGain,
            defaultCanvasBgArgb = prefs[Keys.CANVAS_BG] ?: defaults.defaultCanvasBgArgb,
            gridColorArgb = prefs[Keys.GRID_COLOR] ?: defaults.gridColorArgb,
            gridSpacingPx = prefs[Keys.GRID_SPACING] ?: defaults.gridSpacingPx,
            showGridByDefault = prefs[Keys.SHOW_GRID] ?: defaults.showGridByDefault,
            autoSaveIntervalSec = prefs[Keys.AUTO_SAVE_SEC] ?: defaults.autoSaveIntervalSec,
            maxUndoSteps = prefs[Keys.MAX_UNDO] ?: defaults.maxUndoSteps,
            appLockEnabled = prefs[Keys.APP_LOCK] ?: defaults.appLockEnabled,
            appLockPinHash = prefs[Keys.APP_LOCK_HASH] ?: defaults.appLockPinHash,
            toolbarTools = toolbar,
            quickMenuSlots = quickMenu,
            dismissedTips = prefs[Keys.DISMISSED_TIPS] ?: defaults.dismissedTips,
            recentColors = recentColors
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = parsePreferences(prefs)
            val next = transform(current)
            writeToPrefs(prefs, next)
        }
    }

    private fun writeToPrefs(prefs: MutablePreferences, s: AppSettings) {
        prefs[Keys.LANGUAGE] = s.language.code
        prefs[Keys.THEME_MODE] = s.themeMode.name
        prefs[Keys.ACCENT_COLOR] = s.accentColorArgb
        prefs[Keys.DYNAMIC_COLOR] = s.useDynamicColor
        prefs[Keys.UI_SCALE] = s.uiScale
        prefs[Keys.ICON_SIZE] = s.iconSizeDp
        prefs[Keys.PANEL_OPACITY] = s.panelOpacity
        prefs[Keys.FONT_SCALE] = s.fontScale
        prefs[Keys.HANDEDNESS] = s.handedness.name
        prefs[Keys.FINGER_DRAWING] = s.fingerDrawingEnabled
        prefs[Keys.TAP_2] = s.twoFingerTapAction.id
        prefs[Keys.TAP_3] = s.threeFingerTapAction.id
        prefs[Keys.TAP_4] = s.fourFingerTapAction.id
        prefs[Keys.STYLUS_BTN] = s.stylusButtonAction.id
        val curveJson = JSONArray().apply {
            s.pressureCurve.forEach { pt ->
                put(JSONObject().apply {
                    put("x", pt.x.toDouble())
                    put("y", pt.y.toDouble())
                })
            }
        }.toString()
        prefs[Keys.PRESSURE_CURVE] = curveJson
        prefs[Keys.PRESSURE_GAIN] = s.pressureGain
        prefs[Keys.CANVAS_BG] = s.defaultCanvasBgArgb
        prefs[Keys.GRID_COLOR] = s.gridColorArgb
        prefs[Keys.GRID_SPACING] = s.gridSpacingPx
        prefs[Keys.SHOW_GRID] = s.showGridByDefault
        prefs[Keys.AUTO_SAVE_SEC] = s.autoSaveIntervalSec
        prefs[Keys.MAX_UNDO] = s.maxUndoSteps
        prefs[Keys.APP_LOCK] = s.appLockEnabled
        prefs[Keys.APP_LOCK_HASH] = s.appLockPinHash
        prefs[Keys.TOOLBAR_TOOLS] = s.toolbarTools.joinToString(",") { it.id }
        prefs[Keys.QUICK_MENU] = s.quickMenuSlots.joinToString(",") { it.id }
        prefs[Keys.DISMISSED_TIPS] = s.dismissedTips
        prefs[Keys.RECENT_COLORS] = s.recentColors.take(16).joinToString(",")
    }

    suspend fun resetDefaults() {
        context.settingsDataStore.edit { prefs ->
            prefs.clear()
        }
    }

    suspend fun exportJson(): String {
        val s = settingsFlow.first()
        return JSONObject().apply {
            put("language", s.language.code)
            put("themeMode", s.themeMode.name)
            put("accentColorArgb", s.accentColorArgb)
            put("useDynamicColor", s.useDynamicColor)
            put("uiScale", s.uiScale.toDouble())
            put("iconSizeDp", s.iconSizeDp.toDouble())
            put("panelOpacity", s.panelOpacity.toDouble())
            put("fontScale", s.fontScale.toDouble())
            put("handedness", s.handedness.name)
            put("fingerDrawingEnabled", s.fingerDrawingEnabled)
            put("twoFingerTapAction", s.twoFingerTapAction.id)
            put("threeFingerTapAction", s.threeFingerTapAction.id)
            put("fourFingerTapAction", s.fourFingerTapAction.id)
            put("stylusButtonAction", s.stylusButtonAction.id)
            put("pressureGain", s.pressureGain.toDouble())
            put("defaultCanvasBgArgb", s.defaultCanvasBgArgb)
            put("gridColorArgb", s.gridColorArgb)
            put("gridSpacingPx", s.gridSpacingPx)
            put("showGridByDefault", s.showGridByDefault)
            put("autoSaveIntervalSec", s.autoSaveIntervalSec)
            put("maxUndoSteps", s.maxUndoSteps)
            put("toolbarTools", JSONArray(s.toolbarTools.map { it.id }))
            put("quickMenuSlots", JSONArray(s.quickMenuSlots.map { it.id }))
            put("pressureCurve", JSONArray().apply {
                s.pressureCurve.forEach {
                    put(JSONObject().apply { put("x", it.x.toDouble()); put("y", it.y.toDouble()) })
                }
            })
        }.toString(2)
    }

    suspend fun importJson(raw: String): Boolean = runCatching {
        val obj = JSONObject(raw)
        update { cur ->
            val toolsArr = obj.optJSONArray("toolbarTools")
            val tools = if (toolsArr != null) {
                (0 until toolsArr.length()).mapNotNull { idx ->
                    ToolType.entries.firstOrNull { it.id == toolsArr.optString(idx) }
                }.takeIf { it.isNotEmpty() } ?: cur.toolbarTools
            } else cur.toolbarTools

            val qmArr = obj.optJSONArray("quickMenuSlots")
            val qm = if (qmArr != null) {
                (0 until qmArr.length()).mapNotNull { idx ->
                    ToolType.entries.firstOrNull { it.id == qmArr.optString(idx) }
                }.takeIf { it.isNotEmpty() } ?: cur.quickMenuSlots
            } else cur.quickMenuSlots

            val curveArr = obj.optJSONArray("pressureCurve")
            val curve = if (curveArr != null && curveArr.length() >= 2) {
                (0 until curveArr.length()).map { idx ->
                    val o = curveArr.getJSONObject(idx)
                    PressurePoint(o.getDouble("x").toFloat(), o.getDouble("y").toFloat())
                }
            } else cur.pressureCurve

            cur.copy(
                language = AppLanguage.entries.firstOrNull { it.code == obj.optString("language") } ?: cur.language,
                themeMode = ThemeMode.entries.firstOrNull { it.name == obj.optString("themeMode") } ?: cur.themeMode,
                accentColorArgb = obj.optLong("accentColorArgb", cur.accentColorArgb),
                useDynamicColor = obj.optBoolean("useDynamicColor", cur.useDynamicColor),
                uiScale = obj.optDouble("uiScale", cur.uiScale.toDouble()).toFloat(),
                iconSizeDp = obj.optDouble("iconSizeDp", cur.iconSizeDp.toDouble()).toFloat(),
                panelOpacity = obj.optDouble("panelOpacity", cur.panelOpacity.toDouble()).toFloat(),
                fontScale = obj.optDouble("fontScale", cur.fontScale.toDouble()).toFloat(),
                handedness = Handedness.entries.firstOrNull { it.name == obj.optString("handedness") } ?: cur.handedness,
                fingerDrawingEnabled = obj.optBoolean("fingerDrawingEnabled", cur.fingerDrawingEnabled),
                twoFingerTapAction = GestureAction.entries.firstOrNull { it.id == obj.optString("twoFingerTapAction") } ?: cur.twoFingerTapAction,
                threeFingerTapAction = GestureAction.entries.firstOrNull { it.id == obj.optString("threeFingerTapAction") } ?: cur.threeFingerTapAction,
                fourFingerTapAction = GestureAction.entries.firstOrNull { it.id == obj.optString("fourFingerTapAction") } ?: cur.fourFingerTapAction,
                stylusButtonAction = StylusButtonAction.entries.firstOrNull { it.id == obj.optString("stylusButtonAction") } ?: cur.stylusButtonAction,
                pressureGain = obj.optDouble("pressureGain", cur.pressureGain.toDouble()).toFloat(),
                defaultCanvasBgArgb = obj.optLong("defaultCanvasBgArgb", cur.defaultCanvasBgArgb),
                gridColorArgb = obj.optLong("gridColorArgb", cur.gridColorArgb),
                gridSpacingPx = obj.optInt("gridSpacingPx", cur.gridSpacingPx),
                showGridByDefault = obj.optBoolean("showGridByDefault", cur.showGridByDefault),
                autoSaveIntervalSec = obj.optInt("autoSaveIntervalSec", cur.autoSaveIntervalSec),
                maxUndoSteps = obj.optInt("maxUndoSteps", cur.maxUndoSteps),
                toolbarTools = tools,
                quickMenuSlots = qm,
                pressureCurve = curve
            )
        }
    }.isSuccess
}
