package com.example.ui.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalAppStrings
import com.example.core.model.AdjustmentType
import com.example.core.model.BlendModeType
import com.example.core.model.LayerType
import com.example.data.storage.LayerDocumentData
import kotlin.math.roundToInt

@Composable
fun LayersPanel(
    layers: List<LayerDocumentData>,
    activeLayerId: String?,
    layerLimitWarning: Boolean,
    recommendedMaxLayers: Int,
    panelOpacity: Float,
    onSelectLayer: (String) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onUpdateLayer: (String, (LayerDocumentData) -> LayerDocumentData) -> Unit,
    onToggleMask: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onMoveOrder: (Int, Int) -> Unit,
    onMergeDown: (String) -> Unit,
    onMergeVisible: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    var showAddMenu by remember { mutableStateOf(false) }
    var showBlendMenu by remember { mutableStateOf(false) }
    val activeLayer = layers.firstOrNull { it.id == activeLayerId }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = panelOpacity),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shadowElevation = 10.dp,
        modifier = modifier.width(300.dp).fillMaxHeight(0.84f)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${strings.layers} (${layers.size}/$recommendedMaxLayers)", style = MaterialTheme.typography.titleMedium)
                Row {
                    Box {
                        IconButton(onClick = { showAddMenu = true }, modifier = Modifier.testTag("layers_add_btn")) {
                            Icon(Icons.Filled.Add, contentDescription = strings.addLayer)
                        }
                        DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                            DropdownMenuItem(text = { Text(strings.addLayer) }, onClick = { showAddMenu = false; onAddLayer(LayerType.RASTER) })
                            DropdownMenuItem(text = { Text(strings.addFolder) }, onClick = { showAddMenu = false; onAddLayer(LayerType.FOLDER) })
                            DropdownMenuItem(text = { Text(strings.addTextLayer) }, onClick = { showAddMenu = false; onAddLayer(LayerType.TEXT) })
                            DropdownMenuItem(text = { Text(strings.addAdjustmentLayer) }, onClick = { showAddMenu = false; onAddLayer(LayerType.ADJUSTMENT) })
                            DropdownMenuItem(text = { Text(strings.addFillLayer) }, onClick = { showAddMenu = false; onAddLayer(LayerType.FILL) })
                            DropdownMenuItem(text = { Text(strings.referenceLayer) }, onClick = { showAddMenu = false; onAddLayer(LayerType.REFERENCE) })
                        }
                    }
                    IconButton(onClick = onMergeVisible) {
                        Icon(Icons.Filled.Layers, contentDescription = strings.mergeVisible)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = strings.close)
                    }
                }
            }

            if (layerLimitWarning) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    Text(
                        text = strings.layerLimitWarning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            // Active layer controls (Opacity & Blend Mode)
            if (activeLayer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        OutlinedButton(onClick = { showBlendMenu = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(
                                if (strings.languageCode == "tr") activeLayer.blendMode.nameTr else activeLayer.blendMode.nameEn,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = showBlendMenu,
                            onDismissRequest = { showBlendMenu = false },
                            modifier = Modifier.heightIn(max = 300.dp)
                        ) {
                            BlendModeType.entries.forEach { bm ->
                                DropdownMenuItem(
                                    text = { Text(if (strings.languageCode == "tr") bm.nameTr else bm.nameEn) },
                                    onClick = {
                                        onUpdateLayer(activeLayer.id) { it.copy(blendMode = bm) }
                                        showBlendMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Slider(
                        value = activeLayer.opacity,
                        onValueChange = { v -> onUpdateLayer(activeLayer.id) { it.copy(opacity = v) } },
                        modifier = Modifier.weight(1f)
                    )
                    Text("${(activeLayer.opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                }

                if (activeLayer.type == LayerType.ADJUSTMENT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        AdjustmentType.entries.forEach { adj ->
                            FilterChip(
                                selected = activeLayer.adjustmentType == adj,
                                onClick = { onUpdateLayer(activeLayer.id) { it.copy(adjustmentType = adj) } },
                                label = { Text(if (strings.languageCode == "tr") adj.nameTr else adj.nameEn, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Slider(
                        value = activeLayer.adjustmentParam1,
                        valueRange = -1f..1f,
                        onValueChange = { v -> onUpdateLayer(activeLayer.id) { it.copy(adjustmentParam1 = v) } }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(layers, key = { _, l -> l.id }) { index, layer ->
                    val isSelected = layer.id == activeLayerId
                    var itemMenu by remember { mutableStateOf(false) }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectLayer(layer.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    layer.bitmap != null -> Image(
                                        bitmap = layer.bitmap.asImageBitmap(),
                                        contentDescription = layer.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    layer.type == LayerType.FOLDER -> Icon(Icons.Filled.Folder, contentDescription = null)
                                    layer.type == LayerType.TEXT -> Icon(Icons.Filled.TextFields, contentDescription = null)
                                    layer.type == LayerType.ADJUSTMENT -> Icon(Icons.Filled.Tune, contentDescription = null)
                                    else -> Box(modifier = Modifier.fillMaxSize().background(Color(layer.fillColorArgb)))
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = layer.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (layer.locked) Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(12.dp))
                                    if (layer.alphaLock) Text("α", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    if (layer.clippingMask) Text("↴", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    if (layer.hasMask) Text("M", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    if (layer.type == LayerType.REFERENCE) Text("REF", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }

                            IconButton(
                                onClick = { onUpdateLayer(layer.id) { it.copy(visible = !it.visible) } },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (layer.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Box {
                                IconButton(onClick = { itemMenu = true }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = itemMenu, onDismissRequest = { itemMenu = false }) {
                                    DropdownMenuItem(text = { Text("Yukarı Taşı") }, onClick = { itemMenu = false; onMoveOrder(index, (index - 1).coerceAtLeast(0)) })
                                    DropdownMenuItem(text = { Text("Aşağı Taşı") }, onClick = { itemMenu = false; onMoveOrder(index, (index + 1).coerceAtMost(layers.lastIndex)) })
                                    DropdownMenuItem(text = { Text(strings.lockLayer) }, onClick = { itemMenu = false; onUpdateLayer(layer.id) { it.copy(locked = !it.locked) } })
                                    DropdownMenuItem(text = { Text(strings.alphaLock) }, onClick = { itemMenu = false; onUpdateLayer(layer.id) { it.copy(alphaLock = !it.alphaLock) } })
                                    DropdownMenuItem(text = { Text(strings.clippingMask) }, onClick = { itemMenu = false; onUpdateLayer(layer.id) { it.copy(clippingMask = !it.clippingMask) } })
                                    DropdownMenuItem(text = { Text(strings.layerMask) }, onClick = { itemMenu = false; onToggleMask(layer.id) })
                                    DropdownMenuItem(text = { Text(strings.duplicate) }, onClick = { itemMenu = false; onDuplicateLayer(layer.id) })
                                    DropdownMenuItem(text = { Text(strings.mergeDown) }, onClick = { itemMenu = false; onMergeDown(layer.id) })
                                    DropdownMenuItem(text = { Text(strings.delete) }, onClick = { itemMenu = false; onDeleteLayer(layer.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
