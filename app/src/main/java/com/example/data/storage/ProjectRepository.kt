package com.example.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Base64
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.model.*
import com.example.data.db.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.SecretKey

data class LayerDocumentData(
    val id: String,
    val name: String,
    val type: LayerType,
    val blendMode: BlendModeType,
    val opacity: Float,
    val visible: Boolean,
    val locked: Boolean,
    val alphaLock: Boolean,
    val clippingMask: Boolean,
    val hasMask: Boolean,
    val isExpanded: Boolean = true,
    val parentFolderId: String? = null,
    val textContent: String = "",
    val textSize: Float = 48f,
    val textColorArgb: Int = 0xFF111827.toInt(),
    val textX: Float = 120f,
    val textY: Float = 160f,
    val fillColorArgb: Int = 0xFF22D3EE.toInt(),
    val adjustmentType: AdjustmentType = AdjustmentType.BRIGHTNESS_CONTRAST,
    val adjustmentParam1: Float = 0f,
    val adjustmentParam2: Float = 0f,
    val bitmap: Bitmap? = null,
    val maskBitmap: Bitmap? = null
)

data class LoadedProjectBundle(
    val project: ProjectEntity,
    val layers: List<LayerDocumentData>,
    val activeLayerId: String?
)

data class VersionSnapshotInfo(
    val fileName: String,
    val timestamp: Long,
    val sizeBytes: Long
)

