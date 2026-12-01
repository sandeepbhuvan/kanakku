package dev.sandeep.kanakku.sms

import dev.sandeep.kanakku.data.Banks
import dev.sandeep.kanakku.data.TxType
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month

/**
 * Reads Indian bank and UPI SMS on the phone, without AI.
 * Messages it can't read come back with [Parsed.ok] = false and may go to Gemini if the setting allows.
 */
object SmsParser {

    data class Parsed(
        val raw: String,
        val ok: Boolean,
        val skipped: Boolean = false,
        val amountPaise: Long? = null,
        val type: TxType = TxType.DEBIT,
        val payee: String = "",
        val last4: String? = null,
        val bank: String? = null,
        val date: LocalDate? = null,
        val time: LocalTime? = null,
        val ref: String? = null,
    ) {
        fun dedupeKey(): String? {
            amountPaise ?: return null
            return if (ref != null) "sms|ref|$ref|$amountPaise"
            else "sms|$type|$amountPaise|$date|$time|$last4"
        }
    }

    /** Splits a pasted or shared block into separate messages. */
    fun split(blob: String): List<String> {
        val text = blob.replace("\r\n", "\n").trim()
        if (text.isEmpty()) return emptyList()
        val chunks = text.split(Regex("""\n\s*\n""")).map { it.trim() }.filter { it.isNotEmpty() }
        if (chunks.size > 1) return chunks
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val txLines = lines.count { AMOUNT.containsMatchIn(it) && (DEBIT.containsMatchIn(it) || CREDIT.containsMatchIn(it)) }
        return if (txLines > 1) lines else chunks
    }

    fun parse(sms: String): Parsed {
        val text = sms.trim()
        val low = text.lowercase()
        if (SKIP.any { low.contains(it) }) return Parsed(text, ok = false, skipped = true)

        val debitAt = DEBIT.find(low)?.range?.first
        val creditAt = CREDIT.find(low)?.range?.first
        if (debitAt == null && creditAt == null) return Parsed(text, ok = false, skipped = !AMOUNT.containsMatchIn(text))
        val type = when {
            debitAt == null -> TxType.CREDIT
            creditAt == null -> TxType.DEBIT
            debitAt <= creditAt -> TxType.DEBIT
            else -> TxType.CREDIT
        }

        val amount = (AMOUNT.find(text)?.groupValues?.get(1) ?: BARE_AMOUNT.find(low)?.groupValues?.get(1))
            ?.replace(",", "")?.toBigDecimalOrNull()?.movePointRight(2)?.toLong()
            ?: return Parsed(text, ok = false)

        val (date, time) = findDateTime(text)
        return Parsed(
            raw = text,
            ok = true,
            amountPaise = amount,
            type = type,
            payee = findPayee(text, type),
            last4 = findLast4(text),
            bank = Banks.detect(low),
            date = date,
            time = time,
            ref = REF.find(text)?.groupValues?.get(1),
        )
    }

    // ------------------------------------------------------------------

    private val AMOUNT = Regex("""(?i)(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d{1,2})?)""")
    private val BARE_AMOUNT = Regex("""(?:debited|credited)\s+(?:by|with|for)?\s*([\d,]+(?:\.\d{1,2})?)""")
    private val DEBIT = Regex("""\b(debited|debit(?:ed)? for|spent|sent|paid|withdrawn|withdrawal|purchase|dr\.?)\b""")
    private val CREDIT = Regex("""\b(credited|received|deposited|refund(?:ed)?|reversed|cr\.?)\b""")
    private val REF = Regex("""(?i)(?:ref(?:\s*no)?\.?|upi(?:\s*ref)?(?:\s*no)?\.?|utr(?:\s*no)?\.?|txn\s*id)[\s:#-]*(\d{6,})""")

    private val SKIP = listOf(
        "otp", "one time password", "one-time password", "verification code", " is due", "due on", "due date",
        "will be debited", "requested money", "has requested", "collect request", "pre-approved", "preapproved",
        "mandate", "auto pay set", "autopay set", "failed", "declined", "unsuccessful", "minimum amount due", "min amt due",
    )

