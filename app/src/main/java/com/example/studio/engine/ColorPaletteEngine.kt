package com.example.studio.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.model.ColorHarmonyMode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object ColorPaletteEngine {

    fun computeHarmonies(baseColorArgb: Int, mode: ColorHarmonyMode): List<Int> {
        val hsv = FloatArray(3)
        Color.colorToHSV(baseColorArgb, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        fun atHue(offset: Float): Int = Color.HSVToColor(floatArrayOf((h + offset + 360f) % 360f, s, v))
        return when (mode) {
            ColorHarmonyMode.COMPLEMENTARY -> listOf(baseColorArgb, atHue(180f))
            ColorHarmonyMode.ANALOGOUS -> listOf(atHue(-30f), baseColorArgb, atHue(30f))
            ColorHarmonyMode.TRIADIC -> listOf(baseColorArgb, atHue(120f), atHue(240f))
            ColorHarmonyMode.TETRADIC -> listOf(baseColorArgb, atHue(90f), atHue(180f), atHue(270f))
        }
    }

    fun rgbToCmyk(argb: Int): IntArray {
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        val k = 1f - maxOf(r, g, b)
        if (k >= 0.999f) return intArrayOf(0, 0, 0, 100)
        val c = ((1f - r - k) / (1f - k) * 100f).roundToInt()
        val m = ((1f - g - k) / (1f - k) * 100f).roundToInt()
        val y = ((1f - b - k) / (1f - k) * 100f).roundToInt()
        return intArrayOf(c, m, y, (k * 100f).roundToInt())
    }

    fun cmykToRgb(c: Int, m: Int, y: Int, k: Int): Int {
        val cf = c / 100f
        val mf = m / 100f
        val yf = y / 100f
        val kf = k / 100f
        val r = (255f * (1f - cf) * (1f - kf)).roundToInt().coerceIn(0, 255)
        val g = (255f * (1f - mf) * (1f - kf)).roundToInt().coerceIn(0, 255)
        val b = (255f * (1f - yf) * (1f - kf)).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun extractPaletteFromBitmap(bitmap: Bitmap, count: Int = 8): List<Int> {
        val scaled = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
        val pixels = IntArray(48 * 48)
        scaled.getPixels(pixels, 0, 48, 0, 0, 48, 48)
        scaled.recycle()

        val buckets = HashMap<Int, Int>()
        for (px in pixels) {
            if (Color.alpha(px) < 128) continue
            val qr = (Color.red(px) / 32) * 32 + 16
            val qg = (Color.green(px) / 32) * 32 + 16
            val qb = (Color.blue(px) / 32) * 32 + 16
            val key = Color.rgb(qr.coerceAtMost(255), qg.coerceAtMost(255), qb.coerceAtMost(255))
            buckets[key] = (buckets[key] ?: 0) + 1
        }
        return buckets.entries
            .sortedByDescending { it.value }
            .take(count)
            .map { it.key }
    }

    fun exportGpl(name: String, colors: List<Int>): ByteArray {
        val sb = StringBuilder()
        sb.appendLine("GIMP Palette")
        sb.appendLine("Name: $name")
        sb.appendLine("Columns: 4")
        sb.appendLine("#")
        colors.forEachIndexed { idx, c ->
            sb.appendLine("${Color.red(c)}\t${Color.green(c)}\t${Color.blue(c)}\tColor ${idx + 1}")
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun importGpl(bytes: ByteArray): Pair<String, List<Int>> {
        val lines = String(bytes, Charsets.UTF_8).lines()
        var name = "İçe Aktarılan Palet"
        val colors = mutableListOf<Int>()
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("Name:")) {
                name = line.removePrefix("Name:").trim().ifBlank { name }
            } else if (line.isNotEmpty() && !line.startsWith("#") && !line.startsWith("GIMP") && !line.startsWith("Columns")) {
                val parts = line.split(Regex("\\s+"))
                if (parts.size >= 3) {
                    val r = parts[0].toIntOrNull()
                    val g = parts[1].toIntOrNull()
                    val b = parts[2].toIntOrNull()
                    if (r != null && g != null && b != null) {
                        colors.add(Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255)))
                    }
                }
            }
        }
        return name to colors
    }

    fun exportAco(colors: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(4 + colors.size * 10).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(1) // Version 1
        buf.putShort(colors.size.toShort())
        colors.forEach { c ->
            buf.putShort(0) // RGB space
            buf.putShort((Color.red(c) * 257).toShort())
            buf.putShort((Color.green(c) * 257).toShort())
            buf.putShort((Color.blue(c) * 257).toShort())
            buf.putShort(0)
        }
        out.write(buf.array())
        return out.toByteArray()
    }

    fun importAco(bytes: ByteArray): List<Int> {
        if (bytes.size < 4) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val version = buf.short.toInt()
        val count = buf.short.toInt().coerceIn(0, 2000)
        val list = mutableListOf<Int>()
        if (version == 1 || version == 2) {
            for (i in 0 until count) {
                if (buf.remaining() < 10) break
                val space = buf.short.toInt()
                val w = (buf.short.toInt() and 0xFFFF) / 257
                val x = (buf.short.toInt() and 0xFFFF) / 257
                val y = (buf.short.toInt() and 0xFFFF) / 257
                buf.short // z
                if (space == 0) {
                    list.add(Color.rgb(w.coerceIn(0, 255), x.coerceIn(0, 255), y.coerceIn(0, 255)))
                }
                if (version == 2 && buf.remaining() >= 4) {
                    val nameLen = buf.int
                    if (nameLen > 0 && buf.remaining() >= nameLen * 2) {
                        buf.position(buf.position() + nameLen * 2)
                    }
                }
            }
        }
        return list
    }

    fun exportAse(colors: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        header.put("ASEF".toByteArray(Charsets.US_ASCII))
        header.putShort(1)
        header.putShort(0)
        header.putInt(colors.size)
        out.write(header.array())

        colors.forEachIndexed { idx, c ->
            val nameUtf16 = "C${idx + 1}\u0000".toByteArray(Charsets.UTF_16BE)
            val blockDataSize = 2 + nameUtf16.size + 4 + 12 + 2
            val block = ByteBuffer.allocate(6 + blockDataSize).order(ByteOrder.BIG_ENDIAN)
            block.putShort(0x0001) // Color entry
            block.putInt(blockDataSize)
            block.putShort((nameUtf16.size / 2).toShort())
            block.put(nameUtf16)
            block.put("RGB ".toByteArray(Charsets.US_ASCII))
            block.putFloat(Color.red(c) / 255f)
            block.putFloat(Color.green(c) / 255f)
            block.putFloat(Color.blue(c) / 255f)
            block.putShort(0) // Global
            out.write(block.array())
        }
        return out.toByteArray()
    }

    fun importAse(bytes: ByteArray): List<Int> {
        if (bytes.size < 12) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val sig = ByteArray(4).also { buf.get(it) }
        if (String(sig, Charsets.US_ASCII) != "ASEF") return emptyList()
        buf.short; buf.short // version
        val blocks = buf.int.coerceIn(0, 2000)
        val list = mutableListOf<Int>()
        for (i in 0 until blocks) {
            if (buf.remaining() < 6) break
            val type = buf.short.toInt() and 0xFFFF
            val len = buf.int
            val nextPos = buf.position() + len
            if (type == 0x0001 && buf.remaining() >= 2) {
                val nameLen = buf.short.toInt() and 0xFFFF
                if (buf.remaining() >= nameLen * 2 + 16) {
                    buf.position(buf.position() + nameLen * 2)
                    val space = ByteArray(4).also { buf.get(it) }
                    if (String(space, Charsets.US_ASCII) == "RGB ") {
                        val r = (buf.float * 255f).roundToInt().coerceIn(0, 255)
                        val g = (buf.float * 255f).roundToInt().coerceIn(0, 255)
                        val b = (buf.float * 255f).roundToInt().coerceIn(0, 255)
                        list.add(Color.rgb(r, g, b))
                    }
                }
            }
            if (nextPos <= bytes.size) buf.position(nextPos) else break
        }
        return list
    }
}
