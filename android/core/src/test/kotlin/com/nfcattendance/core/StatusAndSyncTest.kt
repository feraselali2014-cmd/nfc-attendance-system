package com.nfcattendance.core

import com.nfcattendance.core.AttendanceStatusReport.Kind
import com.nfcattendance.core.AttendanceStatusReport.SessionView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class StatusAndSyncTest {
    private val fmt = TimeFormatting()
    private val day = LocalDate.of(2026, 3, 11)

    @Test fun `14 status A no activity`() {
        val r = AttendanceStatusReport.build(day, emptyList(), fmt)
        assertEquals(Kind.NO_ACTIVITY, r.kind)
        assertEquals("No attendance activity recorded today.", r.headline)
    }

    @Test fun `14 status B checked in`() {
        val r = AttendanceStatusReport.build(day, listOf(SessionView("a", SessionStatus.OPEN, Instant.parse("2026-03-11T07:00:00Z"), null)), fmt)
        assertEquals(Kind.CHECKED_IN, r.kind)
        assertEquals("Checked in at 08:00. No check-out recorded.", r.headline)
    }

    @Test fun `16 status C with multiple sessions`() {
        val sessions = listOf(
            SessionView("b", SessionStatus.COMPLETED, Instant.parse("2026-03-11T12:00:00Z"), Instant.parse("2026-03-11T16:30:00Z")),
            SessionView("a", SessionStatus.COMPLETED, Instant.parse("2026-03-11T07:00:00Z"), Instant.parse("2026-03-11T11:00:00Z")),
            SessionView("x", SessionStatus.COMPLETED, Instant.parse("2026-03-10T07:00:00Z"), Instant.parse("2026-03-10T11:00:00Z")),
        )
        val r = AttendanceStatusReport.build(day, sessions, fmt)
        assertEquals(Kind.COMPLETED, r.kind)
        assertEquals(2, r.lines.size)
        assertEquals("Session 1: check-in 08:00, check-out 12:00", r.lines[0])
        assertEquals("Session 2: check-in 13:00, check-out 17:30", r.lines[1])
    }

    @Test fun `20 incomplete session shows the note and no invented time`() {
        val r = AttendanceStatusReport.build(day, listOf(
            SessionView("a", SessionStatus.INCOMPLETE, Instant.parse("2026-03-11T07:00:00Z"), null, listOf(AttendanceRules.MISSING_CHECKOUT_NOTE))), fmt)
        assertTrue(r.lines[0].contains("check-out not recorded"))
        assertTrue(r.lines[0].contains(AttendanceRules.MISSING_CHECKOUT_NOTE))
    }

    @Test fun `29 identical server result is not a conflict`() {
        val p = SyncReconciler.reconcile("CHECK_IN", "s1", "CHECK_IN", "s1")
        assertFalse(p.conflict)
        assertNull(p.removeLocalSessionId)
    }

    @Test fun `31 server rejection removes the optimistic local session and records a conflict`() {
        val p = SyncReconciler.reconcile("CHECK_IN", "s1", "REJECTED_OUT_OF_ORDER", null)
        assertTrue(p.conflict)
        assertEquals("s1", p.removeLocalSessionId)
        assertTrue(p.conflictMessage!!.contains("server result was applied"))
    }

    @Test fun `31 server check-out instead of local check-in`() {
        val p = SyncReconciler.reconcile("CHECK_IN", "local", "CHECK_OUT", "server")
        assertTrue(p.conflict)
        assertEquals("local", p.removeLocalSessionId)
    }
}
