package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Limit
import com.jumergeconflict.omnipay.data.Offer
import com.jumergeconflict.omnipay.data.Charity
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.StoreItem
import com.jumergeconflict.omnipay.data.Schedule
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.security.Draft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Inline cards in the chat. Always built from tool data, never from model text. */
sealed interface AssistantCard {
    data class Balance(val amount: Long) : AssistantCard
    data class Transactions(val items: List<Txn>) : AssistantCard
    data class Contacts(val items: List<Contact>) : AssistantCard
    data class Confirm(val draft: Draft) : AssistantCard
    data class Success(val txn: Txn, val newBalance: Long, val more: List<Txn> = emptyList(), val missed: List<String> = emptyList()) : AssistantCard
    /** Something a connected AI agent is waiting for. [text] is what the app says about it. */
    data class AgentAsk(val request: AgentRequest, val text: String) : AssistantCard
    data class Report(val action: PendingAction.Report) : AssistantCard
    /** A yes or no question about the account itself. */
    data class Ask(val action: PendingAction, val title: String, val text: String, val yes: String) : AssistantCard
    data class Agents(val items: List<AgentLink>) : AssistantCard
    data class Notices(val items: List<Notice>) : AssistantCard
    data class MoneyRequests(val items: List<MoneyRequest>) : AssistantCard
    data class Schedules(val items: List<Schedule>) : AssistantCard
    data class Limits(val items: List<Limit>) : AssistantCard
    data class Offers(val items: List<Offer>) : AssistantCard
    data class Store(val items: List<StoreItem>) : AssistantCard
    data class Purchases(val items: List<Order>) : AssistantCard
    data class Charities(val items: List<Charity>) : AssistantCard
    /** Agent shops, each with its distance in metres when the phone's location is known. */
    data class CashAgents(val items: List<Pair<com.jumergeconflict.omnipay.data.CashAgent, Double?>>) : AssistantCard
}

/**
 * [say] is the sentence to speak when the model isn't asked for one: offline, or for anything about moving money,
 * where the wording must come from code.
 */
data class ToolResult(
    val data: JsonObject = JsonObject(emptyMap()),
    val error: AppError? = null,
    val card: AssistantCard? = null,
    val say: String? = null,
    /** True when [say] must be spoken as is and the model's turn ends here. */
    val final: Boolean = false,
    /** True for simple requests where [say] already answers a short utterance, so a second model call is wasted time. */
    val quick: Boolean = false,
    /** It locked the app (locking, logging out, deleting the account): the only answer still spoken once the app is locked. */
    val locks: Boolean = false,
) {
    val ok get() = error == null

    fun toJson(): JsonObject = buildJsonObject {
        put("ok", ok)
        if (error == null) {
            put("data", data)
        } else {
            put("error", error.code)
            put("message_bn", error.bn)
            put("message_en", error.en)
            if (data.isNotEmpty()) put("data", data)
        }
    }
}

/** What a bare "yes" currently refers to. */
sealed interface PendingAction {
    data class Pay(val draftId: String) : PendingAction
    /** An AI agent's request. Yes still needs the owner's face or fingerprint. */
    data class ApproveAgent(val id: String) : PendingAction
    data class Report(val phone: String, val nameBn: String, val nameEn: String) : PendingAction
    /** Asking someone for money. Nothing moves, but it reaches another person, so it is read back first. */
    data class AskMoney(val phone: String, val nameBn: String, val nameEn: String, val amount: Long, val note: String?) : PendingAction
    /** "Pay it now?" about someone's request for money. Yes makes a payment draft, which is read back and confirmed like any other. */
    data class PayRequest(val id: String) : PendingAction
    /** Setting up a repeating payment. Nothing moves until each one is due and confirmed, but it is read back first. */
    data class CreateSchedule(val phone: String, val nameBn: String, val nameEn: String, val amount: Long, val note: String?, val monthly: Boolean, val day: Int) : PendingAction
    /** "Pay it now?" about a repeating payment that is due. Yes makes a payment draft, read back and confirmed like any other. */
    data class PaySchedule(val id: String) : PendingAction
    data object DeleteAccount : PendingAction
    data object ResetDemo : PendingAction
    /** Turning the voice off by voice is asked about first: misheard, it would silence the app for someone who can't see it. */
    data object VoiceOff : PendingAction
}

class PendingActions {
    val current = MutableStateFlow<PendingAction?>(null)

    fun clear(action: PendingAction) { current.compareAndSet(action, null) }
}

/** Facts about the current user turn that tools may need for safety checks. */
class TurnContext(val userSaidYes: Boolean) {
    /** Drafts whose question (or second question) was only asked in this turn, so this turn's yes can't answer it. */
    val draftsAskedThisTurn = mutableSetOf<String>()
}
