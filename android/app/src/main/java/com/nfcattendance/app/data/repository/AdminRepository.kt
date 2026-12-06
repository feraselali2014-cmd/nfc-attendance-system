package com.nfcattendance.app.data.repository

import com.nfcattendance.app.data.remote.AuthStore
import com.nfcattendance.app.data.remote.SupabaseApi
import com.nfcattendance.core.TagUid
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Sign-in and administrator operations. Employee management changes need an
 * internet connection because they are validated and audited by the server;
 * the local copy is refreshed by a pull afterwards.
 */
class AdminRepository(
    private val api: SupabaseApi,
    private val store: AuthStore,
    private val sync: SyncRepository,
) {

    suspend fun signIn(email: String, password: String) {
        api.signIn(email, password)
        val me = api.whoAmI()
        val role = me.str("role")
        if (role == null) {
            store.signOut()
            throw IllegalStateException("This account has no role in the attendance system. Ask an administrator to grant the ADMIN or DEVICE role.")
        }
        store.role = role
        store.employeeId = me.str("employee_id")
        store.employeeName = me.str("employee_name")
        runCatching { sync.pull() }
    }

    suspend fun saveEmployee(id: String?, code: String, fullName: String, notes: String?): String {
        val result = api.rpc("admin_save_employee", buildJsonObject {
            if (id == null) put("p_id", JsonNull) else put("p_id", id)
            put("p_employee_code", code.trim())
            put("p_full_name", fullName.trim())
            put("p_notes", notes?.trim().orEmpty())
        }).jsonObject
        sync.pull()
        return result.reqStr("id")
    }

    suspend fun setStatus(id: String, status: String, reason: String?) {
        api.rpc("admin_set_employee_status", buildJsonObject {
            put("p_id", id); put("p_status", status); put("p_reason", reason.orEmpty())
        })
        sync.pull()
    }

    suspend fun assignTag(employeeId: String, rawUid: String) {
        val uid = TagUid.normalize(rawUid)
        require(TagUid.isValid(uid)) { "The scanned tag UID ($uid) is not valid." }
        api.rpc("admin_assign_tag", buildJsonObject {
            put("p_employee_id", employeeId); put("p_uid", uid); put("p_reason", "Assigned on the Android device")
        })
        sync.pull()
    }

    suspend fun unassignTag(employeeId: String) {
        api.rpc("admin_unassign_tag", buildJsonObject {
            put("p_employee_id", employeeId); put("p_reason", "Unassigned on the Android device")
        })
        sync.pull()
    }
}
