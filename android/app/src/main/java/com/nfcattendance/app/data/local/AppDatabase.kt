package com.nfcattendance.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        EmployeeEntity::class,
        TagEntity::class,
        SessionEntity::class,
        NoteEntity::class,
        SettingEntity::class,
        SyncOpEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun employees(): EmployeeDao
    abstract fun tags(): TagDao
    abstract fun sessions(): SessionDao
    abstract fun notes(): NoteDao
    abstract fun settings(): SettingDao
    abstract fun syncQueue(): SyncQueueDao
    abstract fun syncState(): SyncStateDao

    companion object {
        const val NAME = "nfc_attendance.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                // Future schema versions must add explicit Migration objects here.
                // Destructive migration is deliberately NOT enabled: the SyncQueue must never be lost.
                .build()
    }
}
