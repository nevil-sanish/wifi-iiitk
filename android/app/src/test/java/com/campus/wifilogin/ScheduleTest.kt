package com.campus.wifilogin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val session = Session("https://x/keepalive?1", 3 * hour, signedInAt = 0)

    private fun next(session: Session?, now: Long, state: State = State.ONLINE) = Schedule.next(state, session, now)

    @Test fun `sleeps until just before the session ends`() =
        assertEquals(3 * hour - 10 * minute, next(session, minute))

    @Test fun `checks at the original end in case the refresh did not extend it`() {
        val refreshed = session.copy(refreshedAt = 3 * hour - 10 * minute)
        assertEquals(3 * hour + 5_000, next(refreshed, 3 * hour - 9 * minute))
    }

    @Test fun `follows the refreshed session once it outlives the original`() {
        val refreshed = session.copy(refreshedAt = 3 * hour - 10 * minute)
        assertEquals(6 * hour - 20 * minute, next(refreshed, 3 * hour + minute))
    }

    @Test fun `falls back to half-hourly checks without a known session`() {
        assertEquals(31 * minute, next(null, minute))
        assertEquals(9 * hour + 30 * minute, next(session, 9 * hour))
    }

    @Test fun `never wakes the phone when there is nothing to do`() {
        for (state in listOf(State.NO_WIFI, State.STOPPED, State.NEEDS_LOGIN, State.UNTRUSTED, State.OTHER_PORTAL)) {
            assertNull(next(session, minute, state))
        }
    }

    @Test fun `retries problems after five minutes`() {
        assertEquals(5 * minute, next(null, 0, State.REJECTED))
        assertEquals(5 * minute, next(null, 0, State.NO_INTERNET))
    }

    @Test fun `reads the countdown from the page`() {
        assertEquals(3 * hour, Schedule.sessionLength("var countDownTime=10800 + 1;"))
        assertNull(Schedule.sessionLength("var countDownTime=0;"))
        assertNull(Schedule.sessionLength("no timer here"))
    }
}
