package com.nfcattendance.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Local copy of an employee (synchronised from Supabase). */
@Entity(tableName = "employees", indices = [Index("employeeCode"), Index("status")])
data class EmployeeEntity(
    @PrimaryKey val id: String,
    val employeeCode: String,
    val fullName: String,
    val status: String,
    val notes: String?,
    val updatedAt: Long,
)

/** Local copy of an NFC tag and its assignment. */
@Entity(tableName = "nfc_tags", indices = [Index("employeeId")])
data class TagEntity(
    @PrimaryKey val uid: String,
    val id: String,
    val employeeId: String?,
    val retired: Boolean,
    val label: String?,
    val updatedAt: Long,
)

/**
 * Attendance session. Rows come from the server or are created locally when a
 * scan is registered offline (pendingSync = true until the server confirms).
 */
@Entity(tableName = "attendance_sessions", indices = [Index("employeeId"), Index("status"), Index("checkInAt")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val status: String,
    val checkInAt: Long,
    val checkOutAt: Long?,
    val checkInSource: String,
    val checkOutSource: String?,
    val pendingSync: Boolean,
    val updatedAt: Long,
)

@Entity(tableName = "attendance_notes", indices = [Index("sessionId")])
data class NoteEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val noteType: String,
    val body: String,
    val createdAt: Long,
    /** True for a note generated on the device while offline (replaced by the server note after sync). */
    val localOnly: Boolean = false,
)

@Entity(tableName = "app_settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/**
 * SyncQueue: one row per attendance operation registered on this device.
 * Rows are never deleted automatically; confirmed rows are kept as a local log.
 */
@Entity(tableName = "sync_queue", indices = [Index("status"), Index("createdAt")])
data class SyncOpEntity(
    @PrimaryKey val eventId: String,
    /** NFC_SCAN, SELF_CHECK_IN or SELF_CHECK_OUT */
    val opType: String,
    val tagUid: String?,
    val employeeId: String?,
    val employeeName: String?,
    val occurredAt: Long,
    /** Session ID proposed by the device for a new check-in. */
    val sessionId: String?,
    /** Result decided on the device (CHECK_IN, CHECK_OUT, UNKNOWN_TAG, ...). */
    val localOutcome: String,
    val localMessage: String,
    /** PENDING, CONFIRMED, CONFLICT or FAILED */
    val status: String,
    val serverOutcome: String? = null,
    val serverMessage: String? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val PENDING = "PENDING"
        const val CONFIRMED = "CONFIRMED"
        const val CONFLICT = "CONFLICT"
        const val FAILED = "FAILED"
    }
}

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val key: String,
    val value: String,
)
