package com.example.ui.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrushStudioSheet(
    activeBrush: BrushPreset,
    allBrushes: List<BrushPreset>,
    onSelectBrush: (BrushPreset) -> Unit,
    onUpdateBrush: ((BrushPreset) -> BrushPreset) -> Unit,
    onSaveNewBrush: (BrushPreset) -> Unit,
    onImportDbrush: (Uri) -> Unit,
    onExportDbrush: (Uri, BrushPreset) -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    var showAdvanced by remember { mutableStateOf(false) }
    var newBrushName by remember(activeBrush.id) { mutableStateOf("${activeBrush.name} Özel") }
    var showNewNameDialog by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImportDbrush)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { onExportDbrush(it, activeBrush) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.brushStudio, style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Text(strings.importDbrush)
                    }
                    OutlinedButton(onClick = { exportLauncher.launch("${activeBrush.name}.dbrush") }) {
                        Text(strings.exportDbrush)
                    }
                    Button(onClick = { showNewNameDialog = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.newBrush)
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(allBrushes, key = { it.id }) { b ->
                    val sel = b.id == activeBrush.id
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectBrush(b) },
                        label = { Text(b.name) },
                        leadingIcon = if (b.isCustom) {
                            { Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        } else null
                    )
                }
            }

            // Primary controls
            StudioSlider(strings.size, activeBrush.size, 1f..300f, "${activeBrush.size.roundToInt()} px") { v ->
                onUpdateBrush { it.copy(size = v) }
            }
            StudioSlider(strings.opacity, activeBrush.opacity * 100f, 1f..100f, "${(activeBrush.opacity * 100).roundToInt()}%") { v ->
                onUpdateBrush { it.copy(opacity = v / 100f) }
            }
            StudioSlider(strings.stabilizer, activeBrush.stabilizer.toFloat(), 0f..100f, "${activeBrush.stabilizer}%") { v ->
                onUpdateBrush { it.copy(stabilizer = v.roundToInt()) }
            }
            StudioSlider(strings.streamLine, activeBrush.streamLine * 100f, 0f..100f, "${(activeBrush.streamLine * 100).roundToInt()}%") { v ->
                onUpdateBrush { it.copy(streamLine = v / 100f) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.stringMode, style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = activeBrush.stringMode,
                    onCheckedChange = { chk -> onUpdateBrush { it.copy(stringMode = chk) } }
                )
            }

            // Collapsible advanced dynamics
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Gelişmiş Fırça Dinamikleri", style = MaterialTheme.typography.titleSmall)
                        Icon(
                            if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null
                        )
                    }
                    if (showAdvanced) {
                        Spacer(Modifier.height(8.dp))
                        StudioSlider(strings.flow, activeBrush.flow * 100f, 5f..100f, "${(activeBrush.flow * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(flow = v / 100f) }
                        }
                        StudioSlider(strings.hardness, activeBrush.hardness * 100f, 1f..100f, "${(activeBrush.hardness * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(hardness = v / 100f) }
                        }
                        StudioSlider(strings.spacing, activeBrush.spacing * 100f, 2f..80f, "${(activeBrush.spacing * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(spacing = v / 100f) }
                        }
                        StudioSlider(strings.pressureSize, activeBrush.pressureToSize * 100f, 0f..100f, "${(activeBrush.pressureToSize * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(pressureToSize = v / 100f) }
                        }
                        StudioSlider(strings.pressureOpacity, activeBrush.pressureToOpacity * 100f, 0f..100f, "${(activeBrush.pressureToOpacity * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(pressureToOpacity = v / 100f) }
                        }
                        StudioSlider(strings.tiltShape, activeBrush.tiltToShape * 100f, 0f..100f, "${(activeBrush.tiltToShape * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(tiltToShape = v / 100f) }
                        }
                        StudioSlider(strings.scatter, activeBrush.scatter * 100f, 0f..100f, "${(activeBrush.scatter * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(scatter = v / 100f) }
                        }
                        StudioSlider(strings.angleJitter, activeBrush.angleJitter * 100f, 0f..100f, "${(activeBrush.angleJitter * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(angleJitter = v / 100f) }
                        }
                        StudioSlider(strings.colorJitter, activeBrush.colorJitter * 100f, 0f..100f, "${(activeBrush.colorJitter * 100).roundToInt()}%") { v ->
                            onUpdateBrush { it.copy(colorJitter = v / 100f) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Uç Şekli", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(BrushNibShape.entries) { nib ->
                                FilterChip(
                                    selected = activeBrush.nibShape == nib,
                                    onClick = { onUpdateBrush { it.copy(nibShape = nib) } },
                                    label = { Text(nib.name) }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Doku", style = MaterialTheme.typography.labelLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(BrushTextureType.entries) { tex ->
                                FilterChip(
                                    selected = activeBrush.texture == tex,
                                    onClick = { onUpdateBrush { it.copy(texture = tex) } },
                                    label = { Text(tex.name) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewNameDialog) {
        AlertDialog(
            onDismissRequest = { showNewNameDialog = false },
            title = { Text(strings.newBrush) },
            text = {
                OutlinedTextField(
                    value = newBrushName,
                    onValueChange = { newBrushName = it },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSaveNewBrush(activeBrush.copy(name = newBrushName.ifBlank { "Özel Fırça" }))
                    showNewNameDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showNewNameDialog = false }) { Text(strings.cancel) }
            }
        )
    }
}

@Composable
fun StudioSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValueChange, valueRange = range)
    }
}
