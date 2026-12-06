package com.nfcattendance.core

import java.time.Instant
import java.time.LocalDate

/**
 * Builds the read-only "Check Attendance Status" result. It only reads the
 * sessions passed in and never changes anything.
 */
object AttendanceStatusReport {

    data class SessionView(
        val id: String,
        val status: SessionStatus,
        val checkInAt: Instant,
        val checkOutAt: Instant?,
        val notes: List<String> = emptyList(),
    )

    enum class Kind { NO_ACTIVITY, CHECKED_IN, COMPLETED }

    data class Result(val kind: Kind, val headline: String, val lines: List<String>)

    fun build(today: LocalDate, sessions: List<SessionView>, fmt: TimeFormatting): Result {
        val todays = sessions.filter { fmt.localDate(it.checkInAt) == today }.sortedBy { it.checkInAt }
        if (todays.isEmpty()) {
            return Result(Kind.NO_ACTIVITY, "No attendance activity recorded today.", emptyList())
        }
        val lines = todays.mapIndexed { index, s ->
            val out = when {
                s.checkOutAt != null && s.status == SessionStatus.CORRECTED -> "${fmt.time(s.checkOutAt)} (corrected by an administrator)"
                s.checkOutAt != null -> fmt.time(s.checkOutAt)
                s.status == SessionStatus.OPEN -> "no check-out yet"
                else -> "not recorded"
            }
            buildString {
                append("Session ${index + 1}: check-in ${fmt.time(s.checkInAt)}, check-out $out")
                if (s.status != SessionStatus.OPEN && s.status != SessionStatus.COMPLETED) append(" [${s.status.label}]")
                s.notes.forEach { append("\nNote: ").append(it) }
            }
        }
        val open = todays.lastOrNull { it.status == SessionStatus.OPEN }
        return if (open != null) {
            Result(Kind.CHECKED_IN, "Checked in at ${fmt.time(open.checkInAt)}. No check-out recorded.", lines)
        } else {
            Result(Kind.COMPLETED, "Attendance sessions recorded today:", lines)
        }
    }
}
