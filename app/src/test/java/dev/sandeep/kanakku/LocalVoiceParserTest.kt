package dev.sandeep.kanakku

import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.voice.LocalVoiceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class LocalVoiceParserTest {
    // Tuesday 1 December 2026, 10:30
    private val now = LocalDateTime.of(2026, 12, 1, 10, 30)
    private val today = now.toLocalDate()
    private val cats = listOf("Food", "Groceries", "Transport", "Fuel", "Shopping", "Bills & Utilities", "Rent", "Health",
        "Entertainment", "Travel", "Education", "Income", "Others")
    private val accounts = listOf(
        LocalVoiceParser.AccountAlias(1, listOf("cash")),
        LocalVoiceParser.AccountAlias(2, listOf("hdfc credit card", "credit card")),
        LocalVoiceParser.AccountAlias(3, listOf("federal", "gpay")),
    )

    private fun p(s: String) = LocalVoiceParser.parse(s, now, cats, accounts)

    @Test fun manglishYesterdayEvening() {
        val r = p("auto 80 innale vaikittu 6 manikku")
        assertEquals(8000L, r.amountPaise)
        assertEquals(today.minusDays(1), r.date)
        assertEquals(LocalTime.of(18, 0), r.time)
        assertEquals("Transport", r.category)
        assertEquals("Auto", r.payee)
    }

    @Test fun englishWithPlaceAndPmTime() {
        val r = p("Lunch at Paragon 450 rupees yesterday 2pm")
        assertEquals(45000L, r.amountPaise)
        assertEquals(today.minusDays(1), r.date)
        assertEquals(LocalTime.of(14, 0), r.time)
        assertEquals("Food", r.category)
        assertEquals("Lunch Paragon", r.payee)
    }

    @Test fun nothingSaidAboutWhen() {
        val r = p("petrol 500")
        assertEquals(50000L, r.amountPaise)
        assertNull(r.date)
        assertNull(r.time)
        assertEquals("Fuel", r.category)
    }

    @Test fun timeOnlyAtWithoutAmPm() {
        val r = p("coffee 120 at 4")
        assertEquals(12000L, r.amountPaise)
        assertEquals(LocalTime.of(16, 0), r.time)
        assertNull(r.date)
    }

    @Test fun malayalamScript() {
        val r = p("ഇന്നലെ രാത്രി 8 മണിക്ക് ബിരിയാണി 250 രൂപ")
        assertEquals(25000L, r.amountPaise)
        assertEquals(today.minusDays(1), r.date)
        assertEquals(LocalTime.of(20, 0), r.time)
        assertEquals("Food", r.category)
    }

    @Test fun malayalamNumberWords() {
        val r = p("മീൻ അഞ്ഞൂറ് രൂപ")
        assertEquals(50000L, r.amountPaise)
        assertEquals("Groceries", r.category)
    }

    @Test fun manglishThousands() {
        val r = p("rent randu ayiram")
        assertEquals(200000L, r.amountPaise)
        assertEquals("Rent", r.category)
    }

    @Test fun kShorthandAndAccount() {
        val r = p("amazon 2.5k on hdfc credit card")
        assertEquals(250000L, r.amountPaise)
        assertEquals(2L, r.accountId)
        assertEquals("Shopping", r.category)
        assertEquals("Amazon", r.payee)
    }

    @Test fun lastWeekday() {
        val r = p("movie 300 last saturday")
        assertEquals(LocalDate.of(2026, 11, 28), r.date)
        assertEquals("Entertainment", r.category)
    }

    @Test fun dayAndMonth() {
        val r = p("electricity bill 1,240 on 28th november")
        assertEquals(124000L, r.amountPaise)
        assertEquals(LocalDate.of(2026, 11, 28), r.date)
        assertEquals("Bills & Utilities", r.category)
    }

    @Test fun futureDayGoesToLastYear() {
        val r = p("tour 5000 on 25 december")
        assertEquals(LocalDate.of(2025, 12, 25), r.date)
    }

    @Test fun salaryIsCredit() {
        val r = p("salary 45000 received")
        assertEquals(TxType.CREDIT, r.type)
        assertEquals(4500000L, r.amountPaise)
        assertEquals("Income", r.category)
    }

    @Test fun quantityIsNotAmount() {
        val r = p("2 coffee 240 by cash")
        assertEquals(24000L, r.amountPaise)
        assertEquals(1L, r.accountId)
    }

    @Test fun englishWords() {
        val r = p("groceries two thousand five hundred")
        assertEquals(250000L, r.amountPaise)
        assertEquals("Groceries", r.category)
    }

    @Test fun daysAgo() {
        val r = p("medicine 300 3 days ago")
        assertEquals(30000L, r.amountPaise)
        assertEquals(today.minusDays(3), r.date)
    }

    @Test fun learnedCategoryWins() {
        val r = LocalVoiceParser.parse("Ammas 150", now, cats, accounts) { if (it == "Ammas") "Food" else null }
        assertEquals("Food", r.category)
    }

    @Test fun dividesBy() {
        val r = p("Add 23000 by 4 to rent")
        assertEquals(575000L, r.amountPaise)
        assertEquals("Rent", r.category)
        assertEquals("23000 ÷ 4", r.note)
        assertNull(r.time)
    }

    @Test fun dividedByWithK() {
        assertEquals(500000L, p("hotel 15k divided by 3").amountPaise)
    }

    @Test fun splitBetweenPeople() {
        val r = p("dinner 1800 split between 3")
        assertEquals(60000L, r.amountPaise)
        assertEquals("1800 ÷ 3", r.note)
    }

    @Test fun splitWithNamedPeople() {
        val r = p("dinner at paragon 2000, I split it with Sandeep, Medha and Mishal")
        assertEquals(50000L, r.amountPaise)
        assertEquals("Split 4 ways with Sandeep, Medha, Mishal: 2000 ÷ 4", r.note)
        assertEquals("Food", r.category)
        assertEquals("Dinner Paragon", r.payee)
    }

    @Test fun splitPartnerIsNotThePayee() {
        val r = p("I split a biriyani with medha yesterday for 150")
        assertEquals(7500L, r.amountPaise)
        assertEquals("Biriyani", r.payee)
        assertEquals("Food", r.category)
        assertEquals(today.minusDays(1), r.date)
        assertEquals("Split 2 ways with Medha: 150 ÷ 2", r.note)
    }

    @Test fun splitWithOnePerson() {
        assertEquals(30000L, p("split with arun movie 600 yesterday").amountPaise)
    }

    @Test fun halfOf() {
        assertEquals(25000L, p("half of 500 for petrol").amountPaise)
    }

    @Test fun indianInto() {
        val r = p("3 into 40 for tea")
        assertEquals(12000L, r.amountPaise)
        assertEquals("3 × 40", r.note)
    }

    @Test fun plus() {
        assertEquals(25000L, p("lunch 200 plus 50").amountPaise)
    }

    @Test fun byTimeStaysATime() {
        val r = p("coffee 120 by 4 pm")
        assertEquals(12000L, r.amountPaise)
        assertEquals(LocalTime.of(16, 0), r.time)
    }

    @Test fun morningWithMinutes() {
        val r = p("chaya 30 raavile 7:45")
        assertEquals(LocalTime.of(7, 45), r.time)
        assertEquals(3000L, r.amountPaise)
    }
}
