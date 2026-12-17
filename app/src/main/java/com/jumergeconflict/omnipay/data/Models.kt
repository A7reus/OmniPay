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

@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey val id: String,
    val nameBn: String,
    val nameEn: String,
    val phone: String,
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

enum class AgentKind(val key: String, val label: String, val logoResource: String) {
    GROKBOT("grokbot", "GrokBot", "agent_grokbot"),
    OPENAI_DOTS("openai_dots", "OpenAI Dots", "agent_openai_dots");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
    }
}

enum class AgentPermission(val key: String, val bn: String, val en: String) {
    VIEW_BALANCE("view_balance", "ব্যালান্স দেখা", "View balance"),
    VIEW_TRANSACTIONS("view_transactions", "লেনদেন দেখা", "View transactions"),
    PREPARE_PAYMENTS("prepare_payments", "পেমেন্ট রেডি করা", "Prepare payments");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key?.lowercase() }
        val DEFAULT = setOf(VIEW_BALANCE, VIEW_TRANSACTIONS)
    }
}

/** Mocked link state: nothing is actually shared with any third party. */
@Entity(tableName = "agents")
data class AgentConnection(
    @PrimaryKey val agent: AgentKind,
    val connected: Boolean = false,
    val permissionKeys: String = "",
) {
    val permissions: Set<AgentPermission>
        get() = permissionKeys.split(",").mapNotNull { AgentPermission.fromKey(it) }.toSet()
}

/** An error a user can hear and read. [code] is what the LLM sees. */
data class AppError(val code: String, val bn: String, val en: String) {
    fun text(lang: Lang) = lang.pick(bn, en)
}
