package com.nfcattendance.core

import java.time.Duration
import java.time.Instant

/**
 * Attendance state machine. This is a faithful Kotlin copy of the server-side
 * function `public._apply_attendance` (see supabase/migrations). The server is
 * authoritative; the app runs the same rules locally so that attendance can be
 * registered offline with immediate feedback.
 */
object AttendanceRules {

    /** The exact note required by the specification for sessions without a check-out. */
    const val MISSING_CHECKOUT_NOTE = "Clock-out was not recorded using the NFC system."

    const val DEFAULT_MIN_CHECKOUT_INTERVAL_MINUTES = 5
    const val DEFAULT_INCOMPLETE_AFTER_HOURS = 16

    enum class Mode { TOGGLE, CHECK_IN, CHECK_OUT }

    data class OpenSession(val id: String, val checkInAt: Instant)

    data class Settings(
        val minCheckoutIntervalMinutes: Int = DEFAULT_MIN_CHECKOUT_INTERVAL_MINUTES,
        val incompleteAfterHours: Int = DEFAULT_INCOMPLETE_AFTER_HOURS,
    )

    sealed interface Decision {
        /** Sessions that must be flagged INCOMPLETE before the decision is applied. */
        val flagIncomplete: String?

        data class CheckIn(override val flagIncomplete: String? = null) : Decision
        data class CheckOut(val sessionId: String, override val flagIncomplete: String? = null) : Decision
        data class IgnoredTooSoon(
            val sessionId: String,
            val checkInAt: Instant,
            val remainingMinutes: Long,
            override val flagIncomplete: String? = null,
        ) : Decision
        data class AlreadyCheckedIn(val sessionId: String, val checkInAt: Instant, override val flagIncomplete: String? = null) : Decision
        data class NoOpenSession(override val flagIncomplete: String? = null) : Decision
        data class OutOfOrder(val latestEventAt: Instant, override val flagIncomplete: String? = null) : Decision
    }

    /**
     * Decides what a scan (or button press) at [at] means for an employee.
     *
     * @param openSession the employee's current OPEN session, if any
     * @param latestEventAt timestamp of the employee's most recent CHECK_IN / CHECK_OUT event
     */
    fun decide(
        mode: Mode,
        at: Instant,
        openSession: OpenSession?,
        latestEventAt: Instant?,
        settings: Settings = Settings(),
    ): Decision {
        if (latestEventAt != null && at.isBefore(latestEventAt)) {
            return Decision.OutOfOrder(latestEventAt)
        }

        var open = openSession
        var flag: String? = null
        if (open != null && isPastIncompleteLimit(open.checkInAt, at, settings)) {
            flag = open.id
            open = null
        }

        if (open != null) {
            if (mode == Mode.CHECK_IN) return Decision.AlreadyCheckedIn(open.id, open.checkInAt, flag)
            val earliestCheckout = open.checkInAt.plus(Duration.ofMinutes(settings.minCheckoutIntervalMinutes.toLong()))
            if (at.isBefore(earliestCheckout)) {
                val remainingSeconds = Duration.between(at, earliestCheckout).seconds
                val remainingMinutes = (remainingSeconds + 59) / 60
                return Decision.IgnoredTooSoon(open.id, open.checkInAt, remainingMinutes, flag)
            }
            return Decision.CheckOut(open.id, flag)
        }

        if (mode == Mode.CHECK_OUT) return Decision.NoOpenSession(flag)
        return Decision.CheckIn(flag)
    }

    /** True when an open session has exceeded the configured limit and must be flagged as incomplete. */
    fun isPastIncompleteLimit(checkInAt: Instant, now: Instant, settings: Settings): Boolean =
        !checkInAt.plus(Duration.ofHours(settings.incompleteAfterHours.toLong())).isAfter(now)

    /** Worked minutes are only counted for sessions with a recorded or corrected check-out. */
    fun workedMinutes(status: SessionStatus, checkInAt: Instant, checkOutAt: Instant?): Long? =
        if (status.countsWorkedTime && checkOutAt != null) {
            Math.round(Duration.between(checkInAt, checkOutAt).seconds / 60.0)
        } else {
            null
        }
}

enum class SessionStatus(val label: String, val countsWorkedTime: Boolean) {
    OPEN("Open", false),
    COMPLETED("Completed", true),
    INCOMPLETE("Incomplete", false),
    CORRECTED("Corrected", true),
    RESOLVED_NO_CHECKOUT("Resolved without check-out", false);

    companion object {
        fun parse(value: String?): SessionStatus = entries.firstOrNull { it.name == value } ?: OPEN
    }
}

enum class EmployeeStatus(val label: String) {
    ACTIVE("Active"),
    TEMPORARILY_INACTIVE("Temporarily Inactive"),
    ARCHIVED("Archived");

    companion object {
        fun parse(value: String?): EmployeeStatus = entries.firstOrNull { it.name == value } ?: ACTIVE
    }
}
