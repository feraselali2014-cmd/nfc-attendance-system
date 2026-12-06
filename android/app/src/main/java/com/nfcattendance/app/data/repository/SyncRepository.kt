package com.nfcattendance.app.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.nfcattendance.app.data.local.AppDatabase
import com.nfcattendance.app.data.local.EmployeeEntity
import com.nfcattendance.app.data.local.NoteEntity
import com.nfcattendance.app.data.local.SessionEntity
import com.nfcattendance.app.data.local.SettingEntity
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.data.local.SyncStateEntity
import com.nfcattendance.app.data.local.TagEntity
import com.nfcattendance.app.data.remote.ApiException
import com.nfcattendance.app.data.remote.AuthStore
import com.nfcattendance.app.data.remote.NetworkException
import com.nfcattendance.app.data.remote.SupabaseApi
import com.nfcattendance.core.SyncReconciler
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Outcome of one synchronisation run. */
data class SyncResult(
    val pushed: Int,
    val conflicts: Int,
    val failed: Int,
    val pulled: Int,
    val retryLater: Boolean,
    val message: String,
)

/**
 * Two-way synchronisation between Room and Supabase.
 *
 * 1. PUSH: pending SyncQueue operations are sent in chronological order. Each
 *    carries its client event ID, so a retry after an interruption is
 *    recognised by the server and never creates a duplicate.
 * 2. PULL: employees, tags, settings, sessions and notes changed on the server
 *    (for example in the web dashboard) are downloaded and stored locally.
 *
 * A local operation is marked as synchronised only after the server confirmed it.
 */
