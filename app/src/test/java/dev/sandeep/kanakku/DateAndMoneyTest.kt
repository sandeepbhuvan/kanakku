package dev.sandeep.kanakku

import dev.sandeep.kanakku.ai.DateResolver
import dev.sandeep.kanakku.capFirst
import dev.sandeep.kanakku.data.Frequency
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.work.RecurringEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DateAndMoneyTest {
    private val now = LocalDateTime.of(2026, 12, 1, 10, 30)

    @Test fun timeOnlyIsToday() {
        val r = DateResolver.resolve("", "14:00", now)
        assertEquals(LocalDateTime.of(2026, 12, 1, 14, 0), r.dateTime)
        assertTrue(r.inFuture)
    }

    @Test fun dateOnlyIsNoon() {
        assertEquals(LocalDateTime.of(2026, 11, 30, 12, 0), DateResolver.resolve("2026-11-30", null, now).dateTime)
    }

    @Test fun nothingIsNow() {
        val r = DateResolver.resolve(null, null, now)
        assertEquals(now, r.dateTime)
        assertFalse(r.inFuture)
    }

    @Test fun bothSaid() {
        assertEquals(LocalDateTime.of(2026, 11, 29, 20, 15), DateResolver.resolve("2026-11-29", "20:15", now).dateTime)
    }

    @Test fun indianGrouping() {
        assertEquals("₹1,23,456", Money.format(12345600))
        assertEquals("₹999.50", Money.format(99950))
        assertEquals("−₹12,000", Money.format(-1200000))
        assertEquals("+₹500", Money.format(50000, sign = true))
        assertEquals(125050L, Money.parseInput("1,250.5"))
    }

    @Test fun netIsCreditsMinusDebits() {
        val credits = 5000000L; val debits = 3250000L
        assertEquals("+₹17,500", Money.format(credits - debits, sign = true))
    }

    @Test fun calcWorksOutSpokenSums() {
        val c = dev.sandeep.kanakku.ai.Calc
        assertEquals(5750.0, c.eval("23000/4")!!, 0.0)
        assertEquals(120.0, c.eval("3*40")!!, 0.0)
        assertEquals(333.33, c.eval("1000/3")!!, 0.0)
        assertEquals(250.0, c.eval("200 + 50")!!, 0.0)
        assertEquals(7.0, c.eval("1+2*3")!!, 0.0)
        assertEquals(null, c.eval("5/0"))
        assertEquals(null, c.eval("rm -rf"))
        assertEquals("23000 ÷ 4", c.pretty("23000/4"))
    }

    @Test fun capitalisesNotesButNotVpas() {
        assertEquals("Paid for petrol", "paid for petrol".capFirst())
        assertEquals("swiggy@icici", "swiggy@icici".capFirst())
        assertEquals("", "".capFirst())
    }

    @Test fun defaultModelIsNewestStableLite() {
        val models = listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.6-flash-lite-preview",
            "gemini-3.1-flash-lite", "gemini-3.8-flash-image")
        assertEquals("gemini-3.5-flash-lite", dev.sandeep.kanakku.ai.GeminiClient.pickDefault(models))
        assertEquals("gemini-3.8-flash", dev.sandeep.kanakku.ai.GeminiClient.pickDefault(listOf("gemini-3.8-flash", "gemini-4-hydrogen")))
    }

    @Test fun monthlyKeepsAnchorDay() {
        var d = LocalDate.of(2026, 1, 31)
        d = RecurringEngine.next(d, Frequency.MONTHLY, 31); assertEquals(LocalDate.of(2026, 2, 28), d)
        d = RecurringEngine.next(d, Frequency.MONTHLY, 31); assertEquals(LocalDate.of(2026, 3, 31), d)
    }

    @Test fun catchUpAddsEveryMissedDate() {
        val (dates, next) = RecurringEngine.catchUp(LocalDate.of(2026, 10, 5), Frequency.MONTHLY, 5, LocalDate.of(2026, 12, 1))
        assertEquals(listOf(LocalDate.of(2026, 10, 5), LocalDate.of(2026, 11, 5)), dates)
        assertEquals(LocalDate.of(2026, 12, 5), next)
    }
}
