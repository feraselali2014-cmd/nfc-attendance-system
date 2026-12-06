package com.nfcattendance.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nfcattendance.app.data.local.AppDatabase
import com.nfcattendance.app.data.local.EmployeeEntity
import com.nfcattendance.app.data.local.SyncOpEntity
import com.nfcattendance.app.data.local.TagEntity
import com.nfcattendance.app.data.remote.AuthStore
import com.nfcattendance.app.data.remote.SupabaseApi
import com.nfcattendance.app.data.repository.AttendanceRepository
import com.nfcattendance.app.data.repository.ScanFeedback
import com.nfcattendance.app.data.repository.SyncRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Integration tests of the offline-first path: Room + SyncQueue + synchronisation
 * against a fake Supabase server (MockWebServer). Runs on the JVM with Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OfflineSyncTest {

    private lateinit var db: AppDatabase
    private lateinit var store: AuthStore
    private lateinit var server: MockWebServer
    private var now: Instant = Instant.parse("2026-03-10T07:00:00Z")
    private lateinit var attendance: AttendanceRepository
    private lateinit var sync: SyncRepository

    /** Programmable fake backend. */
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val requestBodies = CopyOnWriteArrayList<String>()
    @Volatile private var offline = false
    @Volatile private var scanResponder: (String) -> String = { body -> serverResult(body, "CHECK_IN") }
    @Volatile private var tables: Map<String, String> = emptyMap()

    private val employee = EmployeeEntity("emp-1", "EMP-001", "Bianca Baker", "ACTIVE", null, 0)

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val body = request.body.readUtf8()
                requestBodies += body
                if (offline) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/rest/v1/rpc/submit_scan") || path.startsWith("/rest/v1/rpc/admin_self_attendance") ->
                        MockResponse().setBody(scanResponder(body))
                    path.startsWith("/rest/v1/rpc/") -> MockResponse().setBody("0")
                    path.startsWith("/rest/v1/") -> {
                        val table = path.removePrefix("/rest/v1/").substringBefore('?')
                        val offset = request.requestUrl?.queryParameter("offset")?.toIntOrNull() ?: 0
                        MockResponse().setBody(if (offset > 0) "[]" else tables[table] ?: "[]")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        store = AuthStore(context).apply {
            supabaseUrl = server.url("/").toString().trimEnd('/').replace("127.0.0.1", "localhost")
            anonKey = "test-anon-key"
            accessToken = "token"; refreshToken = "refresh"; expiresAtMillis = Long.MAX_VALUE
            role = "ADMIN"; employeeId = "emp-1"; employeeName = "Bianca Baker"
        }
        attendance = AttendanceRepository(db, store, clock = { now })
        sync = SyncRepository(db, SupabaseApi(store), store, clock = { now })
        db.employees().upsert(employee)
        db.tags().upsertAll(listOf(TagEntity("04A1B2C3D4E5F6", "tag-1", "emp-1", false, null, 0)))
    }

    @After fun tearDown() { db.close(); server.shutdown() }

    private fun serverResult(body: String, outcome: String, duplicate: Boolean = false): String {
        val eventId = Regex("\"p_event_id\":\"([^\"]+)\"").find(body)!!.groupValues[1]
        val sessionId = Regex("\"p_session_id\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val at = Regex("\"p_occurred_at\":\"([^\"]+)\"").find(body)!!.groupValues[1]
        val session = if (sessionId != null && outcome in listOf("CHECK_IN", "CHECK_OUT")) {
            val status = if (outcome == "CHECK_IN") "OPEN" else "COMPLETED"
            val out = if (outcome == "CHECK_OUT") "\"$at\"" else "null"
            """{"id":"$sessionId","employee_id":"emp-1","status":"$status","check_in_at":"2026-03-10T07:00:00+00:00","check_out_at":$out,
               "check_in_source":"NFC","check_out_source":${if (outcome == "CHECK_OUT") "\"NFC\"" else "null"},"updated_at":"2026-03-10T07:00:01+00:00"}"""
        } else "null"
        return """{"event_id":"$eventId","outcome":"$outcome","message":"Server says $outcome","employee_id":"emp-1","session":$session,"duplicate":$duplicate}"""
    }

    private suspend fun ops() = db.syncQueue().pending()

    @Test fun `26 27 offline scan is registered locally and queued`() = runBlocking {
        offline = true
        val fb = attendance.registerScan("04:a1:b2:c3:d4:e5:f6")
        assertEquals(ScanFeedback.Kind.CHECK_IN, fb.kind)
        assertTrue(fb.pendingSync)
        assertEquals(1, ops().size)
        assertEquals(SyncOpEntity.PENDING, ops().single().status)
        assertEquals("OPEN", db.sessions().openSession("emp-1")!!.status)
        assertTrue(db.sessions().openSession("emp-1")!!.pendingSync)

        val result = sync.syncNow()
        assertTrue(result.retryLater)
        assertEquals("Unsynchronised operations are never deleted", 1, ops().size)
        assertEquals(1, ops().single().attempts)
    }

    @Test fun `02 scan within interval is ignored and not queued`() = runBlocking {
        attendance.registerScan("04A1B2C3D4E5F6")
        now = now.plusSeconds(120)
        val fb = attendance.registerScan("04A1B2C3D4E5F6")
        assertEquals(ScanFeedback.Kind.IGNORED, fb.kind)
        assertEquals(1, ops().size)
    }

    @Test fun `09 unknown tag creates no session but is reported`() = runBlocking {
        val fb = attendance.registerScan("DEADBEEF0001")
        assertEquals(ScanFeedback.Kind.UNKNOWN_TAG, fb.kind)
        assertEquals(0, db.sessions().count())
        assertEquals("UNKNOWN_TAG", ops().single().localOutcome)
    }

    @Test fun `28 automatic synchronisation confirms only after the server answered`() = runBlocking {
        offline = true
        attendance.registerScan("04A1B2C3D4E5F6")
        sync.syncNow()
        assertEquals(SyncOpEntity.PENDING, ops().single().status)
        offline = false
        val result = sync.syncNow()
        assertFalse(result.retryLater)
        assertEquals(0, ops().size)
        val session = db.sessions().openSession("emp-1")!!
        assertFalse("Session is marked synchronised after server confirmation", session.pendingSync)
    }

    @Test fun `29 32 retry after interruption reuses the same event ID`() = runBlocking {
        attendance.registerScan("04A1B2C3D4E5F6")
        val eventId = ops().single().eventId
        offline = true
        sync.syncNow()
        offline = false
        scanResponder = { body -> serverResult(body, "CHECK_IN", duplicate = true) }
        sync.syncNow()
        val scanBodies = requestBodies.filter { it.contains("p_event_id") }
        assertTrue(scanBodies.size >= 2)
        assertTrue(scanBodies.all { it.contains(eventId) })
        assertEquals(SyncOpEntity.CONFIRMED, db.syncQueue().byId(eventId)!!.status)
        assertEquals(1, db.sessions().count())
    }

    @Test fun `31 conflicting server result is applied and kept for review`() = runBlocking {
        attendance.registerScan("04A1B2C3D4E5F6")
        val local = db.sessions().openSession("emp-1")!!
        scanResponder = { body -> serverResult(body, "REJECTED_OUT_OF_ORDER") }
        sync.push()
        assertNull("Optimistic local session removed", db.sessions().byId(local.id))
        assertEquals(0, ops().size)
        val all = requestBodies.filter { it.contains("p_event_id") }
        val eventId = Regex("\"p_event_id\":\"([^\"]+)\"").find(all.first())!!.groupValues[1]
        val stored = db.syncQueue().byId(eventId)!!
        assertEquals(SyncOpEntity.CONFLICT, stored.status)
        assertEquals("REJECTED_OUT_OF_ORDER", stored.serverOutcome)
    }

    @Test fun `30 two-way sync pulls dashboard changes`() = runBlocking {
        tables = mapOf(
            "app_settings" to """[{"key":"min_checkout_interval_minutes","value":10},{"key":"timezone","value":"Europe/Amsterdam"}]""",
            "employees" to """[{"id":"emp-1","employee_code":"EMP-001","full_name":"Bianca Baker-Jansen","status":"ACTIVE","notes":null,"updated_at":"2026-03-10T06:00:00+00:00"},
                               {"id":"emp-2","employee_code":"EMP-002","full_name":"Chris Carter","status":"TEMPORARILY_INACTIVE","notes":"Leave","updated_at":"2026-03-10T06:00:00.123456+00:00"}]""",
            "nfc_tags" to """[{"id":"tag-2","uid":"04112233445566","employee_id":"emp-2","retired":false,"label":null,"updated_at":"2026-03-10T06:00:00+00:00"}]""",
        )
        sync.syncNow()
        assertEquals("Bianca Baker-Jansen", db.employees().byId("emp-1")!!.fullName)
        assertEquals("emp-2", db.tags().byUid("04112233445566")!!.employeeId)
        // The pulled interval setting (10 minutes) is used by the local rules.
        attendance.registerScan("04A1B2C3D4E5F6")
        now = now.plusSeconds(7 * 60)
        assertEquals(ScanFeedback.Kind.IGNORED, attendance.registerScan("04A1B2C3D4E5F6").kind)
        // 12. Temporarily inactive employee is reactivated by scanning the assigned tag
        val fb = attendance.registerScan("04112233445566")
        assertEquals(ScanFeedback.Kind.CHECK_IN, fb.kind)
        assertEquals("ACTIVE", db.employees().byId("emp-2")!!.status)
    }

    @Test fun `14 15 verification is read-only`() = runBlocking {
        attendance.registerScan("04A1B2C3D4E5F6")
        val sessionsBefore = db.sessions().count()
        val opsBefore = ops().size
        val result = attendance.verify("04A1B2C3D4E5F6")
        assertTrue(result.found)
        assertEquals("Checked in at 08:00. No check-out recorded.", result.message)
        assertEquals(sessionsBefore, db.sessions().count())
        assertEquals(opsBefore, ops().size)
    }

    @Test fun `23 24 25 administrator self attendance`() = runBlocking {
        assertEquals(ScanFeedback.Kind.REJECTED, attendance.registerSelf(checkIn = false).kind)
        assertEquals(ScanFeedback.Kind.CHECK_IN, attendance.registerSelf(checkIn = true).kind)
        assertEquals(ScanFeedback.Kind.REJECTED, attendance.registerSelf(checkIn = true).kind)
        now = now.plusSeconds(60)
        assertEquals(ScanFeedback.Kind.IGNORED, attendance.registerSelf(checkIn = false).kind)
        now = now.plusSeconds(8 * 3600)
        assertEquals(ScanFeedback.Kind.CHECK_OUT, attendance.registerSelf(checkIn = false).kind)
        assertEquals(listOf("SELF_CHECK_IN", "SELF_CHECK_OUT"), ops().map { it.opType })
    }

    @Test fun `17 18 stale session is flagged locally with the exact note`() = runBlocking {
        attendance.registerScan("04A1B2C3D4E5F6")
        now = now.plusSeconds(17 * 3600)
        assertEquals(1, attendance.detectIncompleteLocally())
        val id = db.syncQueue().pending().first().sessionId!!
        assertEquals("INCOMPLETE", db.sessions().byId(id)!!.status)
        assertNull(db.sessions().byId(id)!!.checkOutAt)
        assertEquals("Clock-out was not recorded using the NFC system.", db.notes().forSession(id).single().body)
    }
}
