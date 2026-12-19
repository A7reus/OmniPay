package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.repo.SettingsRepo
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.security.Errors
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** [locks]: the reply is to locking the app (or logging out), so it is spoken even though the app is now locked. Nothing else is. */
data class AgentReply(val text: String, val expectsReply: Boolean = false, val locks: Boolean = false)

/** One user utterance in, one spoken reply out, with tool calls (and their cards) in between. */
class AgentOrchestrator(
    private val llm: LlmClient,
    private val tools: ToolExecutor,
    private val settings: SettingsRepo,
    private val ui: UiController,
    private val pending: PendingActions,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val history = mutableListOf<JsonObject>()
    private val lock = Mutex()
    private val lang get() = settings.current.language

    fun reset() {
        history.clear()
        pending.current.value = null
    }

    suspend fun handle(utterance: String, onCard: (AssistantCard) -> Unit): AgentReply = lock.withLock {
        answerPending(utterance, onCard)?.let { return it }

        val turn = TurnContext(userSaidYes = Affirmation.isYes(utterance))
        val contents = mutableListOf(textTurn("user", utterance))
        var lastSay: String? = null
        var toolsRan = false
        var locks = false
        var answer: String? = null

        try {
            for (round in 1..MAX_ROUNDS) {
                val system = SystemPrompt.build(lang, ui.currentScreen.value, ui.scannedQr.value, settings.current.accessibilityMode, clock())
                val reply = withTimeoutOrNull(LLM_TIMEOUT_MS) { llm.generate(system, history + contents, ToolDeclarations.all) }
                    ?: throw LlmException("Timed out")
                contents += reply.content
                if (reply.calls.isEmpty()) {
                    answer = reply.text.ifBlank { null }
                    break
                }
                var final: String? = null
                val quick = reply.calls.size == 1 && utterance.trim().split(Regex("\\s+")).size <= QUICK_WORDS
                val responses = reply.calls.map { call ->
                    val result = tools.execute(call.name, call.args, turn)
                    toolsRan = true
                    locks = locks || result.locks
                    result.card?.let(onCard)
                    result.say?.let { lastSay = it }
                    if (result.final || (quick && result.quick)) final = result.say
                    functionResponse(call, result)
                }
                contents += buildJsonObject { put("role", "user"); put("parts", JsonArray(responses)) }
                // Anything about moving money or granting access is worded by code, not by the model.
                // Simple one-step requests end here too, which halves the wait.
                if (final != null) {
                    answer = final
                    contents += textTurn("model", final)
                    break
                }
            }
        } catch (e: LlmException) {
            if (!toolsRan) return offline(utterance, onCard)
            // The tools already did their work: speak their own summary, or ask for a retry if there is none.
            answer = lastSay ?: lang.pick("AI সার্ভারে একটু সমস্যা হচ্ছে। আরেকবার বলুন।", "The AI server had a problem. Please say that again.")
        }

        val text = answer ?: lastSay ?: lang.pick("বুঝতে পারিনি, আবার বলুন।", "I didn't get that. Please say it again.")
        if (contents.last()["role"] != JsonPrimitive("model")) contents += textTurn("model", text)
        remember(contents)
        AgentReply(text, expectsReply = pending.current.value != null || text.trimEnd().endsWith("?"), locks = locks)
    }

    /** The Confirm / Cancel buttons and a bare spoken yes / no end up in the same place. */
    suspend fun resolve(action: PendingAction, yes: Boolean, onCard: (AssistantCard) -> Unit): AgentReply = lock.withLock {
        resolveLocked(action, yes, lang.pick(if (yes) "হ্যাঁ" else "না", if (yes) "Yes" else "No"), onCard)
    }

    /**
     * Something the app raises by itself, such as an AI app's request: shown and spoken like a tool's answer, in code's own
     * words. The model never sees it, and the yes or no is answered by [answerPending] before the model is asked anything.
     */
    suspend fun present(onCard: (AssistantCard) -> Unit, block: suspend () -> ToolResult): AgentReply = lock.withLock {
        val result = block()
        result.card?.let(onCard)
        AgentReply(result.say.orEmpty(), expectsReply = pending.current.value != null)
    }

    private suspend fun answerPending(utterance: String, onCard: (AssistantCard) -> Unit): AgentReply? {
        val action = pending.current.value ?: return null
        return when {
            Affirmation.isYes(utterance) -> resolveLocked(action, true, utterance, onCard)
            Affirmation.isNo(utterance) -> resolveLocked(action, false, utterance, onCard)
            else -> {
                // The user moved on, so a later bare "yes" no longer means this action. Nor can the model confirm it afterwards: a yes may
                // only answer OmniPay's own read-back (see confirm_transaction), so the model drafts it again and the app reads it back again.
                pending.clear(action)
                null
            }
        }
    }

    private suspend fun resolveLocked(action: PendingAction, yes: Boolean, userText: String, onCard: (AssistantCard) -> Unit): AgentReply {
        val result = when (action) {
            is PendingAction.Pay -> if (yes) tools.confirmPayment(action.draftId, userSaidYes = true) else tools.cancelPayment(action.draftId)
            is PendingAction.ApproveAgent -> if (yes) tools.approveAgent(action.id) else tools.declineAgent(action.id)
            is PendingAction.Report -> if (yes) tools.sendReport(action) else tools.cancelReport(action)
            PendingAction.DeleteAccount -> if (yes) tools.deleteAccount() else tools.leaveAsIs(action)
            PendingAction.ResetDemo -> if (yes) tools.resetDemo() else tools.leaveAsIs(action)
            PendingAction.VoiceOff -> if (yes) tools.setVoice(false) else tools.leaveAsIs(action)
            is PendingAction.AskMoney -> if (yes) tools.sendAsk(action) else tools.dropAsk(action)
            is PendingAction.PayRequest -> tools.answerPayRequest(action.id, yes)
            is PendingAction.CreateSchedule -> tools.everyday.answerSchedule(action, yes)
            is PendingAction.PaySchedule -> tools.everyday.answerDue(action.id, yes)
        }
        result.card?.let(onCard)
        val text = result.say.orEmpty()
        remember(listOf(textTurn("user", userText), textTurn("model", text)))
        // A risky payment asks once more, and paying a request reads the payment back: keep listening.
        return AgentReply(text, expectsReply = result.error == Errors.RISK_SECOND_YES || pending.current.value != null, locks = result.locks)
    }

    private suspend fun offline(utterance: String, onCard: (AssistantCard) -> Unit): AgentReply {
        val command = KeywordFallback.match(utterance)
        if (command != null) {
            val result = tools.execute(command.tool, command.args, TurnContext(userSaidYes = false))
            result.card?.let(onCard)
            return AgentReply(result.say.orEmpty(), expectsReply = pending.current.value != null, locks = result.locks)
        }
        return AgentReply(
            lang.pick(
                "এখন AI সার্ভারে কানেক্ট করতে পারছি না। তবে ব্যালান্স, লেনদেন দেখা বা স্ক্রিন খোলার কথা বলতে পারেন।",
                "I can't reach the AI server right now. You can still ask for your balance or transactions, or to open a screen.",
            ),
        )
    }

    private fun remember(contents: List<JsonObject>) {
        history += contents
        // Keep the last turns, cutting only where a real user message starts so call/response pairs stay whole.
        val starts = history.indices.filter { i ->
            history[i]["role"] == JsonPrimitive("user") && "text" in history[i].getValue("parts").jsonArray.first().jsonObject
        }
        if (starts.size > MAX_TURNS) repeat(starts[starts.size - MAX_TURNS]) { history.removeAt(0) }
    }

    private fun textTurn(role: String, text: String) = buildJsonObject {
        put("role", role)
        putJsonArray("parts") { addJsonObject { put("text", text) } }
    }

    private fun functionResponse(call: FunctionCall, result: ToolResult) = buildJsonObject {
        putJsonObject("functionResponse") {
            call.id?.let { put("id", it) }
            put("name", call.name)
            put("response", result.toJson())
        }
    }

    private companion object {
        const val MAX_ROUNDS = 5
        const val MAX_TURNS = 10
        const val QUICK_WORDS = 6
        const val LLM_TIMEOUT_MS = 25_000L
    }
}
