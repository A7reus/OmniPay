package com.jumergeconflict.omnipay.agent

import com.jumergeconflict.omnipay.BuildConfig
import com.jumergeconflict.omnipay.data.AgentAsk
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang

/** How an AI agent's request is put to the user. Written by code from the server's data, never by a model. */
object AgentRequests {
    /** What an AI app needs to connect: OmniPay's MCP server. See docs/agents.md. */
    val MCP_URL get() = BuildConfig.BACKEND_URL.trimEnd('/') + "/mcp"

    fun title(r: AgentRequest, lang: Lang) = when (r.kind) {
        AgentAsk.LINK -> lang.pick("${r.agent} কানেক্ট করতে চায়", "${r.agent} wants to connect")
        AgentAsk.SEND -> lang.pick("${r.agent} টাকা পাঠাতে চায়", "${r.agent} asks to send money")
        AgentAsk.RECHARGE -> lang.pick("${r.agent} রিচার্জ করতে চায়", "${r.agent} asks to recharge")
    }

    /**
     * [name] is what the user's own contacts call the receiver, if anything. The risk warning comes first, so it is heard first.
     * Whatever the AI app wrote (what it calls the receiver, its note) is said as its words, never in OmniPay's own: it could call a
     * stranger "আম্মু".
     */
    fun describe(r: AgentRequest, lang: Lang, name: String?): String {
        val money = r.amount?.let { BanglaFormat.money(it, lang) }.orEmpty()
        val number = BanglaFormat.digits(r.receiver.orEmpty(), lang)
        val theirs = r.receiverName?.trim()?.takeIf { it.isNotEmpty() && name == null }
        val who = when {
            name != null -> lang.pick("$name, নম্বর $number", "$name, number $number")
            theirs != null -> lang.pick("$number, যা আপনার কন্টাক্টে নেই। ${r.agent} এই নম্বরকে বলছে \"$theirs\"", "$number, which isn't in your contacts. ${r.agent} calls this number \"$theirs\"")
            else -> lang.pick("$number, যা আপনার কন্টাক্টে নেই", "$number, which isn't in your contacts")
        }
        val note = r.note?.takeIf { it.isNotBlank() }?.let { lang.pick(" ${r.agent}-এর লেখা নোট: \"$it\"।", " ${r.agent}'s note: \"$it\".") }.orEmpty()
        val warning = r.risk(lang).takeIf { it.isNotBlank() }?.let { "$it " }.orEmpty()
        val how = if (r.strong) lang.pick("ফিঙ্গারপ্রিন্ট", "your fingerprint") else lang.pick("মুখ বা ফিঙ্গারপ্রিন্ট", "your face or fingerprint")
        return when (r.kind) {
            AgentAsk.LINK -> {
                val code = r.code?.let { BanglaFormat.digits(it, lang).toList().joinToString(" ") }
                val scopes = r.scopes.joinToString(", ") { lang.pick(it.bn, it.en) }
                lang.pick(
                    "${r.agent} আপনার OmniPay অ্যাকাউন্টের সাথে কানেক্ট করতে চায়। যা চাইছে: $scopes। টাকা পাঠানোর প্রতিটা অনুরোধে আপনার অনুমতি লাগবে।" +
                        (code?.let { " ওর পেজে কোড $it দেখাচ্ছে কি না মিলিয়ে নিন।" } ?: "") + " অনুমতি দেবেন? দিলে মুখ বা ফিঙ্গারপ্রিন্ট লাগবে।",
                    "${r.agent} wants to connect to your OmniPay account. It asks to: $scopes. Every payment it asks for will still need your approval." +
                        (code?.let { " Check that its page shows the code $it." } ?: "") + " Allow it? You'll need your face or fingerprint.",
                )
            }
            AgentAsk.SEND -> warning + lang.pick("${r.agent} $money পাঠাতে চায়, প্রাপক $who।$note অনুমতি দেবেন? দিলে $how লাগবে।", "${r.agent} asks to send $money to $who.$note Approve it? You'll need $how.")
            AgentAsk.RECHARGE -> warning + lang.pick("${r.agent} চায় $number নম্বরে $money রিচার্জ করতে। অনুমতি দেবেন? দিলে $how লাগবে।", "${r.agent} asks to recharge $number with $money. Approve it? You'll need $how.")
        }
    }

    fun connectSteps(lang: Lang) = lang.pick(
        "Claude বা অন্য AI অ্যাপে একটা কাস্টম কানেক্টর বা MCP সার্ভার যোগ করুন, ঠিকানা: $MCP_URL। তারপর সেখানে আপনার OmniPay মোবাইল নম্বর দিন, আর এই অ্যাপে মুখ বা ফিঙ্গারপ্রিন্ট দিয়ে অনুমতি দিন।",
        "In Claude or another AI app, add a custom connector (an MCP server) with the address $MCP_URL. Then enter your OmniPay mobile number there, and approve in this app with your face or fingerprint.",
    )
}
