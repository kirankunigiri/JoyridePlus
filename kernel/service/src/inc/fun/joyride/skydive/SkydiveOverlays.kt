package inc.`fun`.joyride.skydive

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.*
import android.view.WindowManager.LayoutParams.*
import android.widget.*
import inc.`fun`.joyride.R
import org.json.JSONObject
import kotlin.math.roundToInt

/** The cursor, ink and messages never intercept user touches. */
internal class SkydiveOverlays(private val ax: SkydiveWindows, announcementMs: Long) : AutoCloseable {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private fun dp(v: Int) = (v * ax.resources.displayMetrics.density).roundToInt()
    private fun layout(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(w, h, TYPE_ACCESSIBILITY_OVERLAY,
        FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or flags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private val topInset = wm.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
        WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
    private val banner = SkydiveAnnouncement(ax, maxOf(announcementMs, 10_000L))
    private val actionChip = TextView(ax).apply {
        visibility = View.GONE
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(0xe6ffffff.toInt())
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(5), dp(12), dp(5))
        background = GradientDrawable().apply {
            setColor(0xdc111116.toInt())
            cornerRadius = dp(16).toFloat()
            setStroke(maxOf(1, dp(1)), 0x33ffffff)
        }
    }
    private val hideAction = Runnable {
        if (actionChip.visibility == View.VISIBLE) {
            actionChip.animate().alpha(0f).setDuration(180).withEndAction {
                actionChip.visibility = View.GONE
                actionChip.alpha = 1f
            }.start()
        }
    }
    private val topStack = LinearLayout(ax).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        addView(banner, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(actionChip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
    }
    private val ink = SkydiveInk(ax)
    private val pointer = SkydivePointer(ax)
    private var lastCaptionText: String? = null
    private var lastCaptionAt = 0L
    private var lastBannerAt = 0L
    private val layer = FrameLayout(ax).apply {
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(ink, MATCH_PARENT, MATCH_PARENT)
        addView(pointer, MATCH_PARENT, MATCH_PARENT)
        addView(topStack, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { setMargins(dp(16), topInset + dp(8), dp(16), dp(48)) })
    }
    init {
        pointer.connecting()
        wm.addView(layer, layout(MATCH_PARENT, MATCH_PARENT, FLAG_NOT_TOUCHABLE or FLAG_KEEP_SCREEN_ON))
    }

    fun connected(voice: Boolean) {
        if (voice) pointer.greet() else pointer.finishConnecting()
    }

    fun dismissGreeting() = pointer.dismissGreeting()

    fun announce(value: String): Boolean {
        val shown = banner.show(value)
        if (shown) {
            lastBannerAt = SystemClock.uptimeMillis()
            pointer.dismissGreeting()
        }
        return shown
    }

    fun showAction(label: String) {
        if (!layer.isAttachedToWindow || label.isBlank()) return
        pointer.dismissGreeting()
        actionChip.removeCallbacks(hideAction)
        if (actionChip.visibility == View.VISIBLE && actionChip.text.toString() == label && actionChip.alpha == 1f) {
            actionChip.postDelayed(hideAction, 2_200L)
            return
        }
        actionChip.animate().cancel()
        actionChip.text = label
        if (actionChip.visibility != View.VISIBLE) {
            actionChip.alpha = 0f
            actionChip.visibility = View.VISIBLE
            actionChip.animate().alpha(1f).setDuration(110).start()
        } else {
            actionChip.alpha = 1f
        }
        actionChip.postDelayed(hideAction, 2_200L)
    }

    private fun dismissAction() {
        actionChip.removeCallbacks(hideAction)
        actionChip.animate().cancel()
        actionChip.visibility = View.GONE
        actionChip.alpha = 1f
    }

    fun draw(params: JSONObject, width: Int, height: Int): Boolean {
        if (!layer.isAttachedToWindow) return false
        if (params.optBoolean("clear")) {
            ink.clear()
            lastCaptionText = null
            return true
        }
        val drawn = ink.add(params, width, height)
        if (drawn) {
            pointer.dismissGreeting()
            val caption = params.optString("text").trim()
            if (caption.isNotEmpty()) {
                lastCaptionText = caption
                lastCaptionAt = SystemClock.uptimeMillis()
            }
        }
        return drawn
    }

    fun point(x: Float, y: Float, press: Boolean, travelMs: Long = 100) {
        pointer.point(x, y, press, travelMs)
    }

    fun pinch(
        cx: Float, cy: Float,
        startAx: Float, startAy: Float, endAx: Float, endAy: Float,
        startBx: Float, startBy: Float, endBx: Float, endBy: Float,
        durationMs: Long,
    ) {
        pointer.pinch(cx, cy, startAx, startAy, endAx, endAy, startBx, startBy, endBx, endBy, durationMs)
    }

    fun targetChanged(available: Boolean) {
        val now = SystemClock.uptimeMillis()
        val carryCaption = if (available) lastCaptionText?.takeIf {
            now - lastCaptionAt <= 3_500L && lastCaptionAt > lastBannerAt
        } else null
        lastCaptionText = null
        ink.clear()
        pointer.targetChanged(available)
        if (!available) {
            banner.dismiss()
            dismissAction()
        } else if (carryCaption != null) {
            announce(carryCaption)
        }
    }

    fun showEndPill(message: String): Boolean {
        if (SkydiveWindows.instance !== ax || layer.parent == null ||
            ax.getSystemService(android.app.KeyguardManager::class.java)!!.isKeyguardLocked ||
            !ax.getSystemService(android.os.PowerManager::class.java)!!.isInteractive) return false
        close()
        val icon = ax.getDrawable(R.drawable.cursor)!!.apply { setBounds(0, 0, dp(18), dp(18)) }
        val notice = TextView(ax).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = GradientDrawable().apply {
                setColor(0xff101014.toInt())
                cornerRadius = dp(32).toFloat()
                setStroke(maxOf(1, dp(1) - 1), 0x55ffffff)
            }
            text = message
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(7)
            setPadding(dp(17), dp(8), dp(17), dp(8))
            minimumHeight = dp(36)
        }
        wm.addView(notice, layout(WRAP_CONTENT, WRAP_CONTENT, FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = topInset + dp(6)
            title = "Joyride session end"
        })
        ax.keepEndPill(notice, 5_000L)
        return true
    }

    override fun close() {
        targetChanged(false)
        if (layer.parent != null) wm.removeViewImmediate(layer)
    }
}
