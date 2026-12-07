package com.example.ui.gallery

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.crypto.ProjectCryptoManager
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.*
import com.example.data.db.FolderEntity
import com.example.data.db.ProjectEntity
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    defaultBgArgb: Long,
    onOpenProject: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showNewProjectSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var moveFolderTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var unlockTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatus()
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let { viewModel.backupAll(it) } }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.restoreBackup(it) } }

    val photoImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { viewModel.importSharedImageAsProject(it, onOpenProject) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Brush, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(strings.appName, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            Text(
                                "Offline Creative Studio",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            photoImportLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("gallery_import_image_btn")
                    ) {
                        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = strings.importImage)
                    }
                    IconButton(
                        onClick = { backupLauncher.launch("DBDFL_Backup_${System.currentTimeMillis()}.zip") },
                        modifier = Modifier.testTag("gallery_backup_btn")
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = strings.backupAllZip)
                    }
                    IconButton(
                        onClick = { restoreLauncher.launch(arrayOf("application/zip")) },
                        modifier = Modifier.testTag("gallery_restore_btn")
                    ) {
                        Icon(Icons.Outlined.RestorePage, contentDescription = strings.restoreBackupZip)
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }, modifier = Modifier.testTag("gallery_sort_btn")) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sırala")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(strings.sortDate) },
                                onClick = { viewModel.setSortMode(GallerySortMode.DATE); showSortMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.sortName) },
                                onClick = { viewModel.setSortMode(GallerySortMode.NAME); showSortMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text(strings.sortFavorite) },
                                onClick = { viewModel.setSortMode(GallerySortMode.FAVORITE); showSortMenu = false }
                            )
                        }
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("gallery_settings_btn")) {
                        Icon(Icons.Outlined.Settings, contentDescription = strings.settings)
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewProjectSheet = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(strings.newProject) },
                modifier = Modifier.testTag("new_project_fab")
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (state.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }

            // Search + Tab Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = { Text(strings.searchProjects) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = strings.close)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("gallery_search_input")
                )

                SegmentedTabRow(
                    activeTab = state.activeTab,
                    onSelectTab = viewModel::setActiveTab,
                    strings = strings
                )
            }

            Spacer(Modifier.height(10.dp))

            // Project Types + Folders strip
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    FilterChip(
                        selected = state.selectedProjectType == null && state.selectedFolderId == null,
                        onClick = {
                            viewModel.setSelectedProjectType(null)
                            viewModel.setSelectedFolder(null)
                        },
                        label = { Text(strings.allProjects) }
                    )
                }
                items(ProjectType.entries) { type ->
                    val label = when (type) {
                        ProjectType.DRAWING -> strings.typeDrawing
                        ProjectType.DESIGN -> strings.typeDesign
                        ProjectType.PRESENTATION -> strings.typePresentation
                        ProjectType.COMIC -> strings.typeComic
                        ProjectType.ANIMATION -> strings.typeAnimation
                    }
                    FilterChip(
                        selected = state.selectedProjectType == type,
                        onClick = {
                            viewModel.setSelectedProjectType(if (state.selectedProjectType == type) null else type)
                        },
                        label = { Text(label) }
                    )
                }
                items(state.folders) { folder ->
                    InputChip(
                        selected = state.selectedFolderId == folder.id,
                        onClick = {
                            viewModel.setSelectedFolder(if (state.selectedFolderId == folder.id) null else folder.id)
                        },
                        label = { Text(folder.name) },
                        leadingIcon = { Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = strings.delete,
                                modifier = Modifier.size(15.dp).clickable { viewModel.deleteFolder(folder.id) }
                            )
                        }
                    )
                }
                item {
                    AssistChip(
                        onClick = { showNewFolderDialog = true },
                        label = { Text(strings.newFolder) },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            if (state.selectedProjectType != null && state.selectedProjectType != ProjectType.DRAWING) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Text(
                        text = strings.skeletonNotice,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (state.activeTab == GalleryTab.TRASH) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Text(
                        text = strings.trash30DaysNotice,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            val displayed = if (state.activeTab == GalleryTab.TRASH) state.trashedProjects else state.projects
            if (displayed.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (state.activeTab == GalleryTab.TRASH) Icons.Outlined.DeleteOutline else Icons.Outlined.Palette,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        )
                        Text(
                            if (state.activeTab == GalleryTab.TRASH) strings.trashEmptyHint else strings.emptyGalleryTitle,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (state.activeTab != GalleryTab.TRASH) {
                            Text(
                                strings.emptyGallerySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 215.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(displayed, key = { it.id }) { project ->
                        ProjectCard(
                            project = project,
                            isTrash = state.activeTab == GalleryTab.TRASH,
                            onClick = {
                                if (state.activeTab == GalleryTab.TRASH) return@ProjectCard
                                if (project.isEncrypted && viewModel.getCachedKey(project.id) == null) {
                                    unlockTarget = project
                                } else {
                                    onOpenProject(project.id)
                                }
                            },
                            onToggleFav = { viewModel.toggleFavorite(project.id) },
                            onDuplicate = { viewModel.duplicateProject(project.id) },
                            onRename = { renameTarget = project },
                            onMoveFolder = { moveFolderTarget = project },
                            onTrash = { viewModel.moveToTrash(project.id) },
                            onRestore = { viewModel.restoreFromTrash(project.id) },
                            onDeleteForever = { viewModel.deletePermanently(project.id) }
                        )
                    }
                }
            }
        }
    }

    if (showNewProjectSheet) {
        NewProjectDialog(
            defaultBgArgb = defaultBgArgb,
            onDismiss = { showNewProjectSheet = false },
            onCreate = { title, type, w, h, dpi, bg, pw, hint ->
                showNewProjectSheet = false
                viewModel.createProject(title, type, w, h, dpi, bg, pw, hint, onOpenProject)
            }
        )
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text(strings.newFolder) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text(strings.folders) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.createFolder(folderName)
                    showNewFolderDialog = false
                }) { Text(strings.create) }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(strings.rename) },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameProject(target.id, text)
                    renameTarget = null
                }) { Text(strings.confirm) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(strings.cancel) }
            }
        )
    }

    moveFolderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { moveFolderTarget = null },
            title = { Text(strings.folders) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        viewModel.moveToFolder(target.id, null)
                        moveFolderTarget = null
                    }) { Text(strings.allProjects) }
                    state.folders.forEach { f ->
                        TextButton(onClick = {
                            viewModel.moveToFolder(target.id, f.id)
                            moveFolderTarget = null
                        }) { Text(f.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { moveFolderTarget = null }) { Text(strings.close) }
            }
        )
    }

    unlockTarget?.let { target ->
        UnlockEncryptedProjectDialog(
            project = target,
            onDismiss = { unlockTarget = null },
            onVerifyPassword = { pw ->
                scope.launch {
                    val key = viewModel.verifyPassword(target, pw)
                    if (key != null) {
                        unlockTarget = null
                        onOpenProject(target.id)
                    }
                }
            },
            verifySuspend = { pw -> viewModel.verifyPassword(target, pw) != null },
            onBiometricUnlock = {
                val act = context as? FragmentActivity ?: return@UnlockEncryptedProjectDialog
                val cipher = runCatching {
                    ProjectCryptoManager.createDecryptCipherForBiometric(target.id, target.bioWrappedIvBase64)
                }.getOrNull() ?: return@UnlockEncryptedProjectDialog
                val prompt = BiometricPrompt(
                    act,
                    ContextCompat.getMainExecutor(act),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            val authedCipher = result.cryptoObject?.cipher ?: return
                            val key = runCatching {
                                ProjectCryptoManager.unwrapProjectKeyWithBiometricCipher(
                                    target.bioWrappedKeyBase64,
                                    authedCipher
                                )
                            }.getOrNull() ?: return
                            viewModel.cacheKey(target.id, key)
                            unlockTarget = null
                            onOpenProject(target.id)
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(strings.unlockProject)
                    .setSubtitle(target.title)
                    .setNegativeButtonText(strings.cancel)
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build()
                prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            }
        )
    }
}

