package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.*
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import inc.`fun`.joyride.MainActivity
import inc.`fun`.joyride.R
import inc.`fun`.joyride.StartWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class SkydiveForeground : android.app.Service() {
    companion object {
        private const val CHANNEL_ID = "session_controls"
        private val current = MutableStateFlow<SkydiveForeground?>(null)
        val session = current.asStateFlow()
        val active get() = current.value
    }
    private val main = Handler(Looper.getMainLooper())
    private val timing by lazy { JSONObject(assets.open("skydive/timing.json").bufferedReader()
        .use { it.readText() }) }
    private val transport get() = timing.getJSONObject("transport")
    val handshake get() = transport.getInt("skydiveHandshakeMs")
    private val deadline = Runnable { end("Connection timed out") }
    private val start = SystemClock.elapsedRealtime()
    private lateinit var ax: SkydiveWindows
    private lateinit var screen: Rect
    private var controls: SkydiveOverlays? = null
    private var gesture: SkydiveGesture? = null
    private var peer: SkydivePeer? = null
    private var microphone: SessionMicrophone? = null
    internal val muted get() = microphone?.muted
    private var target: SkydiveWindows.Target? = null
    private var serial = 0L
    private var w = 0
    private var h = 0
    private var count = 0
    // Use the encoder clock. Main-thread delivery can batch several callbacks.
    private var secondStart = 0L
    private var inSecond = 0
    private var peak = 0
    @Volatile var generation = -1L
        private set
    private val locked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end("Screen locked")
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { end(); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == "toggle_mute") {
            active?.let { session ->
                val mutedNow = session.muted ?: return START_NOT_STICKY
                session.setMicrophoneMuted(!mutedNow)
            }
            return START_NOT_STICKY
        }
        if (active != null) return START_NOT_STICKY
        val projection = intent?.getParcelableExtra("projection", Intent::class.java)
        val task = intent?.getStringExtra("task")
        val access = SkydiveWindows.instance
        if (access == null || task == null || projection == null) { stopSelf(); return START_NOT_STICKY }
        ax = access
        ax.dismissEndAlert()
        ensureNotificationChannel()
        val audio = if (task.isEmpty()) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        startForeground(1, buildNotification(voice = task.isEmpty(), muted = false),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or audio)
        microphone = if (task.isEmpty()) SessionMicrophone(
            record = { enabled, applied -> peer?.setRecording(enabled, applied) },
            status = {
                if (active === this) {
                    MainActivity.update(getString(it))
                    updateNotification()
                }
            }
        ) else null
        current.value = this
        registerReceiver(locked, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        try {
            screen = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            controls = SkydiveOverlays(ax, timing.getJSONObject("overlay").getLong("announcementMs"))
            gesture = SkydiveGesture(ax, screen, controls!!, timing.getJSONObject("input").getLong("skydiveHoldMs"))
            MainActivity.update(getString(R.string.connecting))
            StartWidget.refresh(this)
            check(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            peer = SkydivePeer(this, task, projection, captureSize()).also { it.start() }
            main.postDelayed(deadline, handshake.toLong())
            val timeoutMs = JoyrideSettings.sessionTimeoutMs(this)
            if (timeoutMs > 0L) {
                main.postDelayed({ end(getString(R.string.pill_timeout), timedOut = true) }, timeoutMs)
            }
        } catch (_: Exception) { end("Could not start screen sharing. Check app control and try again.") }
        return START_NOT_STICKY
    }

    fun connected(voice: Boolean) {
        if (active !== this) return
        main.removeCallbacks(deadline)
        controls?.connected(voice)
        if (voice) microphone?.connect() else MainActivity.update(getString(R.string.working))
        observe()
        Log.i("Joyride", "Connected in ${SystemClock.elapsedRealtime()-start} ms")
    }

    internal fun setMicrophoneMuted(value: Boolean) {
        if (active === this) {
            microphone?.mute(value)
            updateNotification()
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(voice: Boolean, muted: Boolean): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            !voice -> "Sharing screen · Tap Stop to end"
            muted -> "Microphone muted · Screen sharing active"
            else -> "Listening and sharing screen"
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle(getString(R.string.session_active))
            .setContentText(text)
            .setContentIntent(stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
        if (voice) {
            val toggleMute = PendingIntent.getService(
                this, 1, Intent(this, javaClass).setAction("toggle_mute"), PendingIntent.FLAG_IMMUTABLE,
            )
            val muteLabel = if (muted) "Unmute" else "Mute"
            builder.addAction(Notification.Action.Builder(null, muteLabel, toggleMute).build())
        }
        return builder.build()
    }

    private fun updateNotification() {
        if (active !== this) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val voice = microphone != null
        val mutedNow = microphone?.muted == true
        manager.notify(1, buildNotification(voice, mutedNow))
    }

    private fun captureSize() = SkydiveVideo.captureSize(screen.width(), screen.height())

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::screen.isInitialized) observe()
    }

    fun observe() {
        if (active !== this) return
        val bounds = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
        val resized = bounds != screen
        val next = runCatching { ax.target() }.getOrNull()
        if (!resized && target == next) return
        if (resized) {
            // The gesture mapper shares this Rect. Invalidate old coordinates even
            // when the same app and focused view survive rotation.
            screen.set(bounds)
            w = 0
            h = 0
            peer?.resize(captureSize())
        } else if (next != null && gesture?.isDragging == true) {
            // A held drag-and-drop (e.g. pulling an app out of Samsung Edge Panel into split screen)
            // intentionally changes the focused window when the icon lifts. Keep the drag alive!
            target = next
            return
        }
        controls?.targetChanged(next != null)
        target = next
        interruptInput()
    }

    fun interruptInput() {
        generation = if (target == null) -1L else ++serial
        gesture?.cancel()
        peer?.interrupt()
    }

    fun frame(epoch: Long, stamp: Long, width: Int, height: Int): Boolean {
        if (active !== this || epoch != generation || epoch < 0) return false
        // The encoder can still have a picture from the previous orientation queued.
        if ((width > height) != (screen.width() > screen.height())) return false
        if (w != 0 && (w != width || h != height)) {
            end("Video resolution changed")
            return false
        }
        w = width
        h = height
        if (stamp - secondStart >= 1000) {
            secondStart = stamp
            inSecond = 0
        }
        peak = maxOf(peak, ++inSecond)
        if (++count == 1) Log.i("Joyride", "First picture ${w}x$h in ${SystemClock.elapsedRealtime()-start} ms")
        return true
    }

    fun dispatch(method: String, p: JSONObject, done: (Boolean) -> Unit) {
        if (active !== this) return done(false)
        if (method == "drag" && p.optString("phase") == "cancel") {
            gesture?.cancel(p.optLong("gesture_id", -1))
            return done(true)
        }
        observe()
        val window = target ?: return done(false)
        if (method == "skydive_label") {
            return done(runCatching { controls?.announce(p.getString("text")) == true }.getOrDefault(false))
        }
        if (p.optLong("input_window", -1) != generation || w == 0) {
            Log.w("Joyride", "Dropped $method (window=${p.optLong("input_window", -1)} gen=$generation w=$w)")
            return done(false)
        }
        if (method != "skydive_cursor") Log.i("Joyride", "Dispatch $method")
        // Shortcuts and typing can start an action without moving the pointer.
        if (method == "press_key" || method == "type_text") controls?.dismissGreeting()
        try {
            when (method) {
                "skydive_ink" -> done(controls?.draw(p, w, h) == true)
                "pinch" -> {
                    controls?.showAction(if (p.optBoolean("zoom_in", true)) "Zooming in" else "Zooming out")
                    gesture!!.pinch(p, w, h, done)
                }
                "type_text" -> {
                    val text = p.getString("text")
                    val preview = text.replace(Regex("\\s+"), " ").trim()
                    val shortPreview = if (preview.length > 24) preview.take(23) + "…" else preview
                    controls?.showAction(if (shortPreview.isNotEmpty()) "Typing \"$shortPreview\"" else "Typing")
                    done(SkydiveEditor.apply(ax, window, p, text))
                }
                "press_key" -> done(when (p.getString("key").lowercase()) {
                    "back","esc","escape","browser_back","browserback","alt+left" -> {
                        controls?.showAction("Going back")
                        ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    }
                    "show_desktop" -> {
                        controls?.showAction("Home")
                        ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    }
                    "mission_control", "recents", "overview" -> {
                        controls?.showAction("Recents")
                        ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
                    }
                    "home" -> {
                        if (window.editor == null && window.input == null) {
                            controls?.showAction("Home")
                            ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        } else {
                            SkydiveEditor.apply(ax, window, p, null)
                        }
                    }
                    "spotlight" -> {
                        controls?.showAction("Opening apps")
                        val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                        val pkg = home?.activityInfo?.packageName ?: return done(false)
                        ax.startActivity(Intent(Intent.ACTION_ALL_APPS).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                    else -> SkydiveEditor.apply(ax, window, p, null)
                })
                else -> {
                    when (method) {
                        "click" -> controls?.showAction(if (p.optString("mouse_button") == "right") "Long pressing" else "Tapping")
                        "drag" -> {
                            val phase = p.optString("phase")
                            if (phase.isEmpty() || phase == "down") {
                                controls?.showAction(if (p.optBoolean("pointer_drag")) "Dragging" else "Scrolling")
                            }
                        }
                    }
                    gesture!!.apply(method, p, w, h, done)
                }
            }
        } catch (_: Exception) { done(false) }
    }

    fun end(reason: String? = null, timedOut: Boolean = false, accessDenied: Boolean = false) {
        if (active !== this) return
        current.value = null
        ax.clearBinding()
        generation = -1
        main.removeCallbacksAndMessages(null)
        gesture?.cancel()
        unregisterReceiver(locked)
        peer?.close()
        val pillShown = try {
            timedOut && reason != null && controls?.showEndPill(reason) == true
        } catch (e: RuntimeException) {
            Log.w("Joyride", "Could not show timeout message", e)
            false
        }
        if (!pillShown) controls?.close()
        StartWidget.refresh(this)
        if (reason == null && count > 0) StartWidget.sessionCompleted(this)
        if (accessDenied) {
            MainActivity.skydiveDenied()
            // We sent the user home for startup. Don't interrupt another app
            // if they moved on while waiting for the server.
            runCatching {
                val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                val launcher = packageManager.resolveActivity(home, 0)?.activityInfo?.packageName
                if (launcher != null && ax.target()?.app == launcher) {
                    ax.startActivity(Intent(ax, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }.onFailure { Log.w("Joyride", "Could not return to Joyride") }
        } else MainActivity.update(reason.orEmpty())
        val message = reason ?: "Session ended"
        if (reason != null && !pillShown && !accessDenied) Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        Log.i("Joyride", "$message · $count usable frames · peak $peak in one second")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() { end(); super.onDestroy() }
}
