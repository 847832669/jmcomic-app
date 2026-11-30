package com.denia.jmreader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
class ReaderZoomState {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize.Zero)
    fun reset() { scale = 1f; pan = Offset.Zero }
    fun transform(factor: Float, delta: Offset, center: Offset) {
        val old = scale
        scale = (scale * factor).coerceIn(1f, 4f)
        val focal = center - Offset(size.width / 2f, size.height / 2f)
        val moved = (pan - focal) * (scale / old) + focal + delta
        pan = Offset(moved.x.coerceIn(-size.width * (scale - 1) / 2, size.width * (scale - 1) / 2),
            moved.y.coerceIn(-size.height * (scale - 1) / 2, size.height * (scale - 1) / 2))
        if (scale <= 1.01f) reset()
    }
    fun toggle(center: Offset) { if (scale > 1.01f) reset() else transform(2f, Offset.Zero, center) }
}

/** Observes a real short tap without placing an input-blocking clickable above the list. */
@Composable
fun rememberReaderGestures(zoom: ReaderZoomState, options: ReaderOptions,
                           isScrolling: () -> Boolean, onTap: (Offset, IntSize) -> Unit,
                           onTouch: () -> Unit): Modifier {
    val currentOptions by rememberUpdatedState(options)
    val currentScrolling by rememberUpdatedState(isScrolling)
    val currentTap by rememberUpdatedState(onTap)
    val currentTouch by rememberUpdatedState(onTouch)
    return remember(zoom) {
        Modifier.pointerInput(zoom) {
            coroutineScope {
                var pendingTap: Job? = null
                var lastTapTime = 0L
                var lastTapPosition = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                    currentTouch()
                    val doubleTap = currentOptions.doubleTapZoom && down.uptimeMillis - lastTapTime in 1..240 &&
                        (down.position - lastTapPosition).getDistance() < viewConfiguration.touchSlop * 3
                    if (!doubleTap && pendingTap?.isActive == true) {
                        // Separate fast taps still execute both actions; only a true double tap is merged.
                        pendingTap?.cancel()
                        currentTap(lastTapPosition, size)
                    } else pendingTap?.cancel()
                    pendingTap = null
                    // Retry buttons and other children own their taps; observe after their Main pass.
                    val downFinal = awaitPointerEvent(PointerEventPass.Final)
                    var canceled = currentScrolling() || downFinal.changes.any { it.isConsumed }
                    var moved = false
                    var multi = false
                    var temporaryZoom = false
                    var released = false
                    var releaseTime = down.uptimeMillis
                    val initialScale = zoom.scale
                    val initialPan = zoom.pan
                    val pressJob = launch {
                        delay(viewConfiguration.longPressTimeoutMillis)
                        if (!canceled && !moved && !multi && !doubleTap && currentOptions.longPressZoom) {
                            temporaryZoom = true
                            zoom.transform(if (zoom.scale < 1.5f) 2f else 1f, Offset.Zero, down.position)
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) { canceled = true; break }
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            canceled = true
                        }
                        if (event.changes.size > 1) {
                            multi = true
                            canceled = true
                            pressJob.cancel()
                        }
                        if (multi || temporaryZoom || (zoom.scale > 1.01f && moved)) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != Offset.Unspecified && event.changes.any { it.pressed }) {
                                zoom.transform(if (multi) event.calculateZoom() else 1f, event.calculatePan(), center)
                            }
                            event.changes.forEach { it.consume() }
                        }
                        val childEvent = awaitPointerEvent(PointerEventPass.Final)
                        if (!multi && !temporaryZoom && zoom.scale <= 1.01f && childEvent.changes.any { it.isConsumed }) canceled = true
                        if (!change.pressed) {
                            released = true
                            releaseTime = change.uptimeMillis
                            break
                        }
                    }
                    pressJob.cancel()
                    if (temporaryZoom) { zoom.scale = initialScale; zoom.pan = initialPan }
                    if (released && !canceled && !temporaryZoom &&
                        releaseTime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                        if (doubleTap) {
                            zoom.toggle(down.position)
                            lastTapTime = 0
                        } else if (zoom.scale > 1.01f) {
                            // A short tap on an enlarged page restores it before navigation.
                            zoom.reset()
                            lastTapTime = 0
                        } else if (currentOptions.doubleTapZoom) {
                            lastTapTime = releaseTime
                            lastTapPosition = down.position
                            pendingTap = launch { delay(240); currentTap(down.position, size) }
                        } else {
                            currentTap(down.position, size)
                        }
                    } else lastTapTime = 0
                }
            }
        }
    }
}
