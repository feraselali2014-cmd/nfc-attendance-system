package com.nfcattendance.app.data.repository

import androidx.room.withTransaction
import com.nfcattendance.app.data.local.AppDatabase
import com.nfcattendance.app.data.local.EmployeeEntity
import com.nfcattendance.app.data.local.NoteEntity
import com.nfcattendance.app.data.local.SessionEntity
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.data.remote.AuthStore
import com.nfcattendance.core.AttendanceRules
import com.nfcattendance.core.AttendanceRules.Decision
import com.nfcattendance.core.AttendanceStatusReport
import com.nfcattendance.core.EmployeeStatus
import com.nfcattendance.core.SessionStatus
import com.nfcattendance.core.TagUid
import com.nfcattendance.core.TimeFormatting
import java.time.Instant
import java.util.UUID

/** Result shown to the user immediately after a scan or button press. */
data class ScanFeedback(
    val kind: Kind,
    val title: String,
    val message: String,
    val employeeName: String? = null,
    val time: String? = null,
    /** True when the operation was saved locally and still has to be synchronised. */
    val pendingSync: Boolean = false,
) {
    enum class Kind { CHECK_IN, CHECK_OUT, IGNORED, UNKNOWN_TAG, REJECTED, ERROR }
}

data class VerificationResult(
    val found: Boolean,
    val employeeName: String?,
    val employeeCode: String?,
    val report: AttendanceStatusReport.Result?,
    val message: String,
)

/**
 * Offline-first attendance registration. Every operation is first written to
 * Room (session change + SyncQueue entry in one transaction) and then
 * synchronised by [SyncRepository]. The rules come from the shared core module.
 */