@Composable
private fun SegmentedTabRow(
    activeTab: GalleryTab,
    onSelectTab: (GalleryTab) -> Unit,
    strings: com.example.core.i18n.AppStrings
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            GalleryTab.ACTIVE to strings.allProjects,
            GalleryTab.FAVORITES to strings.favorites,
            GalleryTab.TRASH to strings.trash
        ).forEach { (tab, label) ->
            val selected = activeTab == tab
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                modifier = Modifier.clickable { onSelectTab(tab) }
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: ProjectEntity,
    isTrash: Boolean,
    onClick: () -> Unit,
    onToggleFav: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: () -> Unit,
    onMoveFolder: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit
) {
    val strings = LocalAppStrings.current
    var menuExpanded by remember { mutableStateOf(false) }

    val thumbBitmap = remember(project.id, project.updatedAt, project.isEncrypted) {
        val path = if (project.isEncrypted) project.blurredThumbPath else project.thumbPath
        File(path).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("project_card_${project.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap.asImageBitmap(),
                        contentDescription = project.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (project.isEncrypted) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                            ) {
                                Icon(
                                    Icons.Filled.Lock,
                                    contentDescription = strings.encryptedBadge,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(10.dp).size(24.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(strings.encryptedBadge, style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }

                if (!isTrash) {
                    IconButton(
                        onClick = onToggleFav,
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Icon(
                            if (project.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = strings.favorites,
                            tint = if (project.isFavorite) Color(0xFFFFB020) else Color.White
                        )
                    }
                }

                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (isTrash) {
                            DropdownMenuItem(text = { Text(strings.restore) }, onClick = { menuExpanded = false; onRestore() })
                            DropdownMenuItem(text = { Text(strings.deleteForever) }, onClick = { menuExpanded = false; onDeleteForever() })
                        } else {
                            DropdownMenuItem(text = { Text(strings.rename) }, onClick = { menuExpanded = false; onRename() })
                            DropdownMenuItem(text = { Text(strings.duplicate) }, onClick = { menuExpanded = false; onDuplicate() })
                            DropdownMenuItem(text = { Text(strings.folders) }, onClick = { menuExpanded = false; onMoveFolder() })
                            DropdownMenuItem(text = { Text(strings.delete) }, onClick = { menuExpanded = false; onTrash() })
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${project.widthPx}×${project.heightPx} • ${project.dpi} DPI",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        SimpleDateFormat("dd.MM", Locale.getDefault()).format(Date(project.updatedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun NewProjectDialog(
    defaultBgArgb: Long,
    onDismiss: () -> Unit,
    onCreate: (String, ProjectType, Int, Int, Int, Long, String?, String) -> Unit
) {
    val strings = LocalAppStrings.current
    var title by remember { mutableStateOf("Yeni Çalışma") }
    var selectedType by remember { mutableStateOf(ProjectType.DRAWING) }
    var usePreset by remember { mutableStateOf(true) }
    var selectedPreset by remember { mutableStateOf(DefaultPresets.all.first()) }
    var unit by remember { mutableStateOf(UnitType.PX) }
    var widthInput by remember { mutableStateOf("2304") }
    var heightInput by remember { mutableStateOf("1440") }
    var dpiInput by remember { mutableStateOf("300") }
    var encrypt by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var passwordHint by remember { mutableStateOf("") }

    fun toPx(valStr: String, u: UnitType, dpi: Int): Int {
        val v = valStr.toFloatOrNull() ?: 1000f
        return when (u) {
            UnitType.PX -> v.roundToInt()
            UnitType.INCH -> (v * dpi).roundToInt()
            UnitType.CM -> (v / 2.54f * dpi).roundToInt()
            UnitType.MM -> (v / 25.4f * dpi).roundToInt()
        }.coerceIn(64, 8192)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.newProject) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(strings.projectName) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_project_title_input")
                )

                Text(strings.projectType, style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ProjectType.entries) { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = {
                                Text(
                                    when (t) {
                                        ProjectType.DRAWING -> strings.typeDrawing
                                        ProjectType.DESIGN -> strings.typeDesign
                                        ProjectType.PRESENTATION -> strings.typePresentation
                                        ProjectType.COMIC -> strings.typeComic
                                        ProjectType.ANIMATION -> strings.typeAnimation
                                    }
                                )
                            }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = usePreset, onClick = { usePreset = true }, label = { Text(strings.presets) })
                    FilterChip(selected = !usePreset, onClick = { usePreset = false }, label = { Text(strings.customSize) })
                }

                if (usePreset) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DefaultPresets.all.forEach { preset ->
                            val isSel = selectedPreset.id == preset.id
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedPreset = preset }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (strings.languageCode == "tr") preset.nameTr else preset.nameEn,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text("${preset.dpi} DPI", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = widthInput,
                            onValueChange = { widthInput = it },
                            label = { Text(strings.width) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = heightInput,
                            onValueChange = { heightInput = it },
                            label = { Text(strings.height) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dpiInput,
                            onValueChange = { dpiInput = it },
                            label = { Text(strings.dpi) },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        UnitType.entries.forEach { u ->
                            FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u.label) })
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.encryptProject, style = MaterialTheme.typography.titleSmall)
                    Switch(checked = encrypt, onCheckedChange = { encrypt = it })
                }

                if (encrypt) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(strings.projectPassword) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordHint,
                        onValueChange = { passwordHint = it },
                        label = { Text(strings.passwordHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = strings.passwordWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !encrypt || password.isNotEmpty(),
                onClick = {
                    val dpi = if (usePreset) selectedPreset.dpi else (dpiInput.toIntOrNull() ?: 300).coerceIn(72, 600)
                    val w = if (usePreset) selectedPreset.widthPx else toPx(widthInput, unit, dpi)
                    val h = if (usePreset) selectedPreset.heightPx else toPx(heightInput, unit, dpi)
                    onCreate(title, selectedType, w, h, dpi, defaultBgArgb, if (encrypt) password else null, passwordHint)
                },
                modifier = Modifier.testTag("confirm_create_project_btn")
            ) {
                Text(strings.create)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
private fun UnlockEncryptedProjectDialog(
    project: ProjectEntity,
    onDismiss: () -> Unit,
    onVerifyPassword: (String) -> Unit,
    verifySuspend: suspend (String) -> Boolean,
    onBiometricUnlock: () -> Unit
) {
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.unlockProject) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(project.title, style = MaterialTheme.typography.titleSmall)
                if (project.passwordHint.isNotBlank()) {
                    Text("${strings.passwordHint}: ${project.passwordHint}", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; errorMsg = null },
                    label = { Text(strings.projectPassword) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    isError = errorMsg != null,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (project.biometricEnabled) {
                    OutlinedButton(onClick = onBiometricUnlock, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.unlockWithFingerprint)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                scope.launch {
                    val ok = verifySuspend(password)
                    if (ok) {
                        onVerifyPassword(password)
                    } else {
                        errorMsg = strings.wrongPassword
                    }
                }
            }) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
