package com.example.studio.engine

import android.graphics.*
import android.os.Build
import com.example.core.model.AdjustmentType
import com.example.core.model.BlendModeType
import com.example.core.model.LayerType
import com.example.data.storage.LayerDocumentData
import kotlin.math.*

object LayerCompositor {

    fun composite(
        width: Int,
        height: Int,
        bgColorArgb: Int,
        includeBackground: Boolean,
        layers: List<LayerDocumentData>,
        outBitmap: Bitmap
    ) {
        val canvas = Canvas(outBitmap)
        if (includeBackground) {
            canvas.drawColor(bgColorArgb)
        } else {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }

        val visibleFolders = layers.filter { it.type == LayerType.FOLDER }.associateBy { it.id }
        fun isLayerEffectivelyVisible(layer: LayerDocumentData): Boolean {
            if (!layer.visible) return false
            var pId = layer.parentFolderId
            while (pId != null) {
                val parent = visibleFolders[pId] ?: break
                if (!parent.visible) return false
                pId = parent.parentFolderId
            }
            return true
        }

        // Layers are stored top-to-bottom in UI; render bottom-to-top
        val bottomToTop = layers.asReversed()
        var lastBaseLayerBitmap: Bitmap? = null

        val tempLayerBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val tempCanvas = Canvas(tempLayerBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for (layer in bottomToTop) {
            if (layer.type == LayerType.FOLDER) continue
            if (!isLayerEffectivelyVisible(layer)) continue

            if (layer.type == LayerType.ADJUSTMENT) {
                applyAdjustmentInPlace(outBitmap, layer.adjustmentType, layer.adjustmentParam1, layer.adjustmentParam2, layer.opacity)
                continue
            }

            tempCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            when (layer.type) {
                LayerType.RASTER, LayerType.REFERENCE -> {
                    layer.bitmap?.let { tempCanvas.drawBitmap(it, 0f, 0f, null) }
                }
                LayerType.FILL -> {
                    tempCanvas.drawColor(layer.fillColorArgb)
                }
                LayerType.TEXT -> {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = layer.textColorArgb
                        textSize = layer.textSize
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    tempCanvas.drawText(layer.textContent, layer.textX, layer.textY, tp)
                }
                LayerType.FOLDER, LayerType.ADJUSTMENT -> {}
            }

            // Apply Layer Mask if present
            if (layer.hasMask && layer.maskBitmap != null) {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }
                tempCanvas.drawBitmap(layer.maskBitmap, 0f, 0f, maskPaint)
            }

            // Apply Clipping Mask if enabled and base layer exists
            if (layer.clippingMask && lastBaseLayerBitmap != null) {
                val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }
                tempCanvas.drawBitmap(lastBaseLayerBitmap, 0f, 0f, clipPaint)
            } else if (!layer.clippingMask && layer.type == LayerType.RASTER) {
                lastBaseLayerBitmap = layer.bitmap
            }

            if (canUseNativeBlendMode(layer.blendMode)) {
                paint.reset()
                paint.isAntiAlias = true
                paint.alpha = (layer.opacity * 255).toInt().coerceIn(0, 255)
                applyNativeBlendMode(paint, layer.blendMode)
                canvas.drawBitmap(tempLayerBmp, 0f, 0f, paint)
            } else {
                blendBitmapsSoftware(outBitmap, tempLayerBmp, layer.blendMode, layer.opacity)
            }
        }
        tempLayerBmp.recycle()
    }

    private fun canUseNativeBlendMode(mode: BlendModeType): Boolean {
        if (mode == BlendModeType.NORMAL || mode == BlendModeType.MULTIPLY ||
            mode == BlendModeType.SCREEN || mode == BlendModeType.OVERLAY ||
            mode == BlendModeType.DARKEN || mode == BlendModeType.LIGHTEN ||
            mode == BlendModeType.PLUS
        ) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return when (mode) {
                BlendModeType.SOFT_LIGHT, BlendModeType.HARD_LIGHT,
                BlendModeType.COLOR_DODGE, BlendModeType.COLOR_BURN,
                BlendModeType.DIFFERENCE, BlendModeType.EXCLUSION,
                BlendModeType.HUE, BlendModeType.SATURATION,
                BlendModeType.COLOR, BlendModeType.LUMINOSITY -> true
                else -> false
            }
        }
        return false
    }

    private fun applyNativeBlendMode(paint: Paint, mode: BlendModeType) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (mode) {
                BlendModeType.NORMAL -> BlendMode.SRC_OVER
                BlendModeType.MULTIPLY -> BlendMode.MULTIPLY
                BlendModeType.SCREEN -> BlendMode.SCREEN
                BlendModeType.OVERLAY -> BlendMode.OVERLAY
                BlendModeType.SOFT_LIGHT -> BlendMode.SOFT_LIGHT
                BlendModeType.HARD_LIGHT -> BlendMode.HARD_LIGHT
                BlendModeType.COLOR_DODGE -> BlendMode.COLOR_DODGE
                BlendModeType.COLOR_BURN -> BlendMode.COLOR_BURN
                BlendModeType.LIGHTEN -> BlendMode.LIGHTEN
                BlendModeType.DARKEN -> BlendMode.DARKEN
                BlendModeType.DIFFERENCE -> BlendMode.DIFFERENCE
                BlendModeType.EXCLUSION -> BlendMode.EXCLUSION
                BlendModeType.HUE -> BlendMode.HUE
                BlendModeType.SATURATION -> BlendMode.SATURATION
                BlendModeType.COLOR -> BlendMode.COLOR
                BlendModeType.LUMINOSITY -> BlendMode.LUMINOSITY
                BlendModeType.PLUS -> BlendMode.PLUS
                else -> BlendMode.SRC_OVER
            }
        } else {
            paint.xfermode = when (mode) {
                BlendModeType.MULTIPLY -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                BlendModeType.SCREEN -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                BlendModeType.OVERLAY -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                BlendModeType.DARKEN -> PorterDuffXfermode(PorterDuff.Mode.DARKEN)
                BlendModeType.LIGHTEN -> PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
                BlendModeType.PLUS -> PorterDuffXfermode(PorterDuff.Mode.ADD)
                else -> null
            }
        }
    }

    private fun blendBitmapsSoftware(dst: Bitmap, src: Bitmap, mode: BlendModeType, opacity: Float) {
        val w = dst.width
        val h = dst.height
        val dstPixels = IntArray(w * h)
        val srcPixels = IntArray(w * h)
        dst.getPixels(dstPixels, 0, w, 0, 0, w, h)
        src.getPixels(srcPixels, 0, w, 0, 0, w, h)

        for (i in dstPixels.indices) {
            val sp = srcPixels[i]
            val saRaw = ((sp ushr 24) and 0xFF) / 255f
            val sa = saRaw * opacity
            if (sa <= 0.001f) continue

            val dp = dstPixels[i]
            val da = ((dp ushr 24) and 0xFF) / 255f
            val sr = ((sp ushr 16) and 0xFF) / 255f
            val sg = ((sp ushr 8) and 0xFF) / 255f
            val sb = (sp and 0xFF) / 255f

            val dr = ((dp ushr 16) and 0xFF) / 255f
            val dg = ((dp ushr 8) and 0xFF) / 255f
            val db = (dp and 0xFF) / 255f

            val (br, bg, bb) = blendRgb(dr, dg, db, sr, sg, sb, mode)
            val outA = (sa + da * (1f - sa)).coerceIn(0f, 1f)
            val outR = (br * sa + dr * (1f - sa)).coerceIn(0f, 1f)
            val outG = (bg * sa + dg * (1f - sa)).coerceIn(0f, 1f)
            val outB = (bb * sa + db * (1f - sa)).coerceIn(0f, 1f)

            dstPixels[i] = Color.argb(
                (outA * 255).toInt(),
                (outR * 255).toInt(),
                (outG * 255).toInt(),
                (outB * 255).toInt()
            )
        }
        dst.setPixels(dstPixels, 0, w, 0, 0, w, h)
    }

    private fun blendRgb(
        dr: Float, dg: Float, db: Float,
        sr: Float, sg: Float, sb: Float,
        mode: BlendModeType
    ): Triple<Float, Float, Float> {
        fun ch(d: Float, s: Float): Float = when (mode) {
            BlendModeType.LINEAR_DODGE -> (d + s).coerceAtMost(1f)
            BlendModeType.LINEAR_BURN -> (d + s - 1f).coerceAtLeast(0f)
            BlendModeType.SUBTRACT -> (d - s).coerceAtLeast(0f)
            BlendModeType.DIVIDE -> if (s <= 0.001f) 1f else (d / s).coerceAtMost(1f)
            BlendModeType.PIN_LIGHT -> if (s < 0.5f) min(d, 2f * s) else max(d, 2f * s - 1f)
            BlendModeType.VIVID_LIGHT -> if (s <= 0.5f) {
                val div = (2f * s).coerceAtLeast(0.001f)
                (1f - (1f - d) / div).coerceIn(0f, 1f)
            } else {
                val div = (2f * (1f - s)).coerceAtLeast(0.001f)
                (d / div).coerceIn(0f, 1f)
            }
            BlendModeType.LINEAR_LIGHT -> (d + 2f * s - 1f).coerceIn(0f, 1f)
            BlendModeType.SOFT_LIGHT -> if (s <= 0.5f) d - (1f - 2f * s) * d * (1f - d) else d + (2f * s - 1f) * (sqrt(d) - d)
            BlendModeType.HARD_LIGHT -> if (s <= 0.5f) 2f * d * s else 1f - 2f * (1f - d) * (1f - s)
            BlendModeType.COLOR_DODGE -> if (s >= 0.999f) 1f else (d / (1f - s)).coerceIn(0f, 1f)
            BlendModeType.COLOR_BURN -> if (s <= 0.001f) 0f else (1f - (1f - d) / s).coerceIn(0f, 1f)
            BlendModeType.DIFFERENCE -> abs(d - s)
            BlendModeType.EXCLUSION -> d + s - 2f * d * s
            else -> s
        }

        return when (mode) {
            BlendModeType.DARKER_COLOR -> {
                val dl = 0.299f * dr + 0.587f * dg + 0.114f * db
                val sl = 0.299f * sr + 0.587f * sg + 0.114f * sb
                if (sl < dl) Triple(sr, sg, sb) else Triple(dr, dg, db)
            }
            BlendModeType.LIGHTER_COLOR -> {
                val dl = 0.299f * dr + 0.587f * dg + 0.114f * db
                val sl = 0.299f * sr + 0.587f * sg + 0.114f * sb
                if (sl > dl) Triple(sr, sg, sb) else Triple(dr, dg, db)
            }
            BlendModeType.HUE, BlendModeType.SATURATION, BlendModeType.COLOR, BlendModeType.LUMINOSITY -> {
                val sHsv = FloatArray(3)
                val dHsv = FloatArray(3)
                Color.RGBToHSV((sr * 255).toInt(), (sg * 255).toInt(), (sb * 255).toInt(), sHsv)
                Color.RGBToHSV((dr * 255).toInt(), (dg * 255).toInt(), (db * 255).toInt(), dHsv)
                val outHsv = when (mode) {
                    BlendModeType.HUE -> floatArrayOf(sHsv[0], dHsv[1], dHsv[2])
                    BlendModeType.SATURATION -> floatArrayOf(dHsv[0], sHsv[1], dHsv[2])
                    BlendModeType.COLOR -> floatArrayOf(sHsv[0], sHsv[1], dHsv[2])
                    BlendModeType.LUMINOSITY -> floatArrayOf(dHsv[0], dHsv[1], sHsv[2])
                }
                val c = Color.HSVToColor(outHsv)
                Triple(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)
            }
            else -> Triple(ch(dr, sr), ch(dg, sg), ch(db, sb))
        }
    }

    private fun applyAdjustmentInPlace(
        bmp: Bitmap,
        type: AdjustmentType,
        param1: Float,
        param2: Float,
        opacity: Float
    ) {
        val cm = ColorMatrix()
        when (type) {
            AdjustmentType.BRIGHTNESS_CONTRAST -> {
                val b = param1 * 120f
                val c = (1f + param2).coerceIn(0.1f, 3f)
                val t = 128f * (1f - c) + b
                cm.set(floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                ))
            }
            AdjustmentType.HUE_SATURATION -> {
                cm.setSaturation((1f + param2).coerceIn(0f, 2f))
            }
            AdjustmentType.GRAYSCALE -> cm.setSaturation(0f)
            AdjustmentType.INVERT -> {
                cm.set(floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                ))
            }
        }
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        val c = Canvas(bmp)
        val p = Paint().apply {
            colorFilter = ColorMatrixColorFilter(cm)
            alpha = (opacity * 255).toInt().coerceIn(0, 255)
        }
        c.drawBitmap(copy, 0f, 0f, p)
        copy.recycle()
    }
}
