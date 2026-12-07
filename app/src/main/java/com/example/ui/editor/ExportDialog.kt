package com.example.ui.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.ExportFormat
import com.example.data.storage.VersionSnapshotInfo
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

@Composable
fun ExportDialog(
    projectTitle: String,
    projectDpi: Int,
    onSaveToGallery: (ExportFormat, Boolean, Int, Int, Int) -> Unit,
    onSaveToSaf: (Uri, ExportFormat, Boolean, Int, Int, Int) -> Unit,
    onShare: suspend (ExportFormat, Boolean, Int, Int, Int) -> android.content.Intent?,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var format by remember { mutableStateOf(ExportFormat.PNG) }
    var transparentBg by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(92) }
    var scalePercent by remember { mutableIntStateOf(100) }
    var dpi by remember { mutableIntStateOf(projectDpi) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(format.mime)
    ) { uri ->
        uri?.let { onSaveToSaf(it, format, transparentBg, quality, scalePercent, dpi) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.export) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(strings.format, style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportFormat.entries.forEach { f ->
                        FilterChip(selected = format == f, onClick = { format = f }, label = { Text(f.label) })
                    }
                }

                if (format == ExportFormat.PNG) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.transparentBg, style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = transparentBg, onCheckedChange = { transparentBg = it })
                    }
                }

                if (format == ExportFormat.JPG || format == ExportFormat.WEBP) {
                    StudioSlider(strings.quality, quality.toFloat(), 10f..100f, "$quality%") {
                        quality = it.roundToInt()
                    }
                }

                StudioSlider(strings.scale, scalePercent.toFloat(), 25f..400f, "$scalePercent%") {
                    scalePercent = it.roundToInt()
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${strings.dpi}:", style = MaterialTheme.typography.bodySmall)
                    listOf(72, 150, 300, 600).forEach { d ->
                        FilterChip(selected = dpi == d, onClick = { dpi = d }, label = { Text("$d") })
                    }
                }

                if (format != ExportFormat.PDF) {
                    Button(
                        onClick = { onSaveToGallery(format, transparentBg, quality, scalePercent, dpi) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(strings.saveToGallery) }
                }

                OutlinedButton(
                    onClick = { safLauncher.launch("${projectTitle}.${format.ext}") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(strings.saveToLocation) }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val intent = onShare(format, transparentBg, quality, scalePercent, dpi)
                            if (intent != null) {
                                context.startActivity(android.content.Intent.createChooser(intent, strings.share))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(strings.share) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.close) }
        }
    )
}

@Composable
fun VersionHistoryDialog(
    versions: List<VersionSnapshotInfo>,
    onRestore: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val df = remember { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.versionHistory) },
        text = {
            if (versions.isEmpty()) {
                Text("Henüz kaydedilmiş sürüm yok.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(versions, key = { it.fileName }) { v ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(df.format(Date(v.timestamp)), style = MaterialTheme.typography.bodyMedium)
                                    Text("${v.sizeBytes / 1024} KB", style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { onRestore(v.fileName) }) {
                                    Text(strings.restoreVersion)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.close) }
        }
    )
}