class ProjectRepository(
    private val context: Context,
    private val db: AppDatabase
) {
    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "thumbs").apply { mkdirs() }
    private val versionsDir = File(context.filesDir, "versions").apply { mkdirs() }
    private val recoveryDir = File(context.filesDir, "recovery").apply { mkdirs() }

    val activeProjects: Flow<List<ProjectEntity>> = db.projectDao().observeActive()
    val trashedProjects: Flow<List<ProjectEntity>> = db.projectDao().observeTrashed()
    val folders: Flow<List<FolderEntity>> = db.folderDao().observeAll()
    val customBrushes: Flow<List<CustomBrushEntity>> = db.brushDao().observeAll()
    val palettes: Flow<List<ColorPaletteEntity>> = db.paletteDao().observeAll()

    suspend fun purgeExpiredTrash() = withContext(Dispatchers.IO) {
        val thirtyDaysMs = 30L * 24L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - thirtyDaysMs
        val expired = db.projectDao().getAllOnce().filter {
            it.isTrashed && it.trashedAt != null && it.trashedAt < cutoff
        }
        expired.forEach { deleteProjectPermanently(it.id) }
        db.projectDao().purgeExpiredTrash(cutoff)
    }

    suspend fun createFolder(name: String): FolderEntity = withContext(Dispatchers.IO) {
        val folder = FolderEntity(id = UUID.randomUUID().toString(), name = name.trim())
        db.folderDao().upsert(folder)
        folder
    }

    suspend fun deleteFolder(folderId: String) = withContext(Dispatchers.IO) {
        db.projectDao().clearFolder(folderId)
        db.folderDao().deleteById(folderId)
    }

    suspend fun createNewProject(
        title: String,
        type: ProjectType,
        widthPx: Int,
        heightPx: Int,
        dpi: Int,
        bgColorArgb: Long,
        folderId: String? = null,
        password: CharArray? = null,
        passwordHint: String = ""
    ): Pair<ProjectEntity, SecretKey?> = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val isEncrypted = password != null && password.isNotEmpty()
        val salt = if (isEncrypted) ProjectCryptoManager.generateSalt() else ByteArray(0)
        val key = if (password != null && password.isNotEmpty()) ProjectCryptoManager.deriveKey(password, salt) else null

        val dbdflFile = File(projectsDir, "$id.dbdfl")
        val thumbFile = File(thumbsDir, "${id}_thumb.png")
        val blurredFile = File(thumbsDir, "${id}_blur.png")

        val baseLayerBitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val initialLayer = LayerDocumentData(
            id = UUID.randomUUID().toString(),
            name = "Katman 1",
            type = LayerType.RASTER,
            blendMode = BlendModeType.NORMAL,
            opacity = 1f,
            visible = true,
            locked = false,
            alphaLock = false,
            clippingMask = false,
            hasMask = false,
            bitmap = baseLayerBitmap
        )

        val entity = ProjectEntity(
            id = id,
            title = title.ifBlank { "Adsız Proje" },
            projectType = type.id,
            folderId = folderId,
            widthPx = widthPx,
            heightPx = heightPx,
            dpi = dpi,
            bgColorArgb = bgColorArgb,
            isEncrypted = isEncrypted,
            passwordHint = passwordHint,
            saltBase64 = if (isEncrypted) Base64.encodeToString(salt, Base64.NO_WRAP) else "",
            thumbPath = thumbFile.absolutePath,
            blurredThumbPath = blurredFile.absolutePath,
            dbdflPath = dbdflFile.absolutePath
        )

        val composite = renderThumbnail(widthPx, heightPx, bgColorArgb, listOf(initialLayer))
        saveProjectBundle(entity, listOf(initialLayer), initialLayer.id, composite, key, createSnapshot = false)
        baseLayerBitmap.recycle()
        composite.recycle()
        db.projectDao().upsert(entity)
        entity to key
    }

    suspend fun saveProjectBundle(
        project: ProjectEntity,
        layers: List<LayerDocumentData>,
        activeLayerId: String?,
        thumbnail: Bitmap,
        encryptionKey: SecretKey?,
        createSnapshot: Boolean = true,
        isRecoverySave: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val zipBytes = serializeDbdflZip(project, layers, activeLayerId, thumbnail)
        val payloadBytes = if (project.isEncrypted) {
            val key = requireNotNull(encryptionKey) { "Encryption key required for encrypted project" }
            ProjectCryptoManager.encryptBytes(zipBytes, key)
        } else {
            zipBytes
        }

        val targetFile = if (isRecoverySave) {
            File(recoveryDir, "${project.id}.dbdfl")
        } else {
            File(project.dbdflPath)
        }
        targetFile.parentFile?.mkdirs()
        targetFile.writeBytes(payloadBytes)

        if (!isRecoverySave) {
            saveThumbnails(project, thumbnail, encryptionKey)
            if (createSnapshot) {
                writeVersionSnapshot(project.id, payloadBytes)
            }
            db.projectDao().upsert(
                project.copy(
                    updatedAt = System.currentTimeMillis(),
                    hasDirtyRecovery = false
                )
            )
            File(recoveryDir, "${project.id}.dbdfl").delete()
        } else {
            db.projectDao().upsert(project.copy(hasDirtyRecovery = true))
        }
    }

    private fun saveThumbnails(project: ProjectEntity, thumbnail: Bitmap, key: SecretKey?) {
        val thumbOut = ByteArrayOutputStream()
        thumbnail.compress(Bitmap.CompressFormat.PNG, 90, thumbOut)
        val thumbBytes = thumbOut.toByteArray()
        val thumbFile = File(project.thumbPath)
        if (project.isEncrypted && key != null) {
            thumbFile.writeBytes(ProjectCryptoManager.encryptBytes(thumbBytes, key))
            val blurred = createBlurredThumbnail(thumbnail)
            FileOutputStream(File(project.blurredThumbPath)).use { out ->
                blurred.compress(Bitmap.CompressFormat.PNG, 85, out)
            }
            blurred.recycle()
        } else {
            thumbFile.writeBytes(thumbBytes)
        }
    }

    private fun createBlurredThumbnail(src: Bitmap): Bitmap {
        val tiny = Bitmap.createScaledBitmap(src, 18, 12, true)
        val up = Bitmap.createScaledBitmap(tiny, 240, 160, true)
        tiny.recycle()
        return up
    }

    private fun writeVersionSnapshot(projectId: String, payloadBytes: ByteArray) {
        val dir = File(versionsDir, projectId).apply { mkdirs() }
        val snap = File(dir, "v_${System.currentTimeMillis()}.dbdfl")
        snap.writeBytes(payloadBytes)
        val all = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        if (all.size > 10) {
            all.drop(10).forEach { it.delete() }
        }
    }

    suspend fun getVersionSnapshots(projectId: String): List<VersionSnapshotInfo> = withContext(Dispatchers.IO) {
        val dir = File(versionsDir, projectId)
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.map { VersionSnapshotInfo(it.name, it.lastModified(), it.length()) }
            ?: emptyList()
    }

    suspend fun loadProjectBundle(
        projectId: String,
        encryptionKey: SecretKey? = null,
        fromRecovery: Boolean = false,
        snapshotFileName: String? = null
    ): LoadedProjectBundle? = withContext(Dispatchers.IO) {
        val project = db.projectDao().getById(projectId) ?: return@withContext null
        val file = when {
            snapshotFileName != null -> File(File(versionsDir, projectId), snapshotFileName)
            fromRecovery -> File(recoveryDir, "$projectId.dbdfl")
            else -> File(project.dbdflPath)
        }
        if (!file.exists()) return@withContext null
        val raw = file.readBytes()
        val zipBytes = if (project.isEncrypted) {
            val key = encryptionKey ?: return@withContext null
            ProjectCryptoManager.decryptBytes(raw, key)
        } else {
            raw
        }
        deserializeDbdflZip(project, zipBytes)
    }

    suspend fun clearRecoveryFlag(projectId: String) = withContext(Dispatchers.IO) {
        File(recoveryDir, "$projectId.dbdfl").delete()
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(hasDirtyRecovery = false))
        }
    }

    suspend fun verifyProjectPassword(project: ProjectEntity, password: CharArray): SecretKey? = withContext(Dispatchers.IO) {
        runCatching {
            val salt = Base64.decode(project.saltBase64, Base64.NO_WRAP)
            val key = ProjectCryptoManager.deriveKey(password, salt)
            val raw = File(project.dbdflPath).readBytes()
            ProjectCryptoManager.decryptBytes(raw, key)
            key
        }.getOrNull()
    }

    suspend fun enableBiometricForProject(
        projectId: String,
        wrappedKeyB64: String,
        wrappedIvB64: String
    ) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(
                it.copy(
                    biometricEnabled = true,
                    bioWrappedKeyBase64 = wrappedKeyB64,
                    bioWrappedIvBase64 = wrappedIvB64
                )
            )
        }
    }

    suspend fun loadDecryptedThumbnail(project: ProjectEntity, key: SecretKey): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = ProjectCryptoManager.decryptBytes(File(project.thumbPath).readBytes(), key)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    suspend fun toggleFavorite(projectId: String) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(isFavorite = !it.isFavorite))
        }
    }

    suspend fun renameProject(projectId: String, newTitle: String) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(title = newTitle.trim(), updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun moveToFolder(projectId: String, folderId: String?) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(folderId = folderId))
        }
    }

    suspend fun duplicateProject(projectId: String): ProjectEntity? = withContext(Dispatchers.IO) {
        val src = db.projectDao().getById(projectId) ?: return@withContext null
        val newId = UUID.randomUUID().toString()
        val newDbdfl = File(projectsDir, "$newId.dbdfl")
        val newThumb = File(thumbsDir, "${newId}_thumb.png")
        val newBlur = File(thumbsDir, "${newId}_blur.png")
        File(src.dbdflPath).takeIf { it.exists() }?.copyTo(newDbdfl, overwrite = true)
        File(src.thumbPath).takeIf { it.exists() }?.copyTo(newThumb, overwrite = true)
        File(src.blurredThumbPath).takeIf { it.exists() }?.copyTo(newBlur, overwrite = true)
        val copy = src.copy(
            id = newId,
            title = "${src.title} (Kopya)",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            biometricEnabled = false,
            bioWrappedKeyBase64 = "",
            bioWrappedIvBase64 = "",
            dbdflPath = newDbdfl.absolutePath,
            thumbPath = newThumb.absolutePath,
            blurredThumbPath = newBlur.absolutePath
        )
        db.projectDao().upsert(copy)
        copy
    }

    suspend fun moveToTrash(projectId: String) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(isTrashed = true, trashedAt = System.currentTimeMillis()))
        }
    }

    suspend fun restoreFromTrash(projectId: String) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let {
            db.projectDao().upsert(it.copy(isTrashed = false, trashedAt = null))
        }
    }

    suspend fun deleteProjectPermanently(projectId: String) = withContext(Dispatchers.IO) {
        db.projectDao().getById(projectId)?.let { p ->
            File(p.dbdflPath).delete()
            File(p.thumbPath).delete()
            File(p.blurredThumbPath).delete()
        }
        File(versionsDir, projectId).deleteRecursively()
        File(recoveryDir, "$projectId.dbdfl").delete()
        ProjectCryptoManager.deleteBiometricKey(projectId)
        db.projectDao().deleteById(projectId)
    }

    suspend fun backupAllToZip(outStream: OutputStream) = withContext(Dispatchers.IO) {
        val projects = db.projectDao().getAllOnce()
        val indexJson = JSONArray()
        ZipOutputStream(BufferedOutputStream(outStream)).use { zos ->
            projects.forEach { p ->
                indexJson.put(JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("projectType", p.projectType)
                    put("widthPx", p.widthPx)
                    put("heightPx", p.heightPx)
                    put("dpi", p.dpi)
                    put("bgColorArgb", p.bgColorArgb)
                    put("createdAt", p.createdAt)
                    put("updatedAt", p.updatedAt)
                    put("isFavorite", p.isFavorite)
                    put("isEncrypted", p.isEncrypted)
                    put("passwordHint", p.passwordHint)
                    put("saltBase64", p.saltBase64)
                })
                val df = File(p.dbdflPath)
                if (df.exists()) {
                    zos.putNextEntry(ZipEntry("projects/${p.id}.dbdfl"))
                    zos.write(df.readBytes())
                    zos.closeEntry()
                }
                val tf = File(p.thumbPath)
                if (tf.exists()) {
                    zos.putNextEntry(ZipEntry("thumbs/${p.id}_thumb.png"))
                    zos.write(tf.readBytes())
                    zos.closeEntry()
                }
                val bf = File(p.blurredThumbPath)
                if (bf.exists()) {
                    zos.putNextEntry(ZipEntry("thumbs/${p.id}_blur.png"))
                    zos.write(bf.readBytes())
                    zos.closeEntry()
                }
            }
            zos.putNextEntry(ZipEntry("backup_index.json"))
            zos.write(indexJson.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    suspend fun restoreAllFromZip(inStream: InputStream): Int = withContext(Dispatchers.IO) {
        var restoredCount = 0
        var indexArray: JSONArray? = null
        val filesMap = mutableMapOf<String, ByteArray>()

        ZipInputStream(BufferedInputStream(inStream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && isSafeZipEntryName(name)) {
                    val data = zis.readBytes()
                    if (name == "backup_index.json") {
                        indexArray = JSONArray(String(data, Charsets.UTF_8))
                    } else {
                        filesMap[name] = data
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val arr = indexArray ?: return@withContext 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val dbdflBytes = filesMap["projects/$id.dbdfl"] ?: continue
            val dbdflOut = File(projectsDir, "$id.dbdfl").apply { writeBytes(dbdflBytes) }
            val thumbOut = File(thumbsDir, "${id}_thumb.png").apply {
                filesMap["thumbs/${id}_thumb.png"]?.let { writeBytes(it) }
            }
            val blurOut = File(thumbsDir, "${id}_blur.png").apply {
                filesMap["thumbs/${id}_blur.png"]?.let { writeBytes(it) }
            }
            val entity = ProjectEntity(
                id = id,
                title = o.optString("title", "Yedek Proje"),
                projectType = o.optString("projectType", ProjectType.DRAWING.id),
                widthPx = o.optInt("widthPx", 1920),
                heightPx = o.optInt("heightPx", 1080),
                dpi = o.optInt("dpi", 300),
                bgColorArgb = o.optLong("bgColorArgb", 0xFFFFFFFF),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                isFavorite = o.optBoolean("isFavorite", false),
                isEncrypted = o.optBoolean("isEncrypted", false),
                passwordHint = o.optString("passwordHint", ""),
                saltBase64 = o.optString("saltBase64", ""),
                thumbPath = thumbOut.absolutePath,
                blurredThumbPath = blurOut.absolutePath,
                dbdflPath = dbdflOut.absolutePath
            )
            db.projectDao().upsert(entity)
            restoredCount++
        }
        restoredCount
    }

    suspend fun saveCustomBrush(brush: BrushPreset) = withContext(Dispatchers.IO) {
        val json = serializeBrush(brush)
        db.brushDao().upsert(CustomBrushEntity(brush.id, brush.name, json))
    }

    suspend fun deleteCustomBrush(id: String) = withContext(Dispatchers.IO) {
        db.brushDao().deleteById(id)
    }

    suspend fun savePalette(id: String, name: String, colors: List<Int>) = withContext(Dispatchers.IO) {
        val arr = JSONArray().apply { colors.forEach { put(it) } }.toString()
        db.paletteDao().upsert(ColorPaletteEntity(id, name, arr))
    }

    suspend fun deletePalette(id: String) = withContext(Dispatchers.IO) {
        db.paletteDao().deleteById(id)
    }

    private fun serializeDbdflZip(
        project: ProjectEntity,
        layers: List<LayerDocumentData>,
        activeLayerId: String?,
        thumbnail: Bitmap
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(BufferedOutputStream(baos)).use { zos ->
            val layersArr = JSONArray()
            layers.forEach { layer ->
                layersArr.put(JSONObject().apply {
                    put("id", layer.id)
                    put("name", layer.name)
                    put("type", layer.type.id)
                    put("blendMode", layer.blendMode.id)
                    put("opacity", layer.opacity.toDouble())
                    put("visible", layer.visible)
                    put("locked", layer.locked)
                    put("alphaLock", layer.alphaLock)
                    put("clippingMask", layer.clippingMask)
                    put("hasMask", layer.hasMask)
                    put("isExpanded", layer.isExpanded)
                    put("parentFolderId", layer.parentFolderId ?: JSONObject.NULL)
                    put("textContent", layer.textContent)
                    put("textSize", layer.textSize.toDouble())
                    put("textColorArgb", layer.textColorArgb)
                    put("textX", layer.textX.toDouble())
                    put("textY", layer.textY.toDouble())
                    put("fillColorArgb", layer.fillColorArgb)
                    put("adjustmentType", layer.adjustmentType.id)
                    put("adjustmentParam1", layer.adjustmentParam1.toDouble())
                    put("adjustmentParam2", layer.adjustmentParam2.toDouble())
                })
                layer.bitmap?.let { bmp ->
                    zos.putNextEntry(ZipEntry("layers/layer_${layer.id}.png"))
                    val bOut = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, bOut)
                    zos.write(bOut.toByteArray())
                    zos.closeEntry()
                }
                if (layer.hasMask && layer.maskBitmap != null) {
                    zos.putNextEntry(ZipEntry("layers/mask_${layer.id}.png"))
                    val mOut = ByteArrayOutputStream()
                    layer.maskBitmap.compress(Bitmap.CompressFormat.PNG, 100, mOut)
                    zos.write(mOut.toByteArray())
                    zos.closeEntry()
                }
            }

            val manifest = JSONObject().apply {
                put("formatVersion", 1)
                put("projectId", project.id)
                put("title", project.title)
                put("widthPx", project.widthPx)
                put("heightPx", project.heightPx)
                put("dpi", project.dpi)
                put("bgColorArgb", project.bgColorArgb)
                put("activeLayerId", activeLayerId ?: "")
                put("layers", layersArr)
            }
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("thumbnail.png"))
            val tOut = ByteArrayOutputStream()
            thumbnail.compress(Bitmap.CompressFormat.PNG, 90, tOut)
            zos.write(tOut.toByteArray())
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun deserializeDbdflZip(project: ProjectEntity, zipBytes: ByteArray): LoadedProjectBundle? {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && isSafeZipEntryName(entry.name)) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val manifestBytes = entries["manifest.json"] ?: return null
        val manifest = JSONObject(String(manifestBytes, Charsets.UTF_8))
        val layersArr = manifest.getJSONArray("layers")
        val loadedLayers = mutableListOf<LayerDocumentData>()
        for (i in 0 until layersArr.length()) {
            val o = layersArr.getJSONObject(i)
            val id = o.getString("id")
            val bmpBytes = entries["layers/layer_$id.png"]
            val bmp = bmpBytes?.let {
                BitmapFactory.decodeByteArray(it, 0, it.size)?.copy(Bitmap.Config.ARGB_8888, true)
            }
            val maskBytes = entries["layers/mask_$id.png"]
            val maskBmp = maskBytes?.let {
                BitmapFactory.decodeByteArray(it, 0, it.size)?.copy(Bitmap.Config.ARGB_8888, true)
            }
            val parentRaw = if (o.isNull("parentFolderId")) null else o.optString("parentFolderId").takeIf { it.isNotBlank() }
            loadedLayers.add(
                LayerDocumentData(
                    id = id,
                    name = o.optString("name", "Katman ${i + 1}"),
                    type = LayerType.entries.firstOrNull { it.id == o.optString("type") } ?: LayerType.RASTER,
                    blendMode = BlendModeType.entries.firstOrNull { it.id == o.optString("blendMode") } ?: BlendModeType.NORMAL,
                    opacity = o.optDouble("opacity", 1.0).toFloat(),
                    visible = o.optBoolean("visible", true),
                    locked = o.optBoolean("locked", false),
                    alphaLock = o.optBoolean("alphaLock", false),
                    clippingMask = o.optBoolean("clippingMask", false),
                    hasMask = o.optBoolean("hasMask", false),
                    isExpanded = o.optBoolean("isExpanded", true),
                    parentFolderId = parentRaw,
                    textContent = o.optString("textContent", ""),
                    textSize = o.optDouble("textSize", 48.0).toFloat(),
                    textColorArgb = o.optInt("textColorArgb", 0xFF111827.toInt()),
                    textX = o.optDouble("textX", 120.0).toFloat(),
                    textY = o.optDouble("textY", 160.0).toFloat(),
                    fillColorArgb = o.optInt("fillColorArgb", 0xFF22D3EE.toInt()),
                    adjustmentType = AdjustmentType.entries.firstOrNull { it.id == o.optString("adjustmentType") }
                        ?: AdjustmentType.BRIGHTNESS_CONTRAST,
                    adjustmentParam1 = o.optDouble("adjustmentParam1", 0.0).toFloat(),
                    adjustmentParam2 = o.optDouble("adjustmentParam2", 0.0).toFloat(),
                    bitmap = bmp,
                    maskBitmap = maskBmp
                )
            )
        }
        return LoadedProjectBundle(
            project = project,
            layers = loadedLayers,
            activeLayerId = manifest.optString("activeLayerId").takeIf { it.isNotBlank() }
        )
    }

    private fun isSafeZipEntryName(name: String): Boolean {
        return !name.startsWith("/") && !name.contains("..") && !name.contains("\\")
    }

    private fun renderThumbnail(w: Int, h: Int, bgArgb: Long, layers: List<LayerDocumentData>): Bitmap {
        val scale = minOf(360f / w.coerceAtLeast(1), 240f / h.coerceAtLeast(1), 1f)
        val tw = (w * scale).toInt().coerceAtLeast(64)
        val th = (h * scale).toInt().coerceAtLeast(64)
        val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgArgb.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        layers.filter { it.visible && it.bitmap != null }.forEach { layer ->
            paint.alpha = (layer.opacity * 255).toInt()
            canvas.save()
            canvas.scale(scale, scale)
            canvas.drawBitmap(layer.bitmap!!, 0f, 0f, paint)
            canvas.restore()
        }
        return bmp
    }

    companion object {
        fun serializeBrush(b: BrushPreset): String = JSONObject().apply {
            put("id", b.id)
            put("name", b.name)
            put("kind", b.kind.id)
            put("size", b.size.toDouble())
            put("opacity", b.opacity.toDouble())
            put("flow", b.flow.toDouble())
            put("hardness", b.hardness.toDouble())
            put("spacing", b.spacing.toDouble())
            put("pressureToSize", b.pressureToSize.toDouble())
            put("pressureToOpacity", b.pressureToOpacity.toDouble())
            put("tiltToShape", b.tiltToShape.toDouble())
            put("tiltToDirection", b.tiltToDirection)
            put("scatter", b.scatter.toDouble())
            put("angleJitter", b.angleJitter.toDouble())
            put("colorJitter", b.colorJitter.toDouble())
            put("stabilizer", b.stabilizer)
            put("streamLine", b.streamLine.toDouble())
            put("stringMode", b.stringMode)
            put("stringLengthPx", b.stringLengthPx.toDouble())
            put("texture", b.texture.id)
            put("nibShape", b.nibShape.id)
        }.toString(2)

        fun deserializeBrush(raw: String): BrushPreset? = runCatching {
            val o = JSONObject(raw)
            BrushPreset(
                id = o.optString("id").takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                name = o.optString("name", "Özel Fırça"),
                kind = BrushKind.entries.firstOrNull { it.id == o.optString("kind") } ?: BrushKind.ROUND,
                size = o.optDouble("size", 24.0).toFloat(),
                opacity = o.optDouble("opacity", 1.0).toFloat(),
                flow = o.optDouble("flow", 1.0).toFloat(),
                hardness = o.optDouble("hardness", 0.85).toFloat(),
                spacing = o.optDouble("spacing", 0.12).toFloat(),
                pressureToSize = o.optDouble("pressureToSize", 0.8).toFloat(),
                pressureToOpacity = o.optDouble("pressureToOpacity", 0.25).toFloat(),
                tiltToShape = o.optDouble("tiltToShape", 0.4).toFloat(),
                tiltToDirection = o.optBoolean("tiltToDirection", true),
                scatter = o.optDouble("scatter", 0.0).toFloat(),
                angleJitter = o.optDouble("angleJitter", 0.0).toFloat(),
                colorJitter = o.optDouble("colorJitter", 0.0).toFloat(),
                stabilizer = o.optInt("stabilizer", 25),
                streamLine = o.optDouble("streamLine", 0.25).toFloat(),
                stringMode = o.optBoolean("stringMode", false),
                stringLengthPx = o.optDouble("stringLengthPx", 36.0).toFloat(),
                texture = BrushTextureType.entries.firstOrNull { it.id == o.optString("texture") } ?: BrushTextureType.NONE,
                nibShape = BrushNibShape.entries.firstOrNull { it.id == o.optString("nibShape") } ?: BrushNibShape.CIRCLE,
                isCustom = true
            )
        }.getOrNull()
    }
}
