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

/** A continued stroke keeps one Android pointer down across separate commands. Main thread only. */
internal class SkydiveGesture(private val ax: SkydiveWindows, private val screen: Rect,
    private val overlay: SkydiveOverlays, private val holdLimitMs: Long) {
    private val main = Handler(Looper.getMainLooper())
    private var held: Touch? = null
    private var lastId = 0L

    private inner class Touch(val id: Long, var x: Float, var y: Float) {
        var stroke = StrokeDescription(at(x, y), 0, 16, true)
        var pending = false
        var cancelled = false
        val expiry = Runnable { if (held === this) cancel() }

        fun send(done: (Boolean) -> Unit) {
            pending = true
            dispatch(stroke) { ok ->
                pending = false
                if (!ok) clear()
                if (cancelled && ok) release {}
                done(ok && !cancelled)
            }
        }

        fun clear() {
            main.removeCallbacks(expiry)
            if (held === this) held = null
        }

        fun release(done: (Boolean) -> Unit) {
            clear()
            // Only continue the original pointer. Never retry a failed release as a new tap.
            dispatch(stroke.continueStroke(at(x, y), 0, 1, false), done)
        }
    }

    fun cancel(id: Long? = null) {
        // A cancel may arrive before its down, or after a later gesture has begun.
        if (id != null) {
            if (id < lastId) return
            lastId = id
        }
        val touch = held ?: return
        if (touch.cancelled) return
        touch.cancelled = true
        main.removeCallbacks(touch.expiry)
        if (!touch.pending) touch.release {}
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
        val touch = held
        if (touch != null && (touch.pending || touch.cancelled || method != "drag" ||
                id != touch.id || id <= 0 || (phase != "move" && phase != "up"))) return done(false)
        if (phase == "down" && id <= lastId) return done(false)
        overlay.point(x, y, method == "click" || phase == "down" || (method == "drag" && phase.isEmpty()))
        when (method) {
            "skydive_cursor" -> done(true)
            "click" -> dispatch(StrokeDescription(at(x, y), 0,
                if (p.optString("mouse_button") == "right") 600 else 45), done)
            "drag" -> when (phase) {
                "down" -> {
                    lastId = id
                    val next = Touch(id, x, y)
                    held = next
                    main.postDelayed(next.expiry, holdLimitMs)
                    next.send(done)
                }
                "move" -> {
                    if (touch == null) return done(false)
                    // Android rejects an empty continuation. Keep the existing pointer instead.
                    if (x == touch.x && y == touch.y) return done(true)
                    val path = at(touch.x, touch.y).apply { lineTo(x, y) }
                    touch.stroke = touch.stroke.continueStroke(path, 0, 32, true)
                    touch.x = x
                    touch.y = y
                    touch.send(done)
                }
                "up" -> if (touch != null && touch.x == x && touch.y == y) touch.release(done) else done(false)
                "" -> {
                    val endX = p.getInt("to_x") * sx
                    val endY = p.getInt("to_y") * sy
                    val path = at(x, y).apply { lineTo(endX, endY) }
                    overlay.point(endX, endY, false, 200)
                    dispatch(StrokeDescription(path, 0, 200), done)
                }
                else -> done(false)
            }
            else -> done(false)
        }
    }

    fun pinch(p: JSONObject, width: Int, height: Int, done: (Boolean) -> Unit) {
        if (held != null || width <= 0 || height <= 0) return done(false)
        val sx = screen.width().toFloat() / width
        val sy = screen.height().toFloat() / height
        val rawX = p.optDouble("x", width / 2.0).toFloat() * sx
        val rawY = p.optDouble("y", height / 2.0).toFloat() * sy
        if (!screen.contains(rawX.roundToInt(), rawY.roundToInt())) return done(false)

        val zoomIn = p.optBoolean("zoom_in", true)
        val (innerFraction, outerFraction, durationMs) = when (p.optString("scale", "medium").lowercase()) {
            "small" -> Triple(0.14, 0.34, 320L)
            "large" -> Triple(0.12, 0.68, 440L)
            else -> Triple(0.14, 0.50, 380L)
        }

        val density = ax.resources.displayMetrics.density
        val minMargin = (48f * density).roundToInt()
        val marginX = maxOf((screen.width() * 0.07).roundToInt(), minMargin).coerceAtMost(screen.width() / 4)
        val marginY = maxOf((screen.height() * 0.07).roundToInt(), minMargin).coerceAtMost(screen.height() / 4)
        val safeLeft = screen.left + marginX
        val safeRight = (screen.right - marginX).coerceAtLeast(safeLeft + 1)
        val safeTop = screen.top + marginY
        val safeBottom = (screen.bottom - marginY).coerceAtLeast(safeTop + 1)
        val safeW = (safeRight - safeLeft).toDouble()
        val safeH = (safeBottom - safeTop).toDouble()
        val base = minOf(screen.width(), screen.height()).toDouble()
        val maxDiag = hypot(safeW, safeH)
        val outerSpan = (base * outerFraction).coerceAtMost(maxDiag * 0.92)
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
            py.toFloat().coerceIn(safeTop.toFloat(), safeBottom.toFloat())
        )
        val innerA = clamp(cx - halfInner * ux, cy - halfInner * uy)
        val innerB = clamp(cx + halfInner * ux, cy + halfInner * uy)
        val outerA = clamp(cx - halfOuter * ux, cy - halfOuter * uy)
        val outerB = clamp(cx + halfOuter * ux, cy + halfOuter * uy)

        val startA = if (zoomIn) innerA else outerA
        val endA = if (zoomIn) outerA else innerA
        val startB = if (zoomIn) innerB else outerB
        val endB = if (zoomIn) outerB else innerB

        overlay.pinch(cx.toFloat(), cy.toFloat(), startA.x, startA.y, endA.x, endA.y, startB.x, startB.y, endB.x, endB.y, durationMs)
        val pathA = at(startA.x, startA.y).apply { lineTo(endA.x, endA.y) }
        val pathB = at(startB.x, startB.y).apply { lineTo(endB.x, endB.y) }
        val gesture = GestureDescription.Builder()
            .addStroke(StrokeDescription(pathA, 0L, durationMs))
            .addStroke(StrokeDescription(pathB, 0L, durationMs))
            .build()
        dispatchGesture(gesture, done)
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
}
