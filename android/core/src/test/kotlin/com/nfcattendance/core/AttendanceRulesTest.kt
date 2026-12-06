package com.nfcattendance.core

import com.nfcattendance.core.AttendanceRules.Decision
import com.nfcattendance.core.AttendanceRules.Mode
import com.nfcattendance.core.AttendanceRules.OpenSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class AttendanceRulesTest {
    private val t0: Instant = Instant.parse("2026-03-10T07:00:00Z") // 08:00 Amsterdam
    private val open = OpenSession("s1", t0)

    @Test fun `01 first scan registers CHECK_IN`() {
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, t0, null, null) is Decision.CheckIn)
    }

    @Test fun `02 second scan before 5 minutes is ignored`() {
        val d = AttendanceRules.decide(Mode.TOGGLE, t0.plusSeconds(299), open, t0)
        assertTrue(d is Decision.IgnoredTooSoon)
        assertEquals(1L, (d as Decision.IgnoredTooSoon).remainingMinutes)
    }

    @Test fun `03 second scan at exactly 5 minutes registers CHECK_OUT`() {
        val d = AttendanceRules.decide(Mode.TOGGLE, t0.plusSeconds(300), open, t0)
        assertEquals(Decision.CheckOut("s1"), d)
    }

    @Test fun `04 second scan after 5 minutes registers CHECK_OUT`() {
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, t0.plus(Duration.ofHours(8)), open, t0) is Decision.CheckOut)
    }

    @Test fun `05 scan after check-out starts a new session`() {
        val checkOutAt = t0.plus(Duration.ofHours(4))
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, checkOutAt.plusSeconds(1800), null, checkOutAt) is Decision.CheckIn)
    }

    @Test fun `06 configurable interval`() {
        val s = AttendanceRules.Settings(minCheckoutIntervalMinutes = 10)
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, t0.plusSeconds(420), open, t0, s) is Decision.IgnoredTooSoon)
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, t0.plusSeconds(600), open, t0, s) is Decision.CheckOut)
    }

    @Test fun `08 explicit check-in while open is rejected`() {
        assertTrue(AttendanceRules.decide(Mode.CHECK_IN, t0.plusSeconds(3600), open, t0) is Decision.AlreadyCheckedIn)
    }

    @Test fun `25 explicit check-out without open session is rejected`() {
        assertTrue(AttendanceRules.decide(Mode.CHECK_OUT, t0, null, null) is Decision.NoOpenSession)
    }

    @Test fun `25 explicit check-out too early is ignored`() {
        assertTrue(AttendanceRules.decide(Mode.CHECK_OUT, t0.plusSeconds(60), open, t0) is Decision.IgnoredTooSoon)
    }

    @Test fun `31 out of order scan is rejected`() {
        assertTrue(AttendanceRules.decide(Mode.TOGGLE, t0.minusSeconds(60), open, t0) is Decision.OutOfOrder)
    }

    @Test fun `17 stale open session is flagged and the scan starts a new session`() {
        val d = AttendanceRules.decide(Mode.TOGGLE, t0.plus(Duration.ofHours(16)), open, t0)
        assertTrue(d is Decision.CheckIn)
        assertEquals("s1", d.flagIncomplete)
    }

    @Test fun `17 session just inside the limit is not flagged`() {
        val d = AttendanceRules.decide(Mode.TOGGLE, t0.plus(Duration.ofHours(16)).minusSeconds(1), open, t0)
        assertTrue(d is Decision.CheckOut)
        assertNull(d.flagIncomplete)
    }

    @Test fun `18 exact missing check-out note`() {
        assertEquals("Clock-out was not recorded using the NFC system.", AttendanceRules.MISSING_CHECKOUT_NOTE)
    }

    @Test fun `19 incomplete sessions have no worked minutes`() {
        assertNull(AttendanceRules.workedMinutes(SessionStatus.INCOMPLETE, t0, null))
        assertNull(AttendanceRules.workedMinutes(SessionStatus.RESOLVED_NO_CHECKOUT, t0, null))
        assertNull(AttendanceRules.workedMinutes(SessionStatus.OPEN, t0, null))
        assertEquals(510L, AttendanceRules.workedMinutes(SessionStatus.CORRECTED, t0, t0.plusSeconds(510 * 60)))
    }
}
