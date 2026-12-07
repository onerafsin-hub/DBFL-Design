package com.example.ui.gallery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.model.ProjectType
import com.example.core.settings.SettingsRepository
import com.example.data.db.AppDatabase
import com.example.data.db.FolderEntity
import com.example.data.db.ProjectEntity
import com.example.data.storage.LayerDocumentData
import com.example.data.storage.ProjectRepository
import com.example.core.model.BlendModeType
import com.example.core.model.LayerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.crypto.SecretKey

enum class GallerySortMode { DATE, NAME, FAVORITE }
enum class GalleryTab { ACTIVE, FAVORITES, TRASH }

data class GalleryUiState(
    val projects: List<ProjectEntity> = emptyList(),
    val trashedProjects: List<ProjectEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val searchQuery: String = "",
    val selectedFolderId: String? = null,
    val selectedProjectType: ProjectType? = null,
    val sortMode: GallerySortMode = GallerySortMode.DATE,
    val activeTab: GalleryTab = GalleryTab.ACTIVE,
    val isBusy: Boolean = false,
    val statusMessage: String? = null
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    val projectRepo = ProjectRepository(application, db)
    val settingsRepo = SettingsRepository(application)

    private val searchQuery = MutableStateFlow("")
    private val selectedFolderId = MutableStateFlow<String?>(null)
    private val selectedProjectType = MutableStateFlow<ProjectType?>(null)
    private val sortMode = MutableStateFlow(GallerySortMode.DATE)
    private val activeTab = MutableStateFlow(GalleryTab.ACTIVE)
    private val isBusy = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    // Session cache for unlocked project keys (held only in memory)
    private val unlockedKeys = HashMap<String, SecretKey>()

    init {
        viewModelScope.launch {
            projectRepo.purgeExpiredTrash()
        }
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        projectRepo.activeProjects,
        projectRepo.trashedProjects,
        projectRepo.folders,
        searchQuery,
        selectedFolderId,
        selectedProjectType,
        sortMode,
        activeTab,
        isBusy,
        statusMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val active = values[0] as List<ProjectEntity>
        @Suppress("UNCHECKED_CAST")
        val trashed = values[1] as List<ProjectEntity>
        @Suppress("UNCHECKED_CAST")
        val folders = values[2] as List<FolderEntity>
        val query = values[3] as String
        val folderId = values[4] as String?
        val projType = values[5] as ProjectType?
        val sort = values[6] as GallerySortMode
        val tab = values[7] as GalleryTab
        val busy = values[8] as Boolean
        val msg = values[9] as String?

        val filtered = active.filter { p ->
            val matchQuery = query.isBlank() || p.title.contains(query, ignoreCase = true)
            val matchFolder = folderId == null || p.folderId == folderId
            val matchType = projType == null || p.projectType == projType.id
            val matchFav = tab != GalleryTab.FAVORITES || p.isFavorite
            matchQuery && matchFolder && matchType && matchFav
        }.let { list ->
            when (sort) {
                GallerySortMode.DATE -> list.sortedByDescending { it.updatedAt }
                GallerySortMode.NAME -> list.sortedBy { it.title.lowercase() }
                GallerySortMode.FAVORITE -> list.sortedWith(compareByDescending<ProjectEntity> { it.isFavorite }.thenByDescending { it.updatedAt })
            }
        }

        GalleryUiState(
            projects = filtered,
            trashedProjects = trashed,
            folders = folders,
            searchQuery = query,
            selectedFolderId = folderId,
            selectedProjectType = projType,
            sortMode = sort,
            activeTab = tab,
            isBusy = busy,
            statusMessage = msg
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GalleryUiState())

    fun setSearchQuery(q: String) { searchQuery.value = q }
    fun setSelectedFolder(id: String?) { selectedFolderId.value = id }
    fun setSelectedProjectType(type: ProjectType?) { selectedProjectType.value = type }
    fun setSortMode(mode: GallerySortMode) { sortMode.value = mode }
    fun setActiveTab(tab: GalleryTab) { activeTab.value = tab }
    fun clearStatus() { statusMessage.value = null }

    fun getCachedKey(projectId: String): SecretKey? = unlockedKeys[projectId]
    fun cacheKey(projectId: String, key: SecretKey) { unlockedKeys[projectId] = key }

    fun createProject(
        title: String,
        type: ProjectType,
        widthPx: Int,
        heightPx: Int,
        dpi: Int,
        bgColorArgb: Long,
        password: String?,
        passwordHint: String,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            isBusy.value = true
            val pwChars = password?.takeIf { it.isNotEmpty() }?.toCharArray()
            val (entity, key) = projectRepo.createNewProject(
                title = title,
                type = type,
                widthPx = widthPx.coerceIn(64, 8192),
                heightPx = heightPx.coerceIn(64, 8192),
                dpi = dpi.coerceIn(72, 600),
                bgColorArgb = bgColorArgb,
                folderId = selectedFolderId.value,
                password = pwChars,
                passwordHint = passwordHint
            )
            if (key != null) unlockedKeys[entity.id] = key
            isBusy.value = false
            onCreated(entity.id)
        }
    }

    fun importSharedImageAsProject(uri: Uri, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            isBusy.value = true
            val bmp = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)?.copy(Bitmap.Config.ARGB_8888, true)
                }
            }
            if (bmp != null) {
                val (entity, _) = projectRepo.createNewProject(
                    title = "İçe Aktarılan Görsel",
                    type = ProjectType.DRAWING,
                    widthPx = bmp.width.coerceIn(64, 4096),
                    heightPx = bmp.height.coerceIn(64, 4096),
                    dpi = 300,
                    bgColorArgb = 0xFFFFFFFF
                )
                val scaled = if (bmp.width != entity.widthPx || bmp.height != entity.heightPx) {
                    Bitmap.createScaledBitmap(bmp, entity.widthPx, entity.heightPx, true).also { bmp.recycle() }
                } else bmp
                val layer = LayerDocumentData(
                    id = UUID.randomUUID().toString(),
                    name = "Görsel Katmanı",
                    type = LayerType.RASTER,
                    blendMode = BlendModeType.NORMAL,
                    opacity = 1f,
                    visible = true,
                    locked = false,
                    alphaLock = false,
                    clippingMask = false,
                    hasMask = false,
                    bitmap = scaled
                )
                val thumb = Bitmap.createScaledBitmap(scaled, 320, (320f * scaled.height / scaled.width).toInt().coerceAtLeast(64), true)
                projectRepo.saveProjectBundle(entity, listOf(layer), layer.id, thumb, null, createSnapshot = false)
                scaled.recycle()
                thumb.recycle()
                isBusy.value = false
                onCreated(entity.id)
            } else {
                isBusy.value = false
            }
        }
    }

    suspend fun verifyPassword(project: ProjectEntity, password: String): SecretKey? {
        val key = projectRepo.verifyProjectPassword(project, password.toCharArray())
        if (key != null) unlockedKeys[project.id] = key
        return key
    }

    fun createFolder(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { projectRepo.createFolder(name) }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            if (selectedFolderId.value == folderId) selectedFolderId.value = null
            projectRepo.deleteFolder(folderId)
        }
    }

    fun toggleFavorite(projectId: String) {
        viewModelScope.launch { projectRepo.toggleFavorite(projectId) }
    }

    fun renameProject(projectId: String, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { projectRepo.renameProject(projectId, title) }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch { projectRepo.duplicateProject(projectId) }
    }

    fun moveToFolder(projectId: String, folderId: String?) {
        viewModelScope.launch { projectRepo.moveToFolder(projectId, folderId) }
    }

    fun moveToTrash(projectId: String) {
        viewModelScope.launch { projectRepo.moveToTrash(projectId) }
    }

    fun restoreFromTrash(projectId: String) {
        viewModelScope.launch { projectRepo.restoreFromTrash(projectId) }
    }

    fun deletePermanently(projectId: String) {
        viewModelScope.launch {
            unlockedKeys.remove(projectId)
            projectRepo.deleteProjectPermanently(projectId)
        }
    }

    fun backupAll(uri: Uri) {
        viewModelScope.launch {
            isBusy.value = true
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        projectRepo.backupAllToZip(out)
                    }
                }.isSuccess
            }
            isBusy.value = false
            statusMessage.value = if (ok) "Tüm projeler ZIP olarak yedeklendi." else "Yedekleme başarısız."
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            isBusy.value = true
            val count = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        projectRepo.restoreAllFromZip(input)
                    } ?: 0
                }.getOrDefault(0)
            }
            isBusy.value = false
            statusMessage.value = "$count proje yedekten geri yüklendi."
        }
    }
}
