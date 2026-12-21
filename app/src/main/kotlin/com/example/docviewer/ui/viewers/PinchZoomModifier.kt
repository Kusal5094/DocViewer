package com.example.docviewer.ui.viewers

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.hypot

data class PinchZoomEvent(
    val newScale: Float,
    val zoomRatio: Float,
    val prevCentroid: Offset,
    val currCentroid: Offset,
)

/**
 * Smooth two-finger pinch-to-zoom modifier that ONLY intercepts multi-touch
 * pinch gestures (2+ fingers) on PointerEventPass.Initial and reports the exact
 * finger midpoint (centroid) so callers zoom directly into where the user's
 * fingers are placed rather than the top-left corner.
 */
fun Modifier.pinchToZoom(
    scale: Float,
    minScale: Float = 0.7f,
    maxScale: Float = 3.5f,
    onPinchingChange: (Boolean) -> Unit = {},
    onZoomEvent: (PinchZoomEvent) -> Unit,
): Modifier = composed {
    val latestScale by rememberUpdatedState(scale)
    val latestOnZoom by rememberUpdatedState(onZoomEvent)
    val latestOnPinching by rememberUpdatedState(onPinchingChange)

    pointerInput(minScale, maxScale) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var current = latestScale
            var prevDistance = 0f
            var prevCentroid = Offset.Zero
            var trackedId0: androidx.compose.ui.input.pointer.PointerId? = null
            var trackedId1: androidx.compose.ui.input.pointer.PointerId? = null
            var pinching = false
            try {
                do {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.size >= 2) {
                        if (!pinching) {
                            pinching = true
                            latestOnPinching(true)
                        }
                        val c0 = pressed.firstOrNull { it.id == trackedId0 } ?: pressed[0]
                        val c1 = pressed.firstOrNull { it.id == trackedId1 && it.id != c0.id }
                            ?: pressed.first { it.id != c0.id }
                        if (c0.id != trackedId0 || c1.id != trackedId1) {
                            trackedId0 = c0.id
                            trackedId1 = c1.id
                            prevDistance = 0f
                        }
                        val p0 = c0.position
                        val p1 = c1.position
                        val dist = hypot(p0.x - p1.x, p0.y - p1.y)
                        val centroid = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                        if (prevDistance > 10f && dist > 10f) {
                            val rawRatio = dist / prevDistance
                            if (rawRatio.isFinite()) {
                                val nextScale = (current * rawRatio).coerceIn(minScale, maxScale)
                                val effectiveRatio = if (current > 0f) nextScale / current else 1f
                                val panMoved = hypot(centroid.x - prevCentroid.x, centroid.y - prevCentroid.y)
                                if (abs(effectiveRatio - 1f) > 0.002f || panMoved > 1f) {
                                    current = nextScale
                                    latestOnZoom(
                                        PinchZoomEvent(
                                            newScale = nextScale,
                                            zoomRatio = effectiveRatio,
                                            prevCentroid = prevCentroid,
                                            currCentroid = centroid,
                                        )
                                    )
                                }
                            }
                        }
                        prevDistance = dist
                        prevCentroid = centroid
                        event.changes.forEach { it.consume() }
                    } else {
                        trackedId0 = null
                        trackedId1 = null
                        prevDistance = 0f
                        prevCentroid = Offset.Zero
                        if (pinching) {
                            pinching = false
                            latestOnPinching(false)
                        }
                        current = latestScale
                    }
                } while (event.changes.any { it.pressed })
            } finally {
                if (pinching) {
                    latestOnPinching(false)
                }
            }
        }
    }
}