class SyncRepository(
    private val db: AppDatabase,
    private val api: SupabaseApi,
    private val store: AuthStore,
    private val clock: () -> Instant = { Instant.now() },
) {

    suspend fun syncNow(): SyncResult {
        if (!store.isConfigured || !store.isSignedIn) {
            return SyncResult(0, 0, 0, 0, false, "Not signed in. Synchronisation is paused.")
        }
        val push = push()
        if (push.retryLater) {
            setState(KEY_LAST_ERROR, push.message)
            return push
        }
        return try {
            val pulled = pull()
            setState(KEY_LAST_SUCCESS, clock().toString())
            setState(KEY_LAST_ERROR, "")
            push.copy(pulled = pulled, message = "Synchronisation completed.")
        } catch (e: Exception) {
            val msg = describe(e)
            setState(KEY_LAST_ERROR, msg)
            push.copy(retryLater = true, message = msg)
        }
    }

    /** Uploads pending operations. Stops at the first network problem so the order is preserved. */
    suspend fun push(): SyncResult {
        var pushed = 0; var conflicts = 0; var failed = 0
        for (op in db.syncQueue().pending()) {
            try {
                val result = send(op).jsonObject
                pushed++
                if (applyServerResult(op, result)) conflicts++
            } catch (e: NetworkException) {
                recordAttempt(op, e.message)
                return SyncResult(pushed, conflicts, failed, 0, true, "Offline: ${db.syncQueue().pendingCount()} operation(s) waiting for synchronisation.")
            } catch (e: ApiException) {
                if (e.isRetryable || e.isAuthError) {
                    recordAttempt(op, e.message)
                    val msg = if (e.isAuthError) "Session expired. Sign in again to continue synchronisation." else "Server temporarily unavailable. Will retry."
                    return SyncResult(pushed, conflicts, failed, 0, true, msg)
                }
                // Permanent rejection (for example missing permission). Kept for review, never deleted.
                failed++
                db.syncQueue().update(op.copy(status = SyncOpEntity.FAILED, attempts = op.attempts + 1, lastError = e.message, updatedAt = clock().toEpochMilli()))
            }
        }
        return SyncResult(pushed, conflicts, failed, 0, false, "Uploaded $pushed operation(s).")
    }

    private suspend fun send(op: SyncOpEntity) = when (op.opType) {
        "NFC_SCAN" -> api.rpc("submit_scan", buildJsonObject {
            put("p_event_id", op.eventId)
            put("p_tag_uid", op.tagUid ?: "")
            put("p_occurred_at", Instant.ofEpochMilli(op.occurredAt).toString())
            put("p_device_id", store.deviceId)
            put("p_device_info", store.deviceInfo)
            op.sessionId?.let { put("p_session_id", it) }
        })
        "SELF_CHECK_IN", "SELF_CHECK_OUT" -> api.rpc("admin_self_attendance", buildJsonObject {
            put("p_event_id", op.eventId)
            put("p_action", if (op.opType == "SELF_CHECK_IN") "CHECK_IN" else "CHECK_OUT")
            put("p_occurred_at", Instant.ofEpochMilli(op.occurredAt).toString())
            put("p_device_id", store.deviceId)
            put("p_device_info", store.deviceInfo)
            op.sessionId?.let { put("p_session_id", it) }
        })
        else -> error("Unknown operation type ${op.opType}")
    }

    /** Applies the authoritative server result. Returns true when it differed from the local result. */
    internal suspend fun applyServerResult(op: SyncOpEntity, result: JsonObject): Boolean {
        val serverOutcome = result.reqStr("outcome")
        val serverSession = result["session"].asObjectOrNull()
        val plan = SyncReconciler.reconcile(
            localOutcome = op.localOutcome,
            localSessionId = if (op.localOutcome == "CHECK_IN") op.sessionId else null,
            serverOutcome = serverOutcome,
            serverSessionId = serverSession?.str("id"),
        )
        db.withTransaction {
            plan.removeLocalSessionId?.let {
                db.notes().deleteLocalOnly(it)
                db.sessions().deleteLocalOnly(it)
            }
            serverSession?.let { db.sessions().upsert(sessionFromJson(it)) }
            db.syncQueue().update(
                op.copy(
                    status = if (plan.conflict) SyncOpEntity.CONFLICT else SyncOpEntity.CONFIRMED,
                    serverOutcome = serverOutcome,
                    serverMessage = plan.conflictMessage?.let { "$it ${result.str("message").orEmpty()}" } ?: result.str("message"),
                    attempts = op.attempts + 1,
                    lastError = null,
                    updatedAt = clock().toEpochMilli(),
                ),
            )
        }
        return plan.conflict
    }

    private suspend fun recordAttempt(op: SyncOpEntity, error: String?) {
        db.syncQueue().update(op.copy(attempts = op.attempts + 1, lastError = error, updatedAt = clock().toEpochMilli()))
    }

    /** Downloads server-side changes. Returns the number of rows received. */
    suspend fun pull(): Int {
        // Let the server flag stale sessions first so the device receives the notes.
        runCatching { api.rpc("detect_incomplete_sessions", buildJsonObject { }) }
            .onFailure { Log.w(TAG, "detect_incomplete_sessions failed: ${it.message}") }

        var count = 0

        val settings = api.select("app_settings", listOf("select" to "key,value"))
        db.settings().upsertAll(settings.map { val o = it.jsonObject; SettingEntity(o.reqStr("key"), o["value"].toString()) })
        count += settings.size

        val historyDays = db.settings().all().firstOrNull { it.key == "sync_history_days" }?.value?.trim('"')?.toLongOrNull() ?: 35L
        val historyStart = clock().minus(historyDays, ChronoUnit.DAYS)

        count += pullTable("employees", KEY_EMPLOYEES, extra = emptyList()) { rows ->
            db.employees().upsertAll(rows.map {
                EmployeeEntity(it.reqStr("id"), it.reqStr("employee_code"), it.reqStr("full_name"), it.reqStr("status"), it.str("notes"), it.instant("updated_at")!!.toEpochMilli())
            })
        }
        count += pullTable("nfc_tags", KEY_TAGS, extra = emptyList()) { rows ->
            db.tags().upsertAll(rows.map {
                TagEntity(it.reqStr("uid"), it.reqStr("id"), it.str("employee_id"), it.bool("retired"), it.str("label"), it.instant("updated_at")!!.toEpochMilli())
            })
        }
        count += pullTable("attendance_sessions", KEY_SESSIONS, extra = listOf("check_in_at" to "gte.$historyStart")) { rows ->
            db.withTransaction {
                for (row in rows) {
                    val id = row.reqStr("id")
                    // Local operations that are still pending win until they have been uploaded.
                    if (db.syncQueue().pendingForSession(id) > 0) continue
                    db.sessions().upsert(sessionFromJson(row))
                }
            }
        }
        count += pullTable("attendance_notes", KEY_NOTES, extra = listOf("created_at" to "gte.$historyStart")) { rows ->
            db.withTransaction {
                rows.forEach { db.notes().deleteLocalOnly(it.reqStr("session_id")) }
                db.notes().upsertAll(rows.map {
                    NoteEntity(it.reqStr("id"), it.reqStr("session_id"), it.reqStr("note_type"), it.reqStr("body"), it.instant("created_at")!!.toEpochMilli())
                })
            }
        }
        return count
    }

    /** Pages through rows changed since the stored cursor (updated_at). */
    private suspend fun pullTable(
        table: String,
        cursorKey: String,
        extra: List<Pair<String, String>>,
        save: suspend (List<JsonObject>) -> Unit,
    ): Int {
        val cursor = db.syncState().get(cursorKey) ?: "1970-01-01T00:00:00Z"
        var offset = 0
        var total = 0
        var maxUpdated: Instant? = null
        while (true) {
            val page = api.select(
                table,
                listOf("select" to "*", "updated_at" to "gte.$cursor", "order" to "updated_at.asc,id.asc", "limit" to PAGE.toString(), "offset" to offset.toString()) + extra,
            ).map { it.jsonObject }
            if (page.isEmpty()) break
            save(page)
            val pageMax = page.mapNotNull { it.instant("updated_at") }.maxOrNull()
            val currentMax = maxUpdated
            if (pageMax != null && (currentMax == null || pageMax.isAfter(currentMax))) maxUpdated = pageMax
            total += page.size
            if (page.size < PAGE) break
            offset += PAGE
        }
        val finalMax = maxUpdated
        if (finalMax != null) setState(cursorKey, finalMax.toString())
        return total
    }

    private suspend fun setState(key: String, value: String) = db.syncState().put(SyncStateEntity(key, value))

    suspend fun retryFailed(): Int = db.syncQueue().retryFailed()

    companion object {
        private const val TAG = "SyncRepository"
        private const val PAGE = 1000
        const val KEY_LAST_SUCCESS = "last_success"
        const val KEY_LAST_ERROR = "last_error"
        private const val KEY_EMPLOYEES = "cursor_employees"
        private const val KEY_TAGS = "cursor_tags"
        private const val KEY_SESSIONS = "cursor_sessions"
        private const val KEY_NOTES = "cursor_notes"

        internal fun sessionFromJson(o: JsonObject) = SessionEntity(
            id = o.reqStr("id"),
            employeeId = o.reqStr("employee_id"),
            status = o.reqStr("status"),
            checkInAt = o.instant("check_in_at")!!.toEpochMilli(),
            checkOutAt = o.instant("check_out_at")?.toEpochMilli(),
            checkInSource = o.str("check_in_source") ?: "NFC",
            checkOutSource = o.str("check_out_source"),
            pendingSync = false,
            updatedAt = o.instant("updated_at")?.toEpochMilli() ?: 0L,
        )

        fun describe(e: Throwable): String = when (e) {
            is NetworkException -> "Offline. Changes are saved on this device and will be synchronised automatically."
            is ApiException -> e.message
            else -> e.message ?: e.javaClass.simpleName
        }
    }
}
