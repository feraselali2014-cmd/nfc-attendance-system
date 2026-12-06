package com.nfcattendance.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nfcattendance.app.AttendanceApp
import com.nfcattendance.app.data.local.EmployeeEntity
import com.nfcattendance.app.data.local.SessionWithEmployee
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.data.local.TagEntity
import com.nfcattendance.app.data.repository.ScanFeedback
import com.nfcattendance.app.data.repository.SyncRepository
import com.nfcattendance.app.data.repository.VerificationResult
import com.nfcattendance.app.sync.SyncScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the NFC reader currently does with a scanned tag. */
sealed interface ScanMode {
    data object Off : ScanMode
    data object Attendance : ScanMode
    data object Verification : ScanMode
    data class AssignTag(val employeeId: String, val employeeName: String) : ScanMode
}

sealed interface Screen {
    data object Setup : Screen
    data object Login : Screen
    data object Home : Screen
    data object Employees : Screen
    data class EmployeeDetail(val id: String) : Screen
    data class EmployeeEdit(val id: String?) : Screen
    data object Incomplete : Screen
    data object SyncLog : Screen
}

data class DashboardState(
    val presentCount: Int = 0,
    val activeEmployees: Int = 0,
    val incompleteCount: Int = 0,
    val pendingSync: Int = 0,
    val problemCount: Int = 0,
    val online: Boolean = false,
    val lastSuccess: String? = null,
    val lastError: String? = null,
    val latestOperation: SyncOpEntity? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as AttendanceApp).container
    private val db = c.database

    private val _screen = MutableStateFlow(initialScreen())
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _scanMode = MutableStateFlow<ScanMode>(ScanMode.Off)
    val scanMode: StateFlow<ScanMode> = _scanMode.asStateFlow()

    private val _feedback = MutableStateFlow<ScanFeedback?>(null)
    val feedback: StateFlow<ScanFeedback?> = _feedback.asStateFlow()

    private val _verification = MutableStateFlow<VerificationResult?>(null)
    val verification: StateFlow<VerificationResult?> = _verification.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    val employeeQuery = MutableStateFlow("")
    val employeeStatusFilter = MutableStateFlow<String?>(null)

    val authEmail: String? get() = c.authStore.email
    val isAdmin: Boolean get() = c.authStore.isAdmin
    val myEmployeeName: String? get() = c.authStore.employeeName
    val supabaseUrl: String get() = c.authStore.supabaseUrl
    val anonKey: String get() = c.authStore.anonKey

    val dashboard: StateFlow<DashboardState> = combine(
        combine(db.sessions().observeOpenCount(), db.employees().observeActiveCount(), db.sessions().observeIncompleteCount()) { a, b, i -> Triple(a, b, i) },
        combine(db.syncQueue().observePendingCount(), db.syncQueue().observeProblemCount(), c.connectivity.online) { p, x, o -> Triple(p, x, o) },
        combine(db.syncState().observe(SyncRepository.KEY_LAST_SUCCESS), db.syncState().observe(SyncRepository.KEY_LAST_ERROR), db.syncQueue().observeLatest()) { s, e, l -> Triple(s, e, l) },
    ) { a, b, d ->
        DashboardState(a.first, a.second, a.third, b.first, b.second, b.third, d.first, d.second?.takeIf { it.isNotBlank() }, d.third)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardState())

    val employees: StateFlow<List<EmployeeEntity>> = combine(employeeQuery, employeeStatusFilter) { q, s -> q.trim() to s }
        .flatMapLatest { (q, s) -> db.employees().search(q, s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val incompleteSessions: StateFlow<List<SessionWithEmployee>> = db.sessions().observeByStatus("INCOMPLETE")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentOperations: StateFlow<List<SyncOpEntity>> = db.syncQueue().observeRecent(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun employee(id: String): Flow<EmployeeEntity?> = db.employees().observe(id)
    fun tagFor(id: String): Flow<TagEntity?> = db.tags().observeForEmployee(id)
    fun history(id: String): Flow<List<SessionWithEmployee>> = db.sessions().observeHistory(id)

    private var dismissJob: Job? = null

    init {
        viewModelScope.launch {
            // Automatic synchronisation when the connection returns.
            c.connectivity.online.collect { online -> if (online && c.authStore.isSignedIn) SyncScheduler.requestSync(getApplication()) }
        }
        viewModelScope.launch { runCatching { c.attendanceRepository.detectIncompleteLocally() } }
    }

    private fun initialScreen(): Screen = when {
        !c.authStore.isConfigured -> Screen.Setup
        !c.authStore.isSignedIn -> Screen.Login
        else -> Screen.Home
    }

    fun navigate(screen: Screen) { _error.value = null; _screen.value = screen }

    fun back(): Boolean {
        val target = when (val s = _screen.value) {
            Screen.Employees, Screen.Incomplete, Screen.SyncLog -> Screen.Home
            is Screen.EmployeeDetail -> Screen.Employees
            is Screen.EmployeeEdit -> if (s.id != null) Screen.EmployeeDetail(s.id) else Screen.Employees
            else -> return false
        }
        if (_scanMode.value is ScanMode.AssignTag) _scanMode.value = ScanMode.Off
        navigate(target)
        return true
    }

    // ----- Backend setup and sign-in -----

    fun saveBackend(url: String, key: String) {
        val u = url.trim().trimEnd('/')
        if (!u.startsWith("https://")) { _error.value = "The Supabase URL must start with https://"; return }
        if (key.isBlank()) { _error.value = "The anon (public) key is required."; return }
        if (key.contains("service_role")) { _error.value = "Never use the service-role key in the app. Use the anon (public) key."; return }
        c.authStore.supabaseUrl = u
        c.authStore.anonKey = key
        navigate(Screen.Login)
    }

    fun signIn(email: String, password: String) = launchBusy {
        c.adminRepository.signIn(email, password)
        SyncScheduler.schedulePeriodic(getApplication(), 15)
        SyncScheduler.requestSync(getApplication())
        navigate(Screen.Home)
    }

    fun signOut() {
        viewModelScope.launch {
            if (db.syncQueue().pendingCount() > 0) {
                _error.value = "There are operations waiting for synchronisation. Connect to the internet and synchronise before signing out."
                return@launch
            }
            _scanMode.value = ScanMode.Off
            SyncScheduler.cancelAll(getApplication())
            c.authStore.signOut()
            navigate(Screen.Login)
        }
    }

    // ----- Scanning -----

    fun setScanMode(mode: ScanMode) {
        _scanMode.value = mode
        if (mode != ScanMode.Verification) _verification.value = null
    }

    fun onTagScanned(uid: String) {
        when (val mode = _scanMode.value) {
            ScanMode.Off -> Unit
            ScanMode.Attendance -> viewModelScope.launch {
                val fb = runCatching { c.attendanceRepository.registerScan(uid) }
                    .getOrElse { ScanFeedback(ScanFeedback.Kind.ERROR, "Error", it.message ?: "The scan could not be registered.") }
                showFeedback(fb)
                if (fb.pendingSync) SyncScheduler.requestSync(getApplication())
            }
            ScanMode.Verification -> viewModelScope.launch {
                val res = runCatching { c.attendanceRepository.verify(uid) }.getOrElse { VerificationResult(false, null, null, null, it.message ?: "Error") }
                _verification.value = res
                if (res.found) c.sounds.ignored() else c.sounds.error()
            }
            is ScanMode.AssignTag -> launchBusy {
                c.adminRepository.assignTag(mode.employeeId, uid)
                _scanMode.value = ScanMode.Off
                c.sounds.checkIn()
                _feedback.value = ScanFeedback(ScanFeedback.Kind.CHECK_IN, "Tag assigned", "NFC tag assigned to ${mode.employeeName}.", mode.employeeName)
                scheduleDismiss()
            }
        }
    }

    fun registerSelf(checkIn: Boolean) {
        viewModelScope.launch {
            val fb = runCatching { c.attendanceRepository.registerSelf(checkIn) }
                .getOrElse { ScanFeedback(ScanFeedback.Kind.ERROR, "Error", it.message ?: "The operation failed.") }
            showFeedback(fb)
            if (fb.pendingSync) SyncScheduler.requestSync(getApplication())
        }
    }

    private suspend fun showFeedback(fb: ScanFeedback) {
        _feedback.value = fb
        when (fb.kind) {
            ScanFeedback.Kind.CHECK_IN -> c.sounds.checkIn()
            ScanFeedback.Kind.CHECK_OUT -> c.sounds.checkOut()
            ScanFeedback.Kind.IGNORED -> c.sounds.ignored()
            else -> c.sounds.error()
        }
        scheduleDismiss()
    }

    private suspend fun dismissSeconds(): Long =
        db.settings().all().firstOrNull { it.key == "feedback_dismiss_seconds" }?.value?.trim('"')?.toLongOrNull() ?: 4L

    private fun scheduleDismiss() {
        dismissJob?.cancel()
        dismissJob = viewModelScope.launch {
            delay(dismissSeconds() * 1000)
            _feedback.value = null
        }
    }

    fun dismissFeedback() { _feedback.value = null }
    fun clearError() { _error.value = null }

    // ----- Synchronisation -----

    fun syncNow() {
        viewModelScope.launch {
            _syncing.value = true
            val r = runCatching { c.syncRepository.syncNow() }
            _syncing.value = false
            r.onFailure { _error.value = SyncRepository.describe(it) }
            r.onSuccess { if (it.retryLater) _error.value = it.message }
            runCatching { c.attendanceRepository.detectIncompleteLocally() }
        }
    }

    fun retryFailed() {
        viewModelScope.launch { c.syncRepository.retryFailed(); syncNow() }
    }

    // ----- Employee management (online, administrator) -----

    fun saveEmployee(id: String?, code: String, name: String, notes: String) = launchBusy {
        val newId = c.adminRepository.saveEmployee(id, code, name, notes)
        navigate(Screen.EmployeeDetail(newId))
    }

    fun setEmployeeStatus(id: String, status: String) = launchBusy {
        c.adminRepository.setStatus(id, status, "Changed on the Android device")
    }

    fun unassignTag(id: String) = launchBusy { c.adminRepository.unassignTag(id) }

    private fun launchBusy(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            _error.value = null
            try {
                block()
            } catch (e: Exception) {
                _error.value = SyncRepository.describe(e).let {
                    if (e is com.nfcattendance.app.data.remote.NetworkException) "This action needs an internet connection. $it" else it
                }
            } finally {
                _busy.value = false
            }
        }
    }
}
