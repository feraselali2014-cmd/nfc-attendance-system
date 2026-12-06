package com.nfcattendance.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server could not be reached (no internet, timeout, DNS). Safe to retry later. */
class NetworkException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** The server answered with an error. [isRetryable] is true for 5xx and 429 responses. */
class ApiException(val httpStatus: Int, val code: String?, override val message: String) : Exception(message) {
    val isRetryable: Boolean get() = httpStatus >= 500 || httpStatus == 429 || httpStatus == 408
    val isAuthError: Boolean get() = httpStatus == 401 || code == "PGRST301" || code == "PGRST303"
}

/**
 * Minimal Supabase client using the public REST endpoints:
 *  - GoTrue  (/auth/v1)  for email + password sign-in and token refresh
 *  - PostgREST (/rest/v1) for table reads (RLS applies) and RPC calls
 */
class SupabaseApi(
    private val store: AuthStore,
    private val http: OkHttpClient = defaultClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshMutex = Mutex()
    private val jsonType = "application/json".toMediaType()

    suspend fun signIn(email: String, password: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("email", email.trim()); put("password", password) }
        val res = execute(
            Request.Builder()
                .url("${store.supabaseUrl}/auth/v1/token?grant_type=password")
                .header("apikey", store.anonKey)
                .post(body.toString().toRequestBody(jsonType))
                .build(),
        )
        saveTokens(res.jsonObject)
        store.email = email.trim()
    }

    suspend fun whoAmI(): JsonObject = rpc("whoami", buildJsonObject { }).jsonObject

    suspend fun rpc(function: String, params: JsonObject): JsonElement = authorized { token ->
        Request.Builder()
            .url("${store.supabaseUrl}/rest/v1/rpc/$function")
            .header("apikey", store.anonKey)
            .header("Authorization", "Bearer $token")
            .post(params.toString().toRequestBody(jsonType))
            .build()
    }

    /** GET /rest/v1/{table}?{query}. Example query: mapOf("select" to "*", "updated_at" to "gte.2026-01-01T00:00:00Z"). */
    suspend fun select(table: String, query: List<Pair<String, String>>): JsonArray = authorized { token ->
        val url = "${store.supabaseUrl}/rest/v1/$table".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        Request.Builder()
            .url(url)
            .header("apikey", store.anonKey)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
    } as JsonArray

    private suspend fun authorized(build: (String) -> Request): JsonElement = withContext(Dispatchers.IO) {
        val token = validAccessToken()
        try {
            execute(build(token))
        } catch (e: ApiException) {
            if (!e.isAuthError) throw e
            execute(build(refresh()))
        }
    }

    private suspend fun validAccessToken(): String {
        val token = store.accessToken
        if (token != null && System.currentTimeMillis() < store.expiresAtMillis - 60_000) return token
        return refresh()
    }

    private suspend fun refresh(): String = refreshMutex.withLock {
        val current = store.accessToken
        if (current != null && System.currentTimeMillis() < store.expiresAtMillis - 60_000) return current
        val refreshToken = store.refreshToken ?: throw ApiException(401, "NO_SESSION", "You are signed out. Please sign in again.")
        val body = buildJsonObject { put("refresh_token", refreshToken) }
        val res = execute(
            Request.Builder()
                .url("${store.supabaseUrl}/auth/v1/token?grant_type=refresh_token")
                .header("apikey", store.anonKey)
                .post(body.toString().toRequestBody(jsonType))
                .build(),
        )
        saveTokens(res.jsonObject)
        store.accessToken!!
    }

    private fun saveTokens(obj: JsonObject) {
        store.accessToken = obj["access_token"]?.jsonPrimitive?.content
        store.refreshToken = obj["refresh_token"]?.jsonPrimitive?.content
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600
        store.expiresAtMillis = System.currentTimeMillis() + expiresIn * 1000
    }

    private fun execute(request: Request): JsonElement {
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw NetworkException("The server could not be reached. Check the internet connection.", e)
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val parsed = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                val message = parsed?.get("message")?.jsonPrimitive?.content
                    ?: parsed?.get("error_description")?.jsonPrimitive?.content
                    ?: parsed?.get("msg")?.jsonPrimitive?.content
                    ?: "The server returned HTTP ${it.code}."
                val code = parsed?.get("code")?.jsonPrimitive?.content ?: parsed?.get("error_code")?.jsonPrimitive?.content
                throw ApiException(it.code, code, message)
            }
            return if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text)
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
