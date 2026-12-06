package com.nfcattendance.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EmployeeDao {
    @Upsert suspend fun upsertAll(items: List<EmployeeEntity>)
    @Upsert suspend fun upsert(item: EmployeeEntity)

    @Query("SELECT * FROM employees WHERE id = :id") suspend fun byId(id: String): EmployeeEntity?
    @Query("SELECT * FROM employees WHERE id = :id") fun observe(id: String): Flow<EmployeeEntity?>

    @Query(
        """SELECT * FROM employees
           WHERE (:status IS NULL OR status = :status)
             AND (:query = '' OR fullName LIKE '%' || :query || '%' OR employeeCode LIKE '%' || :query || '%')
           ORDER BY fullName COLLATE NOCASE"""
    )
    fun search(query: String, status: String?): Flow<List<EmployeeEntity>>

    @Query("SELECT COUNT(*) FROM employees WHERE status = 'ACTIVE'") fun observeActiveCount(): Flow<Int>
}

@Dao
interface TagDao {
    @Upsert suspend fun upsertAll(items: List<TagEntity>)
    @Query("SELECT * FROM nfc_tags WHERE uid = :uid") suspend fun byUid(uid: String): TagEntity?
    @Query("SELECT * FROM nfc_tags WHERE employeeId = :employeeId AND retired = 0 LIMIT 1") suspend fun forEmployee(employeeId: String): TagEntity?
    @Query("SELECT * FROM nfc_tags WHERE employeeId = :employeeId AND retired = 0 LIMIT 1") fun observeForEmployee(employeeId: String): Flow<TagEntity?>
}

data class SessionWithEmployee(
    val id: String,
    val employeeId: String,
    val fullName: String,
    val employeeCode: String,
    val status: String,
    val checkInAt: Long,
    val checkOutAt: Long?,
    val pendingSync: Boolean,
)

@Dao
interface SessionDao {
    @Upsert suspend fun upsert(item: SessionEntity)
    @Upsert suspend fun upsertAll(items: List<SessionEntity>)

    @Query("SELECT * FROM attendance_sessions WHERE id = :id") suspend fun byId(id: String): SessionEntity?
    @Query("DELETE FROM attendance_sessions WHERE id = :id AND pendingSync = 1") suspend fun deleteLocalOnly(id: String)

    @Query("SELECT * FROM attendance_sessions WHERE employeeId = :employeeId AND status = 'OPEN' ORDER BY checkInAt DESC LIMIT 1")
    suspend fun openSession(employeeId: String): SessionEntity?

    @Query(
        """SELECT MAX(CASE WHEN checkOutAt IS NOT NULL AND checkOutSource IS NOT NULL AND checkOutSource != 'ADMIN_MANUAL'
                          AND checkOutAt > checkInAt THEN checkOutAt ELSE checkInAt END)
           FROM attendance_sessions WHERE employeeId = :employeeId"""
    )
    suspend fun latestEventAt(employeeId: String): Long?

    @Query("SELECT * FROM attendance_sessions WHERE employeeId = :employeeId AND checkInAt >= :from AND checkInAt < :to ORDER BY checkInAt")
    suspend fun forEmployeeBetween(employeeId: String, from: Long, to: Long): List<SessionEntity>

    @Query("SELECT * FROM attendance_sessions WHERE status = 'OPEN'") suspend fun allOpen(): List<SessionEntity>

    @Query("SELECT COUNT(*) FROM attendance_sessions WHERE status = 'OPEN'") fun observeOpenCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM attendance_sessions WHERE status = 'INCOMPLETE'") fun observeIncompleteCount(): Flow<Int>

    @Query(
        """SELECT s.id, s.employeeId, e.fullName, e.employeeCode, s.status, s.checkInAt, s.checkOutAt, s.pendingSync
           FROM attendance_sessions s JOIN employees e ON e.id = s.employeeId
           WHERE s.status = :status ORDER BY s.checkInAt DESC"""
    )
    fun observeByStatus(status: String): Flow<List<SessionWithEmployee>>

    @Query(
        """SELECT s.id, s.employeeId, e.fullName, e.employeeCode, s.status, s.checkInAt, s.checkOutAt, s.pendingSync
           FROM attendance_sessions s JOIN employees e ON e.id = s.employeeId
           WHERE s.employeeId = :employeeId ORDER BY s.checkInAt DESC LIMIT 100"""
    )
    fun observeHistory(employeeId: String): Flow<List<SessionWithEmployee>>

    @Query("SELECT COUNT(*) FROM attendance_sessions") suspend fun count(): Int
}

@Dao
interface NoteDao {
    @Upsert suspend fun upsertAll(items: List<NoteEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIgnore(item: NoteEntity)
    @Query("SELECT * FROM attendance_notes WHERE sessionId = :sessionId ORDER BY createdAt") suspend fun forSession(sessionId: String): List<NoteEntity>
    @Query("SELECT * FROM attendance_notes WHERE sessionId IN (:sessionIds) ORDER BY createdAt") suspend fun forSessions(sessionIds: List<String>): List<NoteEntity>
    @Query("DELETE FROM attendance_notes WHERE sessionId = :sessionId AND localOnly = 1") suspend fun deleteLocalOnly(sessionId: String)
}

@Dao
interface SettingDao {
    @Upsert suspend fun upsertAll(items: List<SettingEntity>)
    @Query("SELECT * FROM app_settings") suspend fun all(): List<SettingEntity>
    @Query("SELECT * FROM app_settings") fun observeAll(): Flow<List<SettingEntity>>
}

@Dao
interface SyncQueueDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(op: SyncOpEntity)
    @Upsert suspend fun update(op: SyncOpEntity)
    @Query("SELECT * FROM sync_queue WHERE eventId = :id") suspend fun byId(id: String): SyncOpEntity?
    @Query("SELECT * FROM sync_queue WHERE status = 'PENDING' ORDER BY occurredAt, createdAt") suspend fun pending(): List<SyncOpEntity>
    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'PENDING'") fun observePendingCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'PENDING'") suspend fun pendingCount(): Int
    @Query("SELECT COUNT(*) FROM sync_queue WHERE status IN ('CONFLICT', 'FAILED')") fun observeProblemCount(): Flow<Int>
    @Query("SELECT * FROM sync_queue ORDER BY createdAt DESC LIMIT :limit") fun observeRecent(limit: Int): Flow<List<SyncOpEntity>>
    @Query("SELECT * FROM sync_queue ORDER BY createdAt DESC LIMIT 1") fun observeLatest(): Flow<SyncOpEntity?>
    @Query("UPDATE sync_queue SET status = 'PENDING', lastError = NULL WHERE status = 'FAILED'") suspend fun retryFailed(): Int
    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'PENDING' AND sessionId = :sessionId") suspend fun pendingForSession(sessionId: String): Int
}

@Dao
interface SyncStateDao {
    @Upsert suspend fun put(item: SyncStateEntity)
    @Query("SELECT value FROM sync_state WHERE `key` = :key") suspend fun get(key: String): String?
    @Query("SELECT value FROM sync_state WHERE `key` = :key") fun observe(key: String): Flow<String?>
}
