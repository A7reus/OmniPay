package com.jumergeconflict.omnipay.agent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

data class FunctionCall(val id: String?, val name: String, val args: JsonObject)

/** [content] is the model's raw turn. It must go back into the history unchanged, because it carries thought signatures. */
data class LlmReply(val content: JsonObject, val text: String, val calls: List<FunctionCall>)

class LlmException(message: String, val code: Int? = null, cause: Throwable? = null) : Exception(message, cause)

interface LlmClient {
    /** Throws [LlmException] when the model can't be reached or refuses the request. */
    suspend fun generate(system: String, contents: List<JsonObject>, tools: JsonArray): LlmReply
}
