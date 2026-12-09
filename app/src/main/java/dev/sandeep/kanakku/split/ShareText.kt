package dev.sandeep.kanakku.split

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import dev.sandeep.kanakku.util.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Messages for sending a split to friends. */
object ShareText {
    private val DATE = DateTimeFormatter.ofPattern("d MMM")

    private fun who(name: String) = if (name == ME) "Me" else name

    /** The whole split: title, items, extras and each person's share. */
    fun split(
        title: String, date: LocalDate, items: List<SplitItem>, extras: List<SplitExtra>, total: Long, perPerson: Map<String, Long>,
    ): String = buildString {
        append(title.ifBlank { "Split" }).append(" · ").append(date.format(DATE)).append('\n')
        if (items.isNotEmpty() || extras.isNotEmpty()) {
            append('\n')
            items.forEach { i ->
                append(i.name).append(": ").append(Money.format(i.amountPaise))
                i.unitPaise?.let { u -> append(" (").append(Money.format(u)).append(" each)") }
                if (i.byQuantity && i.sharedBy.isNotEmpty())
                    append(" (").append(i.units.filterValues { it > 0 }.entries.joinToString(", ") { (p, q) -> "${who(p)} ×${SplitMath.trim(q)}" }).append(')')
                else if (i.sharedBy.isNotEmpty()) append(" (").append(i.sharedBy.joinToString(", ") { who(it) }).append(')')
                append('\n')
            }
            extras.forEach { e -> append(e.name).append(": ").append(Money.format(e.amountPaise)).append('\n') }
        }
        append("Total: ").append(Money.format(total)).append("\n\n")
        append("Each person's share:\n")
        perPerson.filter { it.value != 0L }.forEach { (name, paise) -> append(who(name)).append(": ").append(Money.format(paise)).append('\n') }
        append("\nWorked out with Kanakku")
    }

    /** A nudge to one person who hasn't paid yet. */
    fun reminder(name: String, title: String, date: LocalDate, paise: Long): String =
        "Hi $name, your share for $title on ${date.format(DATE)} is ${Money.format(paise)}."

    /** Opens WhatsApp (or WhatsApp Business) with [text]; falls back to the share sheet. */
    fun send(context: Context, text: String) {
        val base = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                context.startActivity(Intent(base).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        context.startActivity(Intent.createChooser(base, "Send the split").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
