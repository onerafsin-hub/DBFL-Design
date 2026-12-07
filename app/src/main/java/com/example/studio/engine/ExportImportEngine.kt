package com.example.studio.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.model.ExportFormat
import com.example.data.storage.LayerDocumentData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

object ExportImportEngine {

    suspend fun renderExportBitmap(
        width: Int,
        height: Int,
        bgColorArgb: Int,
        transparentBg: Boolean,
        scalePercent: Int,
        layers: List<LayerDocumentData>
    ): Bitmap = withContext(Dispatchers.Default) {
        val base = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        LayerCompositor.composite(
            width = width,
            height = height,
            bgColorArgb = bgColorArgb,
            includeBackground = !transparentBg,
            layers = layers,
            outBitmap = base
        )
        if (scalePercent == 100) {
            base
        } else {
            val factor = (scalePercent / 100f).coerceIn(0.25f, 4f)
            val tw = (width * factor).toInt().coerceAtLeast(1)
            val th = (height * factor).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(base, tw, th, true)
            base.recycle()
            scaled
        }
    }

    suspend fun writeExportToStream(
        bitmap: Bitmap,
        format: ExportFormat,
        quality: Int,
        dpi: Int,
        outStream: OutputStream
    ) = withContext(Dispatchers.IO) {
        when (format) {
            ExportFormat.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, outStream)
            ExportFormat.JPG -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), outStream)
            ExportFormat.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality.coerceIn(10, 100), outStream)
                } else {
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, quality.coerceIn(10, 100), outStream)
                }
            }
            ExportFormat.PDF -> {
                val pdf = PdfDocument()
                val scaleTo72Dpi = 72f / dpi.coerceIn(72, 600)
                val pageW = (bitmap.width * scaleTo72Dpi).toInt().coerceAtLeast(72)
                val pageH = (bitmap.height * scaleTo72Dpi).toInt().coerceAtLeast(72)
                val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
                val page = pdf.startPage(pageInfo)
                val c: Canvas = page.canvas
                c.scale(pageW.toFloat() / bitmap.width, pageH.toFloat() / bitmap.height)
                c.drawBitmap(bitmap, 0f, 0f, null)
                pdf.finishPage(page)
                pdf.writeTo(outStream)
                pdf.close()
            }
        }
        outStream.flush()
    }

    suspend fun saveToGalleryMediaStore(
        context: Context,
        title: String,
        bitmap: Bitmap,
        format: ExportFormat,
        quality: Int,
        dpi: Int
    ): Uri? = withContext(Dispatchers.IO) {
        if (format == ExportFormat.PDF) return@withContext null
        val safeName = title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "_").ifBlank { "DBDFL_Artwork" }
        val fileName = "${safeName}_${System.currentTimeMillis()}.${format.ext}"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DBDFL Design")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        resolver.openOutputStream(uri)?.use { out ->
            writeExportToStream(bitmap, format, quality, dpi, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }

    suspend fun createShareIntent(
        context: Context,
        title: String,
        bitmap: Bitmap,
        format: ExportFormat,
        quality: Int,
        dpi: Int
    ): Intent = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "_").ifBlank { "DBDFL_Artwork" }
        val file = File(dir, "$safeName.${format.ext}")
        FileOutputStream(file).use { out ->
            writeExportToStream(bitmap, format, quality, dpi, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
