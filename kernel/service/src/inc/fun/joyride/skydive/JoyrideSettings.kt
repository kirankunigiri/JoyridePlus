package inc.`fun`.joyride.skydive

import android.content.Context

/** Local preferences for Joyride Plus session behavior. */
object JoyrideSettings {
    private const val PREFS = "joyride_plus"
    private const val KEY_TIMEOUT_MINUTES = "timeout_minutes"
    private const val KEY_REASONING_EFFORT = "reasoning_effort"

    const val DEFAULT_TIMEOUT_MINUTES = 10
    const val DEFAULT_REASONING_EFFORT = "low"

    val TIMEOUT_OPTIONS_MINUTES = intArrayOf(5, 10, 15, 30, 60, 0)
    val EFFORT_OPTIONS = arrayOf("low", "medium", "high")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun timeoutMinutes(context: Context): Int {
        val value = prefs(context).getInt(KEY_TIMEOUT_MINUTES, DEFAULT_TIMEOUT_MINUTES)
        return if (value in TIMEOUT_OPTIONS_MINUTES) value else DEFAULT_TIMEOUT_MINUTES
    }

    fun setTimeoutMinutes(context: Context, minutes: Int) {
        val normalized = if (minutes in TIMEOUT_OPTIONS_MINUTES) minutes else DEFAULT_TIMEOUT_MINUTES
        prefs(context).edit().putInt(KEY_TIMEOUT_MINUTES, normalized).apply()
    }

    /** Returns timeout in milliseconds, or 0 for no automatic session limit. */
    fun sessionTimeoutMs(context: Context): Long {
        val minutes = timeoutMinutes(context)
        return if (minutes <= 0) 0L else minutes * 60_000L
    }

    fun formatTimeout(minutes: Int): String = when {
        minutes <= 0 -> "No limit"
        minutes == 60 -> "60 min"
        else -> "$minutes min"
    }

    fun reasoningEffort(context: Context): String {
        val value = prefs(context).getString(KEY_REASONING_EFFORT, DEFAULT_REASONING_EFFORT)
        return if (value != null && value in EFFORT_OPTIONS) value else DEFAULT_REASONING_EFFORT
    }

    fun setReasoningEffort(context: Context, effort: String) {
        val normalized = if (effort in EFFORT_OPTIONS) effort else DEFAULT_REASONING_EFFORT
        prefs(context).edit().putString(KEY_REASONING_EFFORT, normalized).apply()
    }

    fun formatEffort(effort: String): String = when (effort) {
        "medium" -> "Medium"
        "high" -> "High"
        else -> "Low"
    }
}
