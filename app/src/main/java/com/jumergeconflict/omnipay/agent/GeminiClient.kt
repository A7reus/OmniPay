package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.net.Backend
import com.jumergeconflict.omnipay.net.HttpError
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
import java.io.IOException

/** Gemini, through the OmniPay server, which holds the API key and picks the model. */
class GeminiClient(private val backend: Backend) : LlmClient {
    override suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray): LlmReply {
        if (!backend.configured) throw LlmException("No server is set")
        val body = buildJsonObject {
            put("system", system)
            put("contents", JsonArray(contents))
            put("tools", tools)
        }
        return try {
            // A sleeping server may not make it in time. Then it's better to answer simple commands offline than to stay silent.
            parse(backend.call("v1/assistant", body, if (backend.awake) 22_000 else 12_000))
        } catch (e: HttpError) {
            throw LlmException("The server said HTTP ${e.code}", e.code, e)
        } catch (e: IOException) {
            throw LlmException("Can't reach the server", cause = e)
        } catch (e: IllegalArgumentException) { // covers SerializationException
            throw LlmException("Unexpected reply", cause = e)
        }
    }

    companion object {
        fun parse(text: String) = parse(Json.parseToJsonElement(text).jsonObject)

        fun parse(json: JsonObject): LlmReply {
            val content = json["candidates"]?.jsonArray?.firstOrNull()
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
