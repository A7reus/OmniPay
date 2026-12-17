package com.jumergeconflict.omnipay

import android.app.Application
import com.jumergeconflict.omnipay.agent.GeminiClient
import com.jumergeconflict.omnipay.agent.LlmException
import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.net.HttpError
import com.jumergeconflict.omnipay.security.Profile
import com.jumergeconflict.omnipay.security.Proof
import com.jumergeconflict.omnipay.security.ServerIdentity
import com.jumergeconflict.omnipay.security.Verdict
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BackendTest {
    private var installs = 0
    private var known = setOf<String>() // tokens the server accepts
    private var status = 200
    private var reply = "{}"
    private val requests = CopyOnWriteArrayList<String>()
    private val methods = CopyOnWriteArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newFixedThreadPool(4)
        createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            val token = x.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")
            requests += "${x.requestURI.path} $token $body"
            methods += x.requestMethod
            val (code, text) = when {
                x.requestURI.path == "/health" -> 200 to "{}"
                x.requestURI.path == "/v1/installs" -> { installs++; known = known + "token-$installs"; 201 to """{"token":"token-$installs"}""" }
                token !in known -> 401 to "{}"
                else -> status to reply
            }
            x.sendResponseHeaders(code, text.length.toLong()); x.responseBody.use { it.write(text.toByteArray()) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"
    private val store = testStore()
    private val backend = Backend(url, store, FakeSealer)

    @After fun stop() = server.stop(0)

    @Test fun `an install registers once, even when several calls start together`() = runBlocking {
        List(4) { async { backend.call("v1/accounts/1") } }.awaitAll()
        assertEquals(1, installs)
        Backend(url, store, FakeSealer).call("v1/accounts/1") // the app was restarted
        assertEquals(1, installs)
        val saved = store.data.first().asMap().values.single() as ByteArray
        assertFalse("the token must be encrypted", "token-1" in saved.decodeToString())
    }

    @Test fun `a forgotten install gets a new token and repeats the call`() = runBlocking {
        backend.call("v1/accounts/1")
        known = emptySet()
        backend.call("v1/accounts/1")
        assertEquals(2, installs)
        assertTrue(requests.last().startsWith("/v1/accounts/1 token-2"))
    }

    @Test fun `a server that always says 401 is not asked forever`() = runBlocking {
        status = 401
        assertEquals(401, assertThrows(HttpError::class.java) { runBlocking { backend.call("v1/accounts/1") } }.code)
        assertTrue(installs <= 2)
    }

    @Test fun `waking gets the token ready`() = runBlocking {
        assertFalse(backend.awake)
        backend.wake()
        assertTrue(backend.awake)
        assertEquals(1, installs)
        backend.wake()
        assertEquals(1, requests.count { it.startsWith("/health") })
    }

    @Test fun `the assistant sends the conversation and reads Gemini's reply`() = runBlocking {
        reply = """{"candidates":[{"content":{"role":"model","parts":[{"text":"hi"}]}}]}"""
        val said = Json.parseToJsonElement("""{"role":"user","parts":[{"text":"hello"}]}""").jsonObject
        assertEquals("hi", GeminiClient(backend).generate("sys", listOf(said), JsonArray(emptyList())).text)
        assertTrue(requests.last(), requests.last() == """/v1/assistant token-1 {"system":"sys","contents":[$said],"tools":[]}""")
    }

    @Test fun `the server's answers about who someone is`() = runBlocking {
        val people = ServerIdentity(backend)
        suspend fun pin() = people.verify("01711111111", Proof.Pin("73914"))
        reply = """{"name":"Rahim","nid_last4":"7890","face":true,"fingerprint":false}"""
        assertEquals(Verdict.Ok(Profile("Rahim", "7890", face = true, fingerprint = false)), pin())
        assertEquals("""/v1/verify token-1 {"phone":"01711111111","method":"pin","pin":"73914"}""", requests.last())
        people.changePin("73915"); assertEquals("PUT", methods.last())
        people.removeFace(); assertEquals("DELETE", methods.last())
        status = 403
        for ((text, verdict) in listOf(
            """{"reason":"wrong","left":2}""" to Verdict.Wrong(2), """{"reason":"wrong"}""" to Verdict.Wrong(), """{"reason":"locked","minutes":15}""" to Verdict.Locked(15),
            """{"reason":"face_off"}""" to Verdict.Off, """{"reason":"no_account"}""" to Verdict.NoAccount, """{"detail":{"reason":"verify_first"}}""" to Verdict.TooLate, "<html>" to Verdict.Unreachable,
        )) { reply = text; assertEquals(verdict, pin()) }
        status = 200; assertEquals("nonsense is never a yes", Verdict.Unreachable, pin())
        assertEquals(Verdict.Unreachable, ServerIdentity(testBackend("http://127.0.0.1:1")).verify("01711111111", Proof.Pin("73914")))
        assertEquals(null, ServerIdentity(testBackend("http://127.0.0.1:1")).exists("01711111111"))
    }

    @Test fun `trouble becomes an LlmException, so the app answers offline`() {
        fun fails(b: Backend) = assertThrows(LlmException::class.java) { runBlocking { GeminiClient(b).generate("s", emptyList(), JsonArray(emptyList())) } }
        status = 429
        assertEquals(429, fails(backend).code)
        status = 200; reply = "<html>"
        fails(backend)
        reply = "{}"
        fails(backend)
        fails(testBackend("http://127.0.0.1:1"))
        fails(testBackend(""))
    }
}
