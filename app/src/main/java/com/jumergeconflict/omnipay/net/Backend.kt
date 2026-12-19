package com.jumergeconflict.omnipay.net

import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.edit
import com.jumergeconflict.omnipay.security.Sealer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit

/** [body] is the server's explanation, when it sent one. */
class HttpError(val code: Int, val body: JsonObject? = null) : IOException("HTTP $code") {
    val reason: String? get() = ((body?.get("reason") ?: detail?.get("reason")) as? JsonPrimitive)?.contentOrNull
    /** What came with the reason, such as how much may be borrowed. */
    val detail: JsonObject? get() = body?.get("detail") as? JsonObject ?: body?.takeIf { "reason" in it }
}

/**
 * The OmniPay server (see /backend). The app carries no keys: each install asks for its own random token
 * the first time, and keeps it encrypted. Calls throw [IOException] for network trouble and [IllegalArgumentException] for odd JSON.
 */
class Backend(private val baseUrl: String, private val store: DataStore<Preferences>, private val sealer: Sealer) {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    @Volatile private var token: String? = null
    @Volatile private var lastAnswer = 0L
    private val _loggedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The server wants to see the owner again before it opens the account. */
    val loggedOut = _loggedOut.asSharedFlow()

    val configured get() = baseUrl.isNotBlank()

    /** Free hosts sleep after 15 quiet minutes and then need about half a minute. */
    val awake get() = lastAnswer != 0L && SystemClock.elapsedRealtime() - lastAnswer < 14 * 60_000

    /** Called when the app comes to the front, so the server is up, and the token is ready, by the first question. */
    suspend fun wake() {
        if (!configured || (awake && token != null)) return
        try {
            send("health", null, null, 90_000, "GET")
            currentToken(10_000)
        } catch (e: IOException) {
            Log.w(TAG, "The server didn't wake up: ${e.message}")
        } catch (_: IllegalArgumentException) {
            Log.w(TAG, "Unexpected reply from the server")
        }
    }

    suspend fun call(path: String, body: JsonObject? = null, timeoutMs: Long = 4_000, method: String = if (body == null) "GET" else "POST"): JsonObject {
        val mine = currentToken(timeoutMs)
        return try {
            send(path, body, mine, timeoutMs, method)
        } catch (e: HttpError) {
            if (e.reason == "log_in") _loggedOut.tryEmit(Unit)
            if (e.code != 401) throw e
            // The server no longer knows this install, for example after its database was reset.
            lock.withLock { if (token == mine) { token = null; store.edit { it -= TOKEN } } }
            send(path, body, currentToken(timeoutMs), timeoutMs, method)
        }
    }

    private suspend fun currentToken(timeoutMs: Long): String = token ?: lock.withLock {
        token ?: (saved() ?: register(timeoutMs)).also { token = it }
    }

    private suspend fun saved(): String? = store.data.first()[TOKEN]?.let {
        try { sealer.open(it).decodeToString() } catch (_: GeneralSecurityException) { null }
    }

    private suspend fun register(timeoutMs: Long): String {
        val new = requireNotNull(send("v1/installs", JsonObject(emptyMap()), null, timeoutMs, "POST")["token"]) { "No token" }.jsonPrimitive.content
        try {
            store.edit { it[TOKEN] = sealer.seal(new.encodeToByteArray()) }
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "Can't save the token, so it is used until the app closes", e)
        }
        return new
    }

    private suspend fun send(path: String, body: JsonObject?, bearer: String?, timeoutMs: Long, method: String): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}/$path").apply {
            bearer?.let { header("Authorization", "Bearer $it") }
            method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
        }.build()
        val call = http.newCall(request).apply { timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS) }
        call.execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw HttpError(r.code, runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull())
            Json.parseToJsonElement(text).jsonObject.also { lastAnswer = SystemClock.elapsedRealtime() }
        }
    }

    private companion object {
        const val TAG = "Backend"
        val TOKEN = byteArrayPreferencesKey("install_token")
    }
}
