package com.jumergeconflict.omnipay.util

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * omnipay://pay?to=<11-digit number>&name=<url-encoded name>&amount=<optional taka>&ref=<optional order:id>
 * [ref] is a shop's order (a web checkout, see backend/vigil/store.py): paying it is a purchase of exactly that order.
 */
data class QrPayload(val to: String, val name: String, val amount: Long? = null, val ref: String? = null) {
    /** The order this pays, if any. */
    val orderId: String? get() = ref?.removePrefix("order:")?.takeIf { ref.startsWith("order:") && ORDER_ID.matches(it) }


    fun encode(): String = buildString {
        append("omnipay://pay?to=").append(to)
        append("&name=").append(URLEncoder.encode(name, "UTF-8").replace("+", "%20"))
        amount?.let { append("&amount=").append(it.toBigDecimal().movePointLeft(2).stripTrailingZeros().toPlainString()) }
        ref?.let { append("&ref=").append(URLEncoder.encode(it, "UTF-8")) }
    }

    companion object {
        private val ORDER_ID = Regex("[0-9A-Za-z-]{1,40}")

        /** Returns null for anything that isn't a well-formed OmniPay payment code. */
        fun parse(raw: String): QrPayload? = runCatching {
            val uri = URI(raw.trim())
            if (!uri.scheme.equals("omnipay", true) || !uri.host.equals("pay", true)) return null
            val params = uri.rawQuery.orEmpty().split("&").filter { "=" in it }.associate {
                it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
            val to = PhoneNumber.normalize(params["to"].orEmpty()) ?: return null
            val amountText = params["amount"]?.takeIf { it.isNotBlank() }
            val amount = amountText?.let { BanglaFormat.parseAmount(it) ?: return null }
            QrPayload(to, params["name"]?.trim()?.take(60)?.ifBlank { null } ?: to, amount, params["ref"]?.trim()?.take(60)?.ifBlank { null })
        }.getOrNull()
    }
}
