package com.nfcattendance.app

import android.app.Application
import com.nfcattendance.app.sync.SyncScheduler

class AttendanceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (container.authStore.isSignedIn) {
            SyncScheduler.schedulePeriodic(this, 15)
            SyncScheduler.requestSync(this)
        }
    }
}
