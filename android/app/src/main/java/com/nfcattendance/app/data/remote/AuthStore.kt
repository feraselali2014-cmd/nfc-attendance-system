package com.nfcattendance.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nfcattendance.app.BuildConfig
import java.util.UUID

/**
 * Stores the backend configuration and the signed-in session.
 * Tokens are kept in EncryptedSharedPreferences (Android Keystore backed).
 * Only the public anon key is ever stored on the device - never the service-role key.
 */
class AuthStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "secure_auth", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        Log.e("AuthStore", "Encrypted storage unavailable; falling back to private storage", e)
        context.getSharedPreferences("auth_fallback", Context.MODE_PRIVATE)
    }

    var supabaseUrl: String
        get() = prefs.getString(KEY_URL, null) ?: BuildConfig.DEFAULT_SUPABASE_URL
        set(v) = prefs.edit().putString(KEY_URL, v.trim().trimEnd('/')).apply()

    var anonKey: String
        get() = prefs.getString(KEY_ANON, null) ?: BuildConfig.DEFAULT_SUPABASE_ANON_KEY
        set(v) = prefs.edit().putString(KEY_ANON, v.trim()).apply()

    /** HTTPS is required; plain HTTP is only accepted for a local development server. */
    val isConfigured: Boolean get() = (supabaseUrl.startsWith("https://") || supabaseUrl.startsWith("http://localhost") || supabaseUrl.startsWith("http://127.0.0.1")) && anonKey.isNotBlank()

    var accessToken: String?
        get() = prefs.getString(KEY_ACCESS, null)
        set(v) = prefs.edit().putString(KEY_ACCESS, v).apply()

    var refreshToken: String?
        get() = prefs.getString(KEY_REFRESH, null)
        set(v) = prefs.edit().putString(KEY_REFRESH, v).apply()

    var expiresAtMillis: Long
        get() = prefs.getLong(KEY_EXPIRES, 0L)
        set(v) = prefs.edit().putLong(KEY_EXPIRES, v).apply()

    var email: String?
        get() = prefs.getString(KEY_EMAIL, null)
        set(v) = prefs.edit().putString(KEY_EMAIL, v).apply()

    /** ADMIN or DEVICE, as returned by the whoami() function. */
    var role: String?
        get() = prefs.getString(KEY_ROLE, null)
        set(v) = prefs.edit().putString(KEY_ROLE, v).apply()

    var employeeId: String?
        get() = prefs.getString(KEY_EMPLOYEE, null)
        set(v) = prefs.edit().putString(KEY_EMPLOYEE, v).apply()

    var employeeName: String?
        get() = prefs.getString(KEY_EMPLOYEE_NAME, null)
        set(v) = prefs.edit().putString(KEY_EMPLOYEE_NAME, v).apply()

    val isSignedIn: Boolean get() = refreshToken != null && role != null
    val isAdmin: Boolean get() = role == "ADMIN"

    /** Stable random identifier of this installation, sent with every event. */
    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    val deviceInfo: String
        get() = "${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}); app ${BuildConfig.VERSION_NAME}"

    fun signOut() {
        prefs.edit()
            .remove(KEY_ACCESS).remove(KEY_REFRESH).remove(KEY_EXPIRES)
            .remove(KEY_ROLE).remove(KEY_EMPLOYEE).remove(KEY_EMPLOYEE_NAME)
            .apply()
    }

    private companion object {
        const val KEY_URL = "supabase_url"
        const val KEY_ANON = "supabase_anon_key"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES = "expires_at"
        const val KEY_EMAIL = "email"
        const val KEY_ROLE = "role"
        const val KEY_EMPLOYEE = "employee_id"
        const val KEY_EMPLOYEE_NAME = "employee_name"
        const val KEY_DEVICE_ID = "device_id"
    }
}