    private fun findLast4(text: String): String? {
        Regex("""(?i)(?:a/?c|acct|account|card|ac)\b[^\n\d]{0,20}?[x*]+\s*(\d{3,6})""").find(text)?.let { return it.groupValues[1].takeLast(4) }
        Regex("""(?i)[x*]{2,}(\d{3,6})\b""").find(text)?.let { return it.groupValues[1].takeLast(4) }
        Regex("""(?i)(?:card|ending)(?:\s+(?:no\.?|ending|with))*\s+(\d{4})\b""").find(text)?.let { return it.groupValues[1] }
        return null
    }

    private val PAYEE_END = """(?=\s+on\b|\s+ref|\s+upi|\s+txn|\s+avl|\s+avbl|\s+via|\s*[.;]\s|\s*\n|\s*\.?$|\s+not\s+you|\s+if\s+not)"""
    private val NAME = """([A-Za-z0-9&'@_\- ][A-Za-z0-9&'@._\- ]{1,40}?)"""

    private fun findPayee(text: String, type: TxType): String {
        val patterns = if (type == TxType.DEBIT) listOf(
            Regex("""(?i)\bto\s+vpa\s+([\w.\-]+@[\w]+)"""),
            Regex("""(?i)trf\s+to\s+$NAME$PAYEE_END"""),
            Regex("""(?i)UPI/P2[AM]/\d+/([^/\n]+)"""),
            Regex("""(?i)UPI-\d+-([A-Za-z0-9 .&]+?)(?=[.\n]|\s+avl|$)"""),
            Regex("""(?i);\s*$NAME\s+credited"""),
            Regex("""(?i)\bat\s+$NAME$PAYEE_END"""),
            Regex("""(?i)\bto\s+(?!your\b|a/c|ac\b)$NAME$PAYEE_END"""),
            Regex("""(?i)\binfo[:\s]+$NAME$PAYEE_END"""),
        ) else listOf(
            Regex("""(?i)transfer\s+from\s+$NAME$PAYEE_END"""),
            Regex("""(?i)\bfrom\s+(?!your\b|a/c|ac\b)(?:vpa\s+)?$NAME$PAYEE_END"""),
            Regex("""(?i)\bby\s+(?!neft|imps|rtgs|upi|cash)$NAME$PAYEE_END"""),
            Regex("""(?i)UPI/P2[AM]/\d+/([^/\n]+)"""),
            Regex("""(?i)\b(salary|refund|cashback|interest)\b"""),
        )
        for (p in patterns) {
            val v = p.find(text)?.groupValues?.get(1)?.trim()?.trim('.', '-', ' ')
            if (!v.isNullOrBlank() && !v.matches(Regex("""[\d\s]+"""))) return tidy(v)
        }
        return ""
    }

    private fun tidy(v: String): String {
        val s = v.replace(Regex("""\s+"""), " ").trim()
        // keep VPAs as they are; title-case shouty merchant names
        return if ('@' in s) s else s.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.titlecase() } }
    }

    private fun findDateTime(text: String): Pair<LocalDate?, LocalTime?> {
        var date: LocalDate? = null
        Regex("""(\d{4})-(\d{2})-(\d{2})""").find(text)?.let { m ->
            date = safe(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
        if (date == null) Regex("""(?i)\b(\d{1,2})[-/ ]?([A-Za-z]{3})[a-z]*[-/ ,]*'?(\d{2,4})\b""").find(text)?.let { m ->
            val mon = month(m.groupValues[2])
            if (mon != null) date = safe(year(m.groupValues[3]), mon, m.groupValues[1].toInt())
        }
        if (date == null) Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})\b""").find(text)?.let { m ->
            date = safe(year(m.groupValues[3]), m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }
        val time = Regex("""(?<![\d./-])(\d{1,2}):(\d{2})(?::\d{2})?(?:\s*(am|pm|AM|PM))?""").find(text)?.let { m ->
            var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            val ap = m.groupValues[3].lowercase()
            if (ap == "pm" && h < 12) h += 12
            if (ap == "am" && h == 12) h = 0
            if (h in 0..23 && mi in 0..59) LocalTime.of(h, mi) else null
        }
        return date to time
    }

    private fun year(s: String): Int = s.toInt().let { if (it < 100) 2000 + it else it }
    private fun month(s: String): Int? = Month.entries.firstOrNull { it.name.startsWith(s.uppercase()) }?.value
    private fun safe(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()
}
