package com.nfcattendance.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class TimeAndTagTest {
    private val fmt = TimeFormatting()

    @Test fun `33 Europe Amsterdam is the default zone`() {
        assertEquals("Europe/Amsterdam", fmt.zone.id)
        assertEquals("08:15", fmt.time(Instant.parse("2026-07-01T06:15:00Z"))) // CEST, UTC+2
        assertEquals("08:15", fmt.time(Instant.parse("2026-01-15T07:15:00Z"))) // CET, UTC+1
    }

    @Test fun `34 DST spring forward`() {
        val start = Instant.parse("2026-03-29T00:30:00Z") // 01:30 CET
        val end = Instant.parse("2026-03-29T01:30:00Z")   // 03:30 CEST
        assertEquals("01:30", fmt.time(start))
        assertEquals("03:30", fmt.time(end))
        assertEquals(60L, AttendanceRules.workedMinutes(SessionStatus.COMPLETED, start, end))
        assertEquals(Duration.ofHours(23), Duration.between(fmt.startOfDay(LocalDate.of(2026, 3, 29)), fmt.endOfDayExclusive(LocalDate.of(2026, 3, 29))))
    }

    @Test fun `34 DST fall back`() {
        val start = Instant.parse("2026-10-24T23:30:00Z") // 01:30 CEST
        val end = Instant.parse("2026-10-25T01:30:00Z")   // 02:30 CET
        assertEquals(120L, AttendanceRules.workedMinutes(SessionStatus.COMPLETED, start, end))
        assertEquals(Duration.ofHours(25), Duration.between(fmt.startOfDay(LocalDate.of(2026, 10, 25)), fmt.endOfDayExclusive(LocalDate.of(2026, 10, 25))))
    }

    @Test fun `35 midnight belongs to the local day`() {
        assertEquals(LocalDate.of(2026, 5, 11), fmt.localDate(Instant.parse("2026-05-10T22:30:00Z")))
        assertEquals(LocalDate.of(2026, 5, 10), fmt.localDate(Instant.parse("2026-05-10T21:59:59Z")))
    }

    @Test fun `NTAG215 UID conversion and normalisation`() {
        val bytes = byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte(), 0xD4.toByte(), 0xE5.toByte(), 0xF6.toByte())
        assertEquals("04A1B2C3D4E5F6", TagUid.fromBytes(bytes))
        assertEquals("04A1B2C3D4E5F6", TagUid.normalize("04:a1:b2:c3:d4:e5:f6"))
        assertEquals("04:A1:B2:C3:D4:E5:F6", TagUid.display("04A1B2C3D4E5F6"))
        assertTrue(TagUid.isValid("04A1B2C3D4E5F6"))
        assertFalse(TagUid.isValid("04A1"))
    }

    @Test fun `English date formatting`() {
        assertEquals("Tuesday 10 March 2026", fmt.date(LocalDate.of(2026, 3, 10)))
    }
}
