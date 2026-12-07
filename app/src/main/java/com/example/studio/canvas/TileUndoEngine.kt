package com.example.studio.canvas

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Tile-based (256x256) diff memory and undo/redo manager.
 * Instead of cloning full canvas bitmaps per stroke, only modified 256x256 tiles are stored.
 */
object TileConstants {
    const val TILE_SIZE = 256
}

data class TileKey(val tx: Int, val ty: Int)

data class TilePatch(
    val tx: Int,
    val ty: Int,
    val width: Int,
    val height: Int,
    val beforePixels: IntArray,
    val afterPixels: IntArray
)

sealed class UndoAction {
    data class PixelDiff(
        val layerId: String,
        val patches: List<TilePatch>
    ) : UndoAction()

    data class LayerSnapshotReplace(
        val description: String,
        val beforeLayersMeta: List<LayerStateSnapshot>,
        val afterLayersMeta: List<LayerStateSnapshot>
    ) : UndoAction()
}

data class LayerStateSnapshot(
    val id: String,
    val name: String,
    val visible: Boolean,
    val opacity: Float,
    val locked: Boolean,
    val alphaLock: Boolean,
    val clippingMask: Boolean,
    val bitmapCopy: Bitmap?
)

class TileDiffRecorder(
    private val layerId: String,
    private val targetBitmap: Bitmap
) {
    private val savedBeforeTiles = LinkedHashMap<TileKey, IntArray>()
    private val width = targetBitmap.width
    private val height = targetBitmap.height

    fun markDirtyRect(left: Float, top: Float, right: Float, bottom: Float) {
        val minTx = max(0, (left / TileConstants.TILE_SIZE).toInt())
        val minTy = max(0, (top / TileConstants.TILE_SIZE).toInt())
        val maxTx = min(ceil(width.toDouble() / TileConstants.TILE_SIZE).toInt() - 1, (right / TileConstants.TILE_SIZE).toInt())
        val maxTy = min(ceil(height.toDouble() / TileConstants.TILE_SIZE).toInt() - 1, (bottom / TileConstants.TILE_SIZE).toInt())

        for (ty in minTy..maxTy) {
            for (tx in minTx..maxTx) {
                val key = TileKey(tx, ty)
                if (!savedBeforeTiles.containsKey(key)) {
                    savedBeforeTiles[key] = extractTile(targetBitmap, tx, ty)
                }
            }
        }
    }

    fun markFullBitmapDirty() {
        markDirtyRect(0f, 0f, width.toFloat(), height.toFloat())
    }

    fun finish(): UndoAction.PixelDiff? {
        if (savedBeforeTiles.isEmpty()) return null
        val patches = savedBeforeTiles.mapNotNull { (key, before) ->
            val after = extractTile(targetBitmap, key.tx, key.ty)
            if (before.contentEquals(after)) {
                null
            } else {
                val x0 = key.tx * TileConstants.TILE_SIZE
                val y0 = key.ty * TileConstants.TILE_SIZE
                val tw = min(TileConstants.TILE_SIZE, width - x0)
                val th = min(TileConstants.TILE_SIZE, height - y0)
                TilePatch(key.tx, key.ty, tw, th, before, after)
            }
        }
        return if (patches.isEmpty()) null else UndoAction.PixelDiff(layerId, patches)
    }

    private fun extractTile(bmp: Bitmap, tx: Int, ty: Int): IntArray {
        val x0 = tx * TileConstants.TILE_SIZE
        val y0 = ty * TileConstants.TILE_SIZE
        val tw = min(TileConstants.TILE_SIZE, bmp.width - x0).coerceAtLeast(1)
        val th = min(TileConstants.TILE_SIZE, bmp.height - y0).coerceAtLeast(1)
        val pixels = IntArray(tw * th)
        bmp.getPixels(pixels, 0, tw, x0, y0, tw, th)
        return pixels
    }
}

class UndoRedoManager(private var maxSteps: Int = 100) {
    private val undoStack = ArrayDeque<UndoAction>()
    private val redoStack = ArrayDeque<UndoAction>()

    fun setMaxSteps(steps: Int) {
        maxSteps = steps.coerceIn(10, 250)
        while (undoStack.size > maxSteps) undoStack.removeFirst()
    }

    fun push(action: UndoAction) {
        undoStack.addLast(action)
        while (undoStack.size > maxSteps) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()
    fun undoCount(): Int = undoStack.size
    fun redoCount(): Int = redoStack.size

    fun popUndo(): UndoAction? {
        val item = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(item)
        return item
    }

    fun popRedo(): UndoAction? {
        val item = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(item)
        return item
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    companion object {
        fun applyPatches(bitmap: Bitmap, patches: List<TilePatch>, useAfter: Boolean) {
            for (p in patches) {
                val x0 = p.tx * TileConstants.TILE_SIZE
                val y0 = p.ty * TileConstants.TILE_SIZE
                if (x0 + p.width <= bitmap.width && y0 + p.height <= bitmap.height) {
                    val src = if (useAfter) p.afterPixels else p.beforePixels
                    bitmap.setPixels(src, 0, p.width, x0, y0, p.width, p.height)
                }
            }
        }
    }
}

data class LayerMemoryBudget(
    val recommendedMaxLayers: Int,
    val hardWarnThreshold: Int,
    val perLayerMb: Float,
    val availableHeapMb: Float
)

fun computeLayerMemoryBudget(context: Context, widthPx: Int, heightPx: Int): LayerMemoryBudget {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)
    val jvmMaxMb = Runtime.getRuntime().maxMemory() / (1024f * 1024f)
    val perLayerMb = (widthPx.toLong() * heightPx.toLong() * 4L) / (1024f * 1024f)
    val safeHeapBudget = (jvmMaxMb * 0.55f).coerceAtLeast(64f)
    val maxLayers = (safeHeapBudget / perLayerMb.coerceAtLeast(0.5f)).toInt().coerceIn(8, 120)
    val warnAt = (maxLayers * 0.8f).toInt().coerceAtLeast(6)
    return LayerMemoryBudget(
        recommendedMaxLayers = maxLayers,
        hardWarnThreshold = warnAt,
        perLayerMb = perLayerMb,
        availableHeapMb = jvmMaxMb
    )
}
