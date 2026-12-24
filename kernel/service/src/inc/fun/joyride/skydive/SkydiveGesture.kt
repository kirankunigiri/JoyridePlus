package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Dispatches touch gestures via stock AccessibilityService. Main thread only. */
internal class SkydiveGesture(
    private val ax: SkydiveWindows,
    private val screen: Rect,
    private val overlay: SkydiveOverlays,
    private val holdLimitMs: Long,
) {
    private val main = Handler(Looper.getMainLooper())
    private var pendingDrag: PendingDrag? = null
    private var lastId = 0L

    private inner class PendingDrag(val id: Long, startX: Float, startY: Float) {
        val points = mutableListOf(PointF(startX, startY))
        var cancelled = false
        val expiry = Runnable { if (pendingDrag === this) cancel() }

        fun clear() {
            main.removeCallbacks(expiry)
            if (pendingDrag === this) pendingDrag = null
        }
    }

    fun cancel(id: Long? = null) {
        if (id != null) {
            if (id < lastId) return
            lastId = id
        }
        val drag = pendingDrag ?: return
        if (drag.cancelled) return
        drag.cancelled = true
        drag.clear()
    }

    private fun at(x: Float, y: Float) = Path().apply { moveTo(x, y) }

    fun apply(method: String, p: JSONObject, width: Int, height: Int, done: (Boolean) -> Unit) {
        val sx = screen.width().toFloat() / width
        val sy = screen.height().toFloat() / height
        val x = p.optInt("x", p.optInt("from_x", -1)) * sx
        val y = p.optInt("y", p.optInt("from_y", -1)) * sy
        if (!screen.contains(x.toInt(), y.toInt())) return done(false)
        val phase = p.optString("phase")
        val id = p.optLong("gesture_id", -1)
        val drag = pendingDrag
        if (drag != null && (drag.cancelled || method != "drag" ||
                id != drag.id || id <= 0 || (phase != "move" && phase != "up"))) return done(false)
        if (phase == "down" && id <= lastId) return done(false)
        overlay.point(x, y, method == "click" || phase == "down" || (method == "drag" && phase.isEmpty()))
        when (method) {
            "skydive_cursor" -> done(true)
            "click" -> {
                val duration = if (p.optString("mouse_button") == "right") 600L else 50L
                dispatch(StrokeDescription(at(x, y), 0L, duration), done)
            }
            "drag" -> when (phase) {
                "down" -> {
                    lastId = id
                    val next = PendingDrag(id, x, y)
                    pendingDrag = next
                    main.postDelayed(next.expiry, holdLimitMs)
                    done(true)
                }
                "move" -> {
                    if (drag == null) return done(false)
                    val last = drag.points.last()
                    if (hypot((x - last.x).toDouble(), (y - last.y).toDouble()) >= 1.0) {
                        drag.points.add(PointF(x, y))
                    }
                    done(true)
                }
                "up" -> {
                    if (drag == null) return done(false)
                    val last = drag.points.last()
                    if (hypot((x - last.x).toDouble(), (y - last.y).toDouble()) >= 1.0) {
                        drag.points.add(PointF(x, y))
                    }
                    val pts = drag.points.toList()
                    drag.clear()
                    dispatchBufferedDrag(pts, done)
                }
                "" -> {
                    val endX = p.getInt("to_x") * sx
                    val endY = p.getInt("to_y") * sy
                    if (p.optBoolean("pointer_drag")) {
                        overlay.point(endX, endY, false, DRAG_MS)
                        dispatchSettledSwipe(PointF(x, y), PointF(endX, endY), DRAG_MS, done)
                    } else {
                        dispatchClampedScroll(x, y, endX, endY, done)
                    }
                }
                else -> done(false)
            }
            else -> done(false)
        }
    }

    private fun dispatchBufferedDrag(points: List<PointF>, done: (Boolean) -> Unit) {
        val first = points.first()
        val last = points.last()
        var totalDist = 0.0
        for (i in 1 until points.size) {
            totalDist += hypot(
                (points[i].x - points[i - 1].x).toDouble(),
                (points[i].y - points[i - 1].y).toDouble(),
            )
        }
        if (totalDist < 4.0) {
            dispatch(StrokeDescription(at(first.x, first.y), 0L, 50L), done)
            return
        }
        val path = Path().apply {
            moveTo(first.x, first.y)
            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        }
        overlay.point(last.x, last.y, false, DRAG_MS)
        val moveStroke = StrokeDescription(path, 0L, DRAG_MS, true)
        dispatchGesture(GestureDescription.Builder().addStroke(moveStroke).build()) { ok ->
            if (!ok) return@dispatchGesture done(false)
            val settle = moveStroke.continueStroke(at(last.x, last.y), 0L, SETTLE_MS, false)
            dispatchGesture(GestureDescription.Builder().addStroke(settle).build(), done)
        }
    }

    private fun dispatchSettledSwipe(start: PointF, end: PointF, durationMs: Long, done: (Boolean) -> Unit) {
        val path = at(start.x, start.y).apply { lineTo(end.x, end.y) }
        val moveStroke = StrokeDescription(path, 0L, durationMs, true)
        dispatchGesture(GestureDescription.Builder().addStroke(moveStroke).build()) { ok ->
            if (!ok) return@dispatchGesture done(false)
            val settle = moveStroke.continueStroke(at(end.x, end.y), 0L, SETTLE_MS, false)
            dispatchGesture(GestureDescription.Builder().addStroke(settle).build(), done)
        }
    }

    private fun dispatchClampedScroll(fromX: Float, fromY: Float, toX: Float, toY: Float, done: (Boolean) -> Unit) {
        val dx = toX - fromX
        val dy = toY - fromY
        val centerX = (fromX + toX) * 0.5f
        val centerY = (fromY + toY) * 0.5f
        val (sx, ex) = scrollAxis(centerX, dx, screen.width(), screen.left)
        val (sy, ey) = scrollAxis(centerY, dy, screen.height(), screen.top)
        overlay.point(ex, ey, false, SCROLL_MS)
        val path = at(sx, sy).apply { lineTo(ex, ey) }
        dispatch(StrokeDescription(path, 0L, SCROLL_MS), done)
    }

    private fun scrollAxis(center: Float, delta: Float, size: Int, origin: Int): Pair<Float, Float> {
        if (abs(delta) < 0.5f) return center to center
        val dist = abs(delta).coerceIn(size * 0.12f, size * 0.65f)
        val margin = size * 0.10f
        val low = (center - dist / 2f).coerceIn(origin + margin, origin + size - margin - dist)
        return if (delta < 0f) (low + dist) to low else low to (low + dist)
    }

    fun pinch(p: JSONObject, width: Int, height: Int, done: (Boolean) -> Unit) {
        if (pendingDrag != null || width <= 0 || height <= 0) return done(false)
        val sx = screen.width().toFloat() / width
        val sy = screen.height().toFloat() / height
        val rawX = p.optDouble("x", width / 2.0).toFloat() * sx
        val rawY = p.optDouble("y", height / 2.0).toFloat() * sy
        if (!screen.contains(rawX.roundToInt(), rawY.roundToInt())) return done(false)

        val zoomIn = p.optBoolean("zoom_in", true)
        val scaleName = p.optString("scale", "medium").lowercase()
        val (innerFraction, outerFraction, durationMs) = when (scaleName) {
            "small" -> Triple(0.14, 0.34, 300L)
            "large" -> Triple(0.12, 0.64, 400L)
            else -> Triple(0.14, 0.48, 350L)
        }

        val density = ax.resources.displayMetrics.density
        val minMargin = (36f * density).roundToInt()
        val marginX = maxOf((screen.width() * 0.06).roundToInt(), minMargin).coerceAtMost(screen.width() / 4)
        val marginY = maxOf((screen.height() * 0.06).roundToInt(), minMargin).coerceAtMost(screen.height() / 4)
        val safeLeft = screen.left + marginX
        val safeRight = (screen.right - marginX).coerceAtLeast(safeLeft + 1)
        val safeTop = screen.top + marginY
        val safeBottom = (screen.bottom - marginY).coerceAtLeast(safeTop + 1)
        val safeW = (safeRight - safeLeft).toDouble()
        val safeH = (safeBottom - safeTop).toDouble()
        val base = minOf(screen.width(), screen.height()).toDouble()
        val maxDiag = hypot(safeW, safeH)
        val outerSpan = (base * outerFraction).coerceAtMost(maxDiag * 0.94)
        val innerSpan = (base * innerFraction).coerceAtMost(outerSpan * 0.45)
        val halfOuter = outerSpan / 2.0
        val halfInner = innerSpan / 2.0

        var cx = rawX.toDouble().coerceIn(safeLeft.toDouble(), safeRight.toDouble())
        var cy = rawY.toDouble().coerceIn(safeTop.toDouble(), safeBottom.toDouble())
        val availX = minOf(cx - safeLeft, safeRight - cx)
        val availY = minOf(cy - safeTop, safeBottom - cy)
        val sqrtHalf = sqrt(0.5)
        val (ux, uy) = when {
            availX >= halfOuter * sqrtHalf && availY >= halfOuter * sqrtHalf -> sqrtHalf to -sqrtHalf
            hypot(availX, availY) >= halfOuter -> {
                val len = hypot(availX, availY)
                (availX / len) to (-availY / len)
            }
            safeH / 2.0 >= halfOuter && availX < availY -> 0.0 to -1.0
            safeW / 2.0 >= halfOuter && availY < availX -> 1.0 to 0.0
            else -> (safeW / maxDiag) to (-safeH / maxDiag)
        }

        val extX = halfOuter * abs(ux)
        val extY = halfOuter * abs(uy)
        cx = if (safeLeft + extX <= safeRight - extX) cx.coerceIn(safeLeft + extX, safeRight - extX) else (safeLeft + safeRight) / 2.0
        cy = if (safeTop + extY <= safeBottom - extY) cy.coerceIn(safeTop + extY, safeBottom - extY) else (safeTop + safeBottom) / 2.0

        fun clamp(px: Double, py: Double) = PointF(
            px.toFloat().coerceIn(safeLeft.toFloat(), safeRight.toFloat()),
            py.toFloat().coerceIn(safeTop.toFloat(), safeBottom.toFloat()),
        )
        val innerA = clamp(cx - halfInner * ux, cy - halfInner * uy)
        val innerB = clamp(cx + halfInner * ux, cy + halfInner * uy)
        val outerA = clamp(cx - halfOuter * ux, cy - halfOuter * uy)
        val outerB = clamp(cx + halfOuter * ux, cy + halfOuter * uy)

        val startA = if (zoomIn) innerA else outerA
        val endA = if (zoomIn) outerA else innerA
        val startB = if (zoomIn) innerB else outerB
        val endB = if (zoomIn) outerB else innerB

        Log.i(
            "Joyride",
            "Pinch ${if (zoomIn) "in" else "out"} ($scaleName) center=(${cx.roundToInt()},${cy.roundToInt()}) " +
                "A=(${startA.x.roundToInt()},${startA.y.roundToInt()})->(${endA.x.roundToInt()},${endA.y.roundToInt()}) " +
                "B=(${startB.x.roundToInt()},${startB.y.roundToInt()})->(${endB.x.roundToInt()},${endB.y.roundToInt()})",
        )
        overlay.pinch(
            cx.toFloat(), cy.toFloat(),
            startA.x, startA.y, endA.x, endA.y,
            startB.x, startB.y, endB.x, endB.y,
            durationMs,
        )

        // Phase 1: staggered touchdown (0ms / 16ms) + smooth move to endpoints, held open.
        // Phase 2: stationary settle at endpoints (zero release velocity, avoids map bounce) + staggered lift.
        val pathA = at(startA.x, startA.y).apply { lineTo(endA.x, endA.y) }
        val pathB = at(startB.x, startB.y).apply { lineTo(endB.x, endB.y) }
        val moveA = StrokeDescription(pathA, 0L, durationMs, true)
        val moveB = StrokeDescription(pathB, STAGGER_MS, (durationMs - STAGGER_MS).coerceAtLeast(1L), true)
        val moveGesture = GestureDescription.Builder()
            .addStroke(moveA)
            .addStroke(moveB)
            .build()
        dispatchGesture(moveGesture) { moved ->
            if (!moved) {
                Log.w("Joyride", "Pinch move phase cancelled")
                return@dispatchGesture done(false)
            }
            val settleA = moveA.continueStroke(at(endA.x, endA.y), 0L, PINCH_SETTLE_MS + STAGGER_MS, false)
            val settleB = moveB.continueStroke(at(endB.x, endB.y), 0L, PINCH_SETTLE_MS, false)
            val settleGesture = GestureDescription.Builder()
                .addStroke(settleA)
                .addStroke(settleB)
                .build()
            dispatchGesture(settleGesture) { settled ->
                if (!settled) Log.w("Joyride", "Pinch settle phase cancelled")
                done(settled)
            }
        }
    }

    private fun dispatch(stroke: StrokeDescription, done: (Boolean) -> Unit) {
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), done)
    }

    private fun dispatchGesture(gesture: GestureDescription, done: (Boolean) -> Unit) {
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription) = done(true)
            override fun onCancelled(description: GestureDescription) = done(false)
        }
        val accepted = try { ax.dispatchGesture(gesture, callback, main) }
        catch (e: RuntimeException) {
            Log.w("Joyride", "Touch dispatch failed", e)
            false
        }
        if (!accepted) done(false)
    }

    private companion object {
        const val DRAG_MS = 350L
        const val SCROLL_MS = 300L
        const val SETTLE_MS = 32L
        const val PINCH_SETTLE_MS = 40L
        const val STAGGER_MS = 16L
    }
}
