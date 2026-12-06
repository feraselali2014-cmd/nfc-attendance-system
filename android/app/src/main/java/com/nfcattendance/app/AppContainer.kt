package com.nfcattendance.app

import android.content.Context
import com.nfcattendance.app.data.local.AppDatabase
import com.nfcattendance.app.data.remote.AuthStore
import com.nfcattendance.app.data.remote.SupabaseApi
import com.nfcattendance.app.data.repository.AdminRepository
import com.nfcattendance.app.data.repository.AttendanceRepository
import com.nfcattendance.app.data.repository.SyncRepository
import com.nfcattendance.app.feedback.SoundPlayer
import com.nfcattendance.app.sync.ConnectivityObserver

/** Manual dependency injection container (one instance per process). */
class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.create(context)
    val authStore = AuthStore(context)
    val api = SupabaseApi(authStore)
    val attendanceRepository = AttendanceRepository(database, authStore)
    val syncRepository = SyncRepository(database, api, authStore)
    val adminRepository = AdminRepository(api, authStore, syncRepository)
    val connectivity = ConnectivityObserver(context)
    val sounds = SoundPlayer()
}
