package com.orchestrator.app.ui.todos

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset

/**
 * Long-press drag state for a LazyColumn, keyed by lazy item key (not index) so it survives
 * other items being inserted. The caller keeps the order; [onMove] is asked to move the dragged
 * key onto a target key and returns true when it did (e.g. same section only).
 *
 * The dragged item is drawn at [draggedOffsetY] (translationY) and keeps its slot in the list,
 * so neighbours animate around it via `Modifier.animateItem()`.
 */
@Stable
class LazyDragDropState(
    private val listState: LazyListState,
    private val onMove: (fromKey: Any, toKey: Any) -> Boolean
) {
    var draggingKey by mutableStateOf<Any?>(null)
        private set

    /** Horizontal travel of the current drag (used for drag-to-nest / promote). */
    var dragX by mutableFloatStateOf(0f)
        private set

    private var draggedDelta by mutableFloatStateOf(0f)
    private var initialOffset by mutableIntStateOf(0)

    private val draggingInfo: LazyListItemInfo?
        get() = draggingKey?.let { key -> listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } }

    /** Vertical translation to apply to the dragged item. */
    val draggedOffsetY: Float
        get() = draggingInfo?.let { initialOffset + draggedDelta - it.offset } ?: 0f

    fun isDragging(key: Any): Boolean = draggingKey == key

    fun start(key: Any) {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        draggingKey = key
        initialOffset = info.offset
        draggedDelta = 0f
        dragX = 0f
    }

    fun drag(delta: Offset) {
        draggedDelta += delta.y
        dragX += delta.x
        checkSwap()
    }

    /** Ends the drag and returns the key that was being dragged. */
    fun end(): Any? {
        val key = draggingKey
        draggingKey = null
        draggedDelta = 0f
        dragX = 0f
        return key
    }

    private fun checkSwap() {
        val dragging = draggingInfo ?: return
        val top = dragging.offset + draggedOffsetY
        val middle = top + dragging.size / 2f
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            item.key != dragging.key && middle.toInt() in item.offset..(item.offset + item.size)
        } ?: return
        // Only swap once the dragged middle passes the target's middle, so it doesn't flicker.
        val targetMiddle = target.offset + target.size / 2f
        val passed = if (target.index > dragging.index) middle > targetMiddle else middle < targetMiddle
        if (passed) onMove(dragging.key, target.key)
    }

    /** Pixels per frame to scroll when the dragged item nears an edge (0 = none). */
    internal fun autoScrollAmount(): Float {
        val dragging = draggingInfo ?: return 0f
        val info = listState.layoutInfo
        val top = dragging.offset + draggedOffsetY
        val bottom = top + dragging.size
        val edge = dragging.size * 0.6f
        return when {
            bottom > info.viewportEndOffset - edge ->
                ((bottom - (info.viewportEndOffset - edge)) / edge).coerceIn(0f, 1f) * MAX_SCROLL
            top < info.viewportStartOffset + edge ->
                -((info.viewportStartOffset + edge - top) / edge).coerceIn(0f, 1f) * MAX_SCROLL
            else -> 0f
        }
    }

    internal suspend fun autoScrollLoop() {
        while (draggingKey != null) {
            withFrameNanos { }
            val amount = autoScrollAmount()
            if (amount != 0f) {
                // Visual position (initialOffset + draggedDelta) is unchanged, so the item
                // stays under the finger while the rows scroll beneath it.
                listState.scrollBy(amount)
                checkSwap()
            }
        }
    }

    private companion object {
        const val MAX_SCROLL = 24f
    }
}

@Composable
fun rememberLazyDragDropState(
    listState: LazyListState,
    onMove: (fromKey: Any, toKey: Any) -> Boolean
): LazyDragDropState {
    val currentOnMove by rememberUpdatedState(onMove)
    val state = remember(listState) { LazyDragDropState(listState) { from, to -> currentOnMove(from, to) } }
    LaunchedEffect(state, state.draggingKey != null) {
        if (state.draggingKey != null) state.autoScrollLoop()
    }
    return state
}