class AttendanceRepository(
    private val db: AppDatabase,
    private val store: AuthStore,
    private val clock: () -> Instant = { Instant.now() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {

    suspend fun settings(): Pair<AttendanceRules.Settings, TimeFormatting> {
        val map = db.settings().all().associate { it.key to it.value.trim('"') }
        val rules = AttendanceRules.Settings(
            minCheckoutIntervalMinutes = map["min_checkout_interval_minutes"]?.toIntOrNull() ?: AttendanceRules.DEFAULT_MIN_CHECKOUT_INTERVAL_MINUTES,
            incompleteAfterHours = map["incomplete_session_after_hours"]?.toIntOrNull() ?: AttendanceRules.DEFAULT_INCOMPLETE_AFTER_HOURS,
        )
        return rules to TimeFormatting(map["timezone"] ?: TimeFormatting.DEFAULT_ZONE)
    }

    /** NFC scan in attendance mode. */
    suspend fun registerScan(rawUid: String): ScanFeedback {
        val uid = TagUid.normalize(rawUid)
        val now = clock()
        val (rules, fmt) = settings()
        return db.withTransaction {
            val tag = db.tags().byUid(uid)?.takeIf { it.employeeId != null && !it.retired }
            val employee = tag?.employeeId?.let { db.employees().byId(it) }
            if (employee == null) {
                queue(now, "NFC_SCAN", uid, null, null, "UNKNOWN_TAG", "Unknown or unassigned NFC tag $uid.")
                return@withTransaction ScanFeedback(
                    ScanFeedback.Kind.UNKNOWN_TAG, "Unknown NFC tag",
                    "This tag (${TagUid.display(uid)}) is not assigned to any employee. No attendance was recorded. The administrator will see a warning.",
                    time = fmt.time(now), pendingSync = true,
                )
            }
            if (EmployeeStatus.parse(employee.status) == EmployeeStatus.ARCHIVED) {
                queue(now, "NFC_SCAN", uid, employee, null, "EMPLOYEE_ARCHIVED", "${employee.fullName} is archived.")
                return@withTransaction ScanFeedback(
                    ScanFeedback.Kind.REJECTED, "Employee archived",
                    "${employee.fullName} is archived. No attendance was recorded. Contact an administrator.",
                    employee.fullName, fmt.time(now), pendingSync = true,
                )
            }
            var reactivated = false
            if (EmployeeStatus.parse(employee.status) == EmployeeStatus.TEMPORARILY_INACTIVE) {
                // Mirrors the server: the employee is reactivated automatically (the server audits it).
                db.employees().upsert(employee.copy(status = EmployeeStatus.ACTIVE.name, updatedAt = now.toEpochMilli()))
                reactivated = true
            }
            val feedback = apply(employee, AttendanceRules.Mode.TOGGLE, now, "NFC_SCAN", uid, "NFC", rules, fmt)
            if (reactivated && feedback.kind == ScanFeedback.Kind.CHECK_IN) {
                feedback.copy(message = feedback.message + " Welcome back: the employee was automatically reactivated.")
            } else feedback
        }
    }

    /** "Register My Check-In" / "Register My Check-Out" for the signed-in administrator. */
    suspend fun registerSelf(checkIn: Boolean): ScanFeedback {
        val employeeId = store.employeeId
            ?: return ScanFeedback(ScanFeedback.Kind.ERROR, "Not available", "Your account is not linked to an employee record. Ask an administrator to link it.")
        if (!store.isAdmin) {
            return ScanFeedback(ScanFeedback.Kind.ERROR, "Not available", "Only administrators can register their own attendance with these buttons.")
        }
        val now = clock()
        val (rules, fmt) = settings()
        return db.withTransaction {
            val employee = db.employees().byId(employeeId)
                ?: return@withTransaction ScanFeedback(ScanFeedback.Kind.ERROR, "Not synchronised", "Your employee record is not on this device yet. Synchronise first.")
            if (EmployeeStatus.parse(employee.status) == EmployeeStatus.ARCHIVED) {
                return@withTransaction ScanFeedback(ScanFeedback.Kind.REJECTED, "Employee archived", "Your employee record is archived.")
            }
            val mode = if (checkIn) AttendanceRules.Mode.CHECK_IN else AttendanceRules.Mode.CHECK_OUT
            apply(employee, mode, now, if (checkIn) "SELF_CHECK_IN" else "SELF_CHECK_OUT", null, "ADMIN_SELF", rules, fmt)
        }
    }

    private suspend fun apply(
        employee: EmployeeEntity,
        mode: AttendanceRules.Mode,
        now: Instant,
        opType: String,
        uid: String?,
        source: String,
        rules: AttendanceRules.Settings,
        fmt: TimeFormatting,
    ): ScanFeedback {
        val open = db.sessions().openSession(employee.id)
        val latest = db.sessions().latestEventAt(employee.id)?.let { Instant.ofEpochMilli(it) }
        val decision = AttendanceRules.decide(
            mode, now,
            open?.let { AttendanceRules.OpenSession(it.id, Instant.ofEpochMilli(it.checkInAt)) },
            latest, rules,
        )
        decision.flagIncomplete?.let { flagIncompleteLocally(it, now) }
        val name = employee.fullName
        val time = fmt.time(now)
        return when (decision) {
            is Decision.CheckIn -> {
                val sessionId = newId()
                db.sessions().upsert(
                    SessionEntity(sessionId, employee.id, SessionStatus.OPEN.name, now.toEpochMilli(), null, source, null, true, now.toEpochMilli()),
                )
                queue(now, opType, uid, employee, sessionId, "CHECK_IN", "$name checked in at $time.")
                ScanFeedback(ScanFeedback.Kind.CHECK_IN, "Checked in", "Welcome, $name. Check-in registered at $time.", name, time, true)
            }
            is Decision.CheckOut -> {
                val session = db.sessions().byId(decision.sessionId)!!
                db.sessions().upsert(
                    session.copy(status = SessionStatus.COMPLETED.name, checkOutAt = now.toEpochMilli(), checkOutSource = source, pendingSync = true, updatedAt = now.toEpochMilli()),
                )
                queue(now, opType, uid, employee, session.id, "CHECK_OUT", "$name checked out at $time.")
                ScanFeedback(ScanFeedback.Kind.CHECK_OUT, "Checked out", "Goodbye, $name. Check-out registered at $time.", name, time, true)
            }
            is Decision.IgnoredTooSoon -> ScanFeedback(
                ScanFeedback.Kind.IGNORED, "Scan ignored",
                "$name checked in at ${fmt.time(decision.checkInAt)}. A check-out is only possible after ${rules.minCheckoutIntervalMinutes} minutes " +
                    "(about ${decision.remainingMinutes} minute(s) remaining). Nothing was recorded.",
                name, time,
            )
            is Decision.AlreadyCheckedIn -> ScanFeedback(
                ScanFeedback.Kind.REJECTED, "Already checked in",
                "$name is already checked in since ${fmt.time(decision.checkInAt)}. A second check-in is not allowed.", name, time,
            )
            is Decision.NoOpenSession -> ScanFeedback(
                ScanFeedback.Kind.REJECTED, "No open session",
                "$name has no open attendance session, so a check-out is not possible.", name, time,
            )
            is Decision.OutOfOrder -> ScanFeedback(
                ScanFeedback.Kind.REJECTED, "Clock problem",
                "The device time is earlier than the latest recorded event. Check the date and time settings. Nothing was recorded.", name, time,
            )
        }
    }

    private suspend fun queue(
        now: Instant, opType: String, uid: String?, employee: EmployeeEntity?, sessionId: String?,
        outcome: String, message: String,
    ) {
        db.syncQueue().insert(
            SyncOpEntity(
                eventId = newId(), opType = opType, tagUid = uid, employeeId = employee?.id, employeeName = employee?.fullName,
                occurredAt = now.toEpochMilli(), sessionId = sessionId, localOutcome = outcome, localMessage = message,
                status = SyncOpEntity.PENDING, createdAt = now.toEpochMilli(), updatedAt = now.toEpochMilli(),
            ),
        )
    }

    /**
     * Flags a stale OPEN session as INCOMPLETE on the device with the required note.
     * The server applies the same rule; its version replaces this one after synchronisation.
     */
    private suspend fun flagIncompleteLocally(sessionId: String, now: Instant) {
        val s = db.sessions().byId(sessionId) ?: return
        if (s.status != SessionStatus.OPEN.name) return
        db.sessions().upsert(s.copy(status = SessionStatus.INCOMPLETE.name, updatedAt = now.toEpochMilli()))
        db.notes().insertIgnore(
            NoteEntity("local-$sessionId", sessionId, "MISSING_CHECKOUT_AUTO", AttendanceRules.MISSING_CHECKOUT_NOTE, now.toEpochMilli(), localOnly = true),
        )
    }

    /** Flags every stale open session on the device (used when the app opens and after synchronisation). */
    suspend fun detectIncompleteLocally(): Int {
        val now = clock()
        val (rules, _) = settings()
        var count = 0
        db.withTransaction {
            db.sessions().allOpen().forEach {
                if (AttendanceRules.isPastIncompleteLimit(Instant.ofEpochMilli(it.checkInAt), now, rules)) {
                    flagIncompleteLocally(it.id, now); count++
                }
            }
        }
        return count
    }

    /**
     * "Check Attendance Status". Strictly read-only: this method only performs
     * SELECT queries and never writes to the database or the SyncQueue.
     */
    suspend fun verify(rawUid: String): VerificationResult {
        val uid = TagUid.normalize(rawUid)
        val (_, fmt) = settings()
        val tag = db.tags().byUid(uid)?.takeIf { it.employeeId != null && !it.retired }
        val employee = tag?.employeeId?.let { db.employees().byId(it) }
            ?: return VerificationResult(false, null, null, null, "Unknown or unassigned NFC tag. No employee is linked to this tag.")
        val today = fmt.localDate(clock())
        val sessions = db.sessions().forEmployeeBetween(employee.id, fmt.startOfDay(today).toEpochMilli(), fmt.endOfDayExclusive(today).toEpochMilli())
        val notes = if (sessions.isEmpty()) emptyList() else db.notes().forSessions(sessions.map { it.id })
        val views = sessions.map { s ->
            AttendanceStatusReport.SessionView(
                s.id, SessionStatus.parse(s.status), Instant.ofEpochMilli(s.checkInAt), s.checkOutAt?.let { Instant.ofEpochMilli(it) },
                notes.filter { it.sessionId == s.id }.map { it.body }.distinct(),
            )
        }
        val report = AttendanceStatusReport.build(today, views, fmt)
        return VerificationResult(true, employee.fullName, employee.employeeCode, report, report.headline)
    }
}
