package com.jumergeconflict.omnipay.agent

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Gemini generateContent over REST.
 * MVP ONLY: the API key ships inside the app. Production must call a backend that holds the key.
 */
class GeminiClient(private val apiKey: String, private val models: List<String>) : LlmClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    override suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray): LlmReply {
        if (apiKey.isBlank()) throw LlmException("GEMINI_API_KEY is missing from local.properties")
        val body = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            putJsonArray("contents") { contents.forEach { add(it) } }
            putJsonArray("tools") { addJsonObject { put("functionDeclarations", tools) } }
            putJsonObject("toolConfig") { putJsonObject("functionCallingConfig") { put("mode", "AUTO") } }
            putJsonObject("generationConfig") { putJsonObject("thinkingConfig") { put("thinkingLevel", "low") } }
        }.toString()

        var last = LlmException("No model configured")
        for (model in models) {
            try {
                return call(model, body)
            } catch (e: LlmException) {
                last = e
                Log.w("GeminiClient", "$model failed: ${e.message}", e.cause)
                // Only an overloaded, rate-limited or retired model is worth retrying on another one.
                if (e.code != 429 && e.code != 404 && (e.code ?: 0) < 500) throw e
            }
        }
        throw last
    }

    private suspend fun call(model: String, body: String): LlmReply = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) throw LlmException("Gemini HTTP ${response.code}: ${text.take(300)}", response.code)
                parse(text)
            }
        } catch (e: IOException) {
            throw LlmException("Can't reach Gemini", cause = e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) { // covers SerializationException
            throw LlmException("Unexpected Gemini response", cause = e)
        }
    }

    companion object {
        fun parse(text: String): LlmReply {
            val content = Json.parseToJsonElement(text).jsonObject["candidates"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")?.jsonObject
            val parts = content?.get("parts")?.jsonArray?.map { it.jsonObject }.orEmpty()
            if (content == null || parts.isEmpty()) throw LlmException("Gemini returned no content")
            return LlmReply(
                content = content,
                text = parts.filter { it["thought"]?.jsonPrimitive?.booleanOrNull != true }
                    .mapNotNull { it["text"]?.jsonPrimitive?.contentOrNull }.joinToString("").trim(),
                calls = parts.mapNotNull { it["functionCall"]?.jsonObject }.map {
                    FunctionCall(
                        id = it["id"]?.jsonPrimitive?.contentOrNull,
                        name = it.getValue("name").jsonPrimitive.content,
                        args = it["args"] as? JsonObject ?: JsonObject(emptyMap()),
                    )
                },
            )
        }
    }
}
