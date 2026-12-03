package dev.sandeep.kanakku.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** A currency Kanakku can keep your accounts in. [indian] = 1,00,000 grouping; otherwise 100,000. */
data class Currency(val code: String, val symbol: String, val name: String, val indian: Boolean = false)

object Currencies {
    /** Rupees first, then the currencies Indians at home and abroad use most. */
    val all = listOf(
        Currency("INR", "₹", "Indian rupee", indian = true),
        Currency("USD", "$", "US dollar"),
        Currency("AED", "AED ", "UAE dirham"),
        Currency("SAR", "SAR ", "Saudi riyal"),
        Currency("QAR", "QAR ", "Qatari riyal"),
        Currency("OMR", "OMR ", "Omani rial"),
        Currency("KWD", "KWD ", "Kuwaiti dinar"),
        Currency("BHD", "BHD ", "Bahraini dinar"),
        Currency("GBP", "£", "British pound"),
        Currency("EUR", "€", "Euro"),
        Currency("CAD", "C$", "Canadian dollar"),
        Currency("AUD", "A$", "Australian dollar"),
        Currency("NZD", "NZ$", "New Zealand dollar"),
        Currency("SGD", "S$", "Singapore dollar"),
        Currency("MYR", "RM ", "Malaysian ringgit"),
        Currency("THB", "฿", "Thai baht"),
        Currency("JPY", "¥", "Japanese yen"),
        Currency("CHF", "CHF ", "Swiss franc"),
        Currency("HKD", "HK$", "Hong Kong dollar"),
        Currency("LKR", "LKR ", "Sri Lankan rupee"),
        Currency("NPR", "NPR ", "Nepalese rupee"),
        Currency("BDT", "৳", "Bangladeshi taka"),
    )
    val INR = all.first()
    fun of(code: String?): Currency = all.firstOrNull { it.code.equals(code, true) } ?: INR
    /** Any ISO code, even one not in [all], with the code as its symbol. */
    private val SPOKEN = listOf(
        Regex("""(?i)\b(us\s*dollars?|dollars?|bucks|usd)\b|\$""") to "USD",
        Regex("""(?i)\b(dirhams?|dirhamsu|aed)\b""") to "AED",
        Regex("""(?i)\b(qatari\s+riyals?|qar)\b""") to "QAR",
        Regex("""(?i)\b(omani\s+ri[ay]als?|omr)\b""") to "OMR",
        Regex("""(?i)\b(riyals?|sar)\b""") to "SAR",
        Regex("""(?i)\b(bahraini\s+dinars?|bhd)\b""") to "BHD",
        Regex("""(?i)\b(dinars?|kwd)\b""") to "KWD",
        Regex("""(?i)\b(euros?|eur)\b|€""") to "EUR",
        Regex("""(?i)\b(pounds?|quid|gbp)\b|£""") to "GBP",
        Regex("""(?i)\b(ringgit|myr)\b""") to "MYR",
        Regex("""(?i)\b(baht|thb)\b""") to "THB",
        Regex("""(?i)\b(yen|jpy)\b""") to "JPY",
        Regex("""(?i)\b(rupees?|rs\.?|inr)\b|₹""") to "INR",
    )

    /** The first currency named in an offline transcript ("lunch 20 dollars" → USD), or null. */
    fun spoken(text: String): String? = SPOKEN.firstOrNull { (r, _) -> r.containsMatchIn(text) }?.second

    fun any(code: String): Currency = all.firstOrNull { it.code.equals(code, true) } ?: Currency(code.uppercase(), code.uppercase() + " ", code.uppercase())
}

/**
 * An amount entered in another currency: what was paid ([minor], in that currency) and the rate into
 * your currency. Not stored; on save the note keeps "$20 at ₹93.08".
 */
data class Foreign(val code: String, val minor: Long?, val rate: Double?) {
    val converted: Long? get() = if (minor != null && rate != null) Rates.convert(minor, rate) else null
    fun noteText(): String? = if (minor == null || rate == null) null
        else "${Money.format(minor, cur = Currencies.any(code))} at ${Money.symbol}${Rates.text(rate)}"
}

/**
 * Exchange rates from open.er-api.com (free, no key; updated daily). Only the currency code is sent.
 * Rates are cached on the phone for 12 hours, and an older cached rate is used when offline.
 */
class Rates(private val dir: File) {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    data class Quote(val rate: Double, val asOfMillis: Long, val fresh: Boolean)

    /** How many [to] one [from] is worth, e.g. USD→INR ≈ 84. Null when there's no network and nothing cached. */
    fun quote(from: String, to: String, force: Boolean = false): Quote? {
        if (from.equals(to, true)) return Quote(1.0, System.currentTimeMillis(), true)
        val f = File(dir, "rates-${to.uppercase()}.json")
        val cached = if (f.exists()) runCatching { parse(f.readText(), from) }.getOrNull() else null
        val age = System.currentTimeMillis() - f.lastModified()
        if (!force && cached != null && age < 12 * 3600_000L) return cached
        val fetched = runCatching {
            val body = http.newCall(Request.Builder().url("https://open.er-api.com/v6/latest/${to.uppercase()}").build()).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                r.body.string()
            }
            parse(body, from)?.also { f.writeText(body) }
        }.getOrNull()
        return fetched ?: cached?.copy(fresh = false)
    }

    /** The file lists how much of each currency one [to] buys; invert for [from]. */
    private fun parse(body: String, from: String): Quote? {
        val o = json.parseToJsonElement(body).jsonObject
        if (o["result"]?.jsonPrimitive?.content != "success") return null
        val per = o["rates"]?.jsonObject?.get(from.uppercase())?.jsonPrimitive?.double ?: return null
        val at = (o["time_last_update_unix"]?.jsonPrimitive?.long ?: 0L) * 1000
        return Quote(1.0 / per, at, true)
    }

    companion object {
        /** Converts minor units of one currency into minor units of another. */
        fun convert(minor: Long, rate: Double): Long = Math.round(minor * rate)

        /** 93.08, or 0.0112 for small rates. */
        fun text(rate: Double): String =
            if (rate >= 1) "%.2f".format(java.util.Locale.ENGLISH, rate) else "%.4f".format(java.util.Locale.ENGLISH, rate)
    }
}
