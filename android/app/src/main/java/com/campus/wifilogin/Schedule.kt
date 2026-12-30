package com.campus.wifilogin

/** One stay on the Wi-Fi. Times are milliseconds since the phone started. */
data class Session(val url: String, val lengthMs: Long, val signedInAt: Long, val refreshedAt: Long = signedInAt) {
    val refreshDue get() = refreshedAt + lengthMs - Schedule.REFRESH_EARLY
}

/**
 * Decides when to wake the phone next. Joining Wi-Fi, a login page appearing and the screen turning on
 * trigger a check by themselves, so this only covers what those would miss.
 */
object Schedule {
    const val REFRESH_EARLY = 10 * 60_000L
    private const val AFTER_END = 5_000L
    private const val UNKNOWN_SESSION = 30 * 60_000L
    private const val RETRY = 5 * 60_000L

    /** Returns when to check, or null when there is nothing to wait for. */
    fun next(state: State, session: Session?, now: Long): Long? = when (state) {
        State.ONLINE -> session?.let {
            // The refresh may or may not extend the session, so also check when the original time is up.
            listOf(it.refreshDue, it.signedInAt + it.lengthMs + AFTER_END).filter { time -> time > now }.minOrNull()
        } ?: (now + UNKNOWN_SESSION)
        State.REJECTED, State.NO_INTERNET -> now + RETRY
        else -> null
    }

    /** Reads the countdown the login page shows, in milliseconds. */
    fun sessionLength(page: String): Long? =
        Regex("""countDownTime\s*=\s*(\d{1,6})""").find(page)?.groupValues?.get(1)?.toLong()
            ?.takeIf { it in 1_200..86_400 }?.times(1_000)
}
