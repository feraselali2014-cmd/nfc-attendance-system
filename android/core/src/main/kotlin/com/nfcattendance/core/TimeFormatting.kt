package com.nfcattendance.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** All displayed times use English formatting and the configured zone (default Europe/Amsterdam). */
class TimeFormatting(zoneId: String = DEFAULT_ZONE) {
    val zone: ZoneId = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.of(DEFAULT_ZONE))

    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).withZone(zone)
    private val dateTime = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(zone)
    private val date = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)

    fun time(instant: Instant): String = time.format(instant)
    fun dateTime(instant: Instant): String = dateTime.format(instant)
    fun date(day: LocalDate): String = date.format(day)
    fun localDate(instant: Instant): LocalDate = instant.atZone(zone).toLocalDate()
    fun startOfDay(day: LocalDate): Instant = day.atStartOfDay(zone).toInstant()
    fun endOfDayExclusive(day: LocalDate): Instant = day.plusDays(1).atStartOfDay(zone).toInstant()

    companion object {
        const val DEFAULT_ZONE = "Europe/Amsterdam"
    }
}
