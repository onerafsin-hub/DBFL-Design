package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.i18n.LocalAppStrings
import com.example.core.i18n.stringsFor
import com.example.core.model.AppSettings
import com.example.core.settings.SettingsRepository
import com.example.ui.editor.CanvasViewModel
import com.example.ui.editor.CanvasWorkspaceScreen
import com.example.ui.gallery.GalleryScreen
import com.example.ui.gallery.GalleryViewModel
import com.example.ui.settings.AppLockGate
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.DbdflTheme

class MainActivity : FragmentActivity() {

    private var pendingIncomingImageUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractIncomingImage(intent)

        setContent {
            val settingsRepo = remember { SettingsRepository(applicationContext) }
            val settings by settingsRepo.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
            var appUnlocked by remember { mutableStateOf(false) }

            val baseDensity = LocalDensity.current
            val scaledDensity = remember(baseDensity, settings.uiScale, settings.fontScale) {
                Density(
                    density = baseDensity.density * settings.uiScale,
                    fontScale = baseDensity.fontScale * settings.fontScale
                )
            }

            CompositionLocalProvider(
                LocalAppStrings provides stringsFor(settings.language),
                LocalDensity provides scaledDensity
            ) {
                DbdflTheme(
                    themeMode = settings.themeMode,
                    accentColor = Color(settings.accentColorArgb),
                    useDynamicColor = settings.useDynamicColor,
                    fontScale = settings.fontScale
                ) {
                    if (settings.appLockEnabled && settings.appLockPinHash.isNotEmpty() && !appUnlocked) {
                        AppLockGate(
                            pinHash = settings.appLockPinHash,
                            onUnlocked = { appUnlocked = true }
                        )
                    } else {
                        DbdflAppRoot(
                            settings = settings,
                            settingsRepo = settingsRepo,
                            incomingImageUri = pendingIncomingImageUri,
                            onConsumedIncomingImage = { pendingIncomingImageUri = null }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractIncomingImage(intent)
    }

    private fun extractIncomingImage(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) {
            pendingIncomingImageUri = uri
        }
    }
}

@Composable
private fun DbdflAppRoot(
    settings: AppSettings,
    settingsRepo: SettingsRepository,
    incomingImageUri: Uri?,
    onConsumedIncomingImage: () -> Unit
) {
    val navController = rememberNavController()
    val galleryViewModel: GalleryViewModel = viewModel()

    LaunchedEffect(incomingImageUri) {
        if (incomingImageUri != null) {
            galleryViewModel.importSharedImageAsProject(incomingImageUri) { newId ->
                onConsumedIncomingImage()
                navController.navigate("editor/$newId")
            }
        }
    }

    NavHost(navController = navController, startDestination = "gallery") {
        composable("gallery") {
            GalleryScreen(
                viewModel = galleryViewModel,
                defaultBgArgb = settings.defaultCanvasBgArgb,
                onOpenProject = { projectId ->
                    navController.navigate("editor/$projectId")
                },
                onOpenSettings = {
                    navController.navigate("settings")
                }
            )
        }

        composable(
            route = "editor/{projectId}",
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
            val canvasViewModel: CanvasViewModel = viewModel()
            val key = galleryViewModel.getCachedKey(projectId)
            CanvasWorkspaceScreen(
                viewModel = canvasViewModel,
                settings = settings,
                projectId = projectId,
                projectKey = key,
                onBackToGallery = {
                    navController.popBackStack("gallery", inclusive = false)
                },
                onOpenSettings = {
                    navController.navigate("settings")
                }
            )
        }

        composable("settings") {
            SettingsScreen(
                settings = settings,
                settingsRepo = settingsRepo,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
