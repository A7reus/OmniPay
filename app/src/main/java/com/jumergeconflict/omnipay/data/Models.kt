package com.jumergeconflict.omnipay.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.jumergeconflict.omnipay.util.Lang

/** The single demo account. Balance is in poisha. */
@Entity(tableName = "account")
data class Account(
    @PrimaryKey val id: Int = 1,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val balance: Long,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

/**
 * Someone to pay or recharge. From the phone's contacts ([fromPhone]), or, for the demo account, from the server.
 * Money can only be sent to an OmniPay account; [onOmniPay] is null until the server has said. Any number can be recharged.
 */
@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey val id: String,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val onOmniPay: Boolean? = null,
    val fromPhone: Boolean = false,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

enum class TxnType(val key: String, val bn: String, val en: String) {
    SENT("sent", "টাকা পাঠানো", "Sent"),
    RECEIVED("received", "টাকা পেয়েছেন", "Received"),
    RECHARGE("recharge", "মোবাইল রিচার্জ", "Recharge"),
    PAYMENT("payment", "পেমেন্ট", "Payment");

    val isCredit get() = this == RECEIVED

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
    }
}

enum class TxnStatus(val bn: String, val en: String) { SUCCESS("সফল", "Successful"), FAILED("ব্যর্থ", "Failed") }

@Entity(tableName = "transactions")
data class Txn(
    @PrimaryKey val id: String,
    val type: TxnType,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
    val amount: Long,
    val timestamp: Long,
    val status: TxnStatus = TxnStatus.SUCCESS,
    val note: String? = null,
) {
    fun name(lang: Lang) = lang.pick(nameBn, nameEn)
}

@Entity(tableName = "notifications")
data class Notice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val titleBn: String,
    val titleEn: String,
    val bodyBn: String,
    val bodyEn: String,
    val timestamp: Long,
    val read: Boolean = false,
)

/** What a connected AI agent may do. The user picks them when approving the connection. */
enum class AgentScope(val key: String, val bn: String, val en: String) {
    BALANCE("balance", "ব্যালান্স দেখা", "See your balance"),
    HISTORY("history", "লেনদেন দেখা", "See your transactions"),
    PAYMENTS("payments", "টাকা পাঠানো আর রিচার্জের অনুরোধ", "Ask to send money and recharge");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        fun parse(keys: String) = keys.split(",").mapNotNull { fromKey(it) }.toSet()
    }
}

/** An AI agent (Claude, ChatGPT, …) the user connected through OmniPay's MCP server. See docs/agents.md. */
@Entity(tableName = "agents")
data class AgentLink(
    @PrimaryKey val id: String,
    val name: String,
    val scopeKeys: String,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
) {
    val scopes get() = AgentScope.parse(scopeKeys)
}

enum class AgentAsk { LINK, SEND, RECHARGE }

/**
 * Something an agent asked for that waits for the user: connecting ([AgentAsk.LINK]), or a payment. Nothing happens until the user
 * says yes and proves who they are with their face or fingerprint; the server checks both.
 */
@Entity(tableName = "agent_requests")
data class AgentRequest(
    @PrimaryKey val id: String,
    val kind: AgentAsk,
    val agent: String,
    val createdAt: Long,
    val expiresAt: Long,
    /** Shown on the agent's sign-in page too, so the user can tell it is their own request. */
    val code: String? = null,
    val scopeKeys: String = "",
    val amount: Long? = null,
    val receiver: String? = null,
    val note: String? = null,
    val receiverName: String? = null,
    /** A face isn't enough for this amount. */
    val strong: Boolean = false,
    val riskLevel: String? = null,
    val riskBn: String = "",
    val riskEn: String = "",
) {
    val scopes get() = AgentScope.parse(scopeKeys)
    fun risk(lang: Lang) = lang.pick(riskBn, riskEn)
}

/** An error a user can hear and read. [code] is what the LLM sees. */
data class AppError(val code: String, val bn: String, val en: String) {
    fun text(lang: Lang) = lang.pick(bn, en)
}
