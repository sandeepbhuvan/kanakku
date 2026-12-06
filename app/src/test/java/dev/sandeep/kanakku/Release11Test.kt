package dev.sandeep.kanakku

import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.PayeeMemory
import dev.sandeep.kanakku.data.PayeeRule
import dev.sandeep.kanakku.data.PayeeStat
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.split.ME
import dev.sandeep.kanakku.split.ShareText
import dev.sandeep.kanakku.split.SplitExtra
import dev.sandeep.kanakku.split.SplitItem
import dev.sandeep.kanakku.util.Compare
import dev.sandeep.kanakku.util.DailyBudget
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.work.Alerts
import dev.sandeep.kanakku.work.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class Release11Test {
    private fun d(s: String) = LocalDate.parse(s)
    private fun e(date: String, paise: Long, cat: Long? = 1, type: TxType = TxType.DEBIT) =
        Expense(amountPaise = paise, type = type, categoryId = cat, timestamp = Time.millis(d(date).atTime(12, 0)))

    // Payee memory

    @Test fun learnedNeedsTwoEntriesAndSixtyPercent() {
        assertNull(PayeeMemory.learned(listOf(5L to 1)))
        assertEquals(5L, PayeeMemory.learned(listOf(5L to 2)))
        assertEquals(5L, PayeeMemory.learned(listOf(5L to 3, 6L to 2)))
        assertNull(PayeeMemory.learned(listOf(5L to 2, 6L to 2)))
        assertNull(PayeeMemory.learned(listOf(5L to 2, null to 3)))
    }

    @Test fun summariseJoinsSpellingsAndKeepsRules() {
        val stats = listOf(
            PayeeStat("ksrtc", "Ksrtc", 3, 10, 2, 10_000, 100),
            PayeeStat("ksrtc", "KSRTC", 3, 10, 1, 5_000, 200),
        )
        val infos = PayeeMemory.summarise(stats, listOf(PayeeRule("swiggy", "Swiggy", 2)))
        assertEquals(2, infos.size)
        val k = infos.first()
        assertEquals("KSRTC", k.name)
        assertEquals(3, k.count)
        assertEquals(15_000L, k.totalPaise)
        assertEquals(3L, k.learnedCategoryId)
        assertEquals(10L, k.learnedAccountId)
        assertEquals(0, infos[1].count)
    }

    @Test fun ruleWinsUnlessCategoryNamed() {
        val info = PayeeMemory.summarise(listOf(PayeeStat("ksrtc", "ksrtc", 4, null, 3, 1, 1)), listOf(PayeeRule("ksrtc", "KSRTC", 7, 20)))[0]
        val a = PayeeMemory.apply(4, null, "ksrtc", info, namedCategory = false, othersId = 99)
        assertEquals(7L, a.categoryId)
        assertEquals(20L, a.accountId)
        assertEquals("KSRTC", a.payee)
        val named = PayeeMemory.apply(4, 30, "ksrtc", info, namedCategory = true, othersId = 99)
        assertEquals(4L, named.categoryId)
        assertEquals(30L, named.accountId)  // the account you said wins
    }

    @Test fun learnedCategoryOnlyFillsInForOthers() {
        val info = PayeeMemory.summarise(listOf(PayeeStat("tea", "Tea", 2, null, 3, 1, 1)), emptyList())[0]
        assertEquals(2L, PayeeMemory.apply(99, null, "Tea", info, false, 99).categoryId)
        assertEquals(2L, PayeeMemory.apply(null, null, "Tea", info, false, 99).categoryId)
        assertEquals(5L, PayeeMemory.apply(5, null, "Tea", info, false, 99).categoryId)
        assertEquals(5L, PayeeMemory.apply(5, null, "Tea", null, false, 99).categoryId)
    }

    // Last month

    @Test fun comparesUpToTheSameDay() {
        val now = listOf(e("2026-12-02", 30_000), e("2026-12-05", 100_000))
        val last = listOf(e("2026-11-03", 100_000), e("2026-11-20", 500_000))
        val r = Compare.of(now, last, YearMonth.of(2026, 12), 5)!!
        assertEquals(30_000L, r.diff)
        assertEquals(100_000L, r.lastTotal)
        assertEquals(30, r.mover!!.percent)
        assertEquals(1L, r.mover!!.categoryId)
    }

    @Test fun noCompareWithoutLastMonth() {
        assertNull(Compare.of(listOf(e("2026-12-02", 100)), emptyList(), YearMonth.of(2026, 12), 5))
        assertNull(Compare.topMover(mapOf(1L to 105_000L), mapOf(1L to 100_000L)))   // under 10%
        assertNull(Compare.topMover(mapOf(1L to 90_000L), mapOf(1L to 40_000L)))     // under ₹500 last month
    }

    // Daily budget

    @Test fun dailyBudgetSpreadsWhatsLeft() {
        // 31 days in December; on the 22nd, 10 days are left including today.
        val b = DailyBudget.of(d("2026-12-22"), 7_000_000, 5_000_000, 50_000)
        assertEquals(10, b.daysLeft)
        assertEquals(200_000L, b.perDay)
        assertEquals(150_000L, b.todayLeft)
        assertEquals((5_050_000L) / 22, b.average)
    }

    @Test fun dailyBudgetOverAndLastDayAndNone() {
        val over = DailyBudget.of(d("2026-12-10"), 1_000_000, 1_200_000, 10_000)
        assertEquals(0L, over.perDay)
        assertEquals(-10_000L, over.todayLeft)
        assertEquals(500_000L, DailyBudget.of(d("2026-12-31"), 1_000_000, 500_000, 0).perDay)
        val none = DailyBudget.of(d("2026-12-04"), null, 300_000, 100_000)
        assertNull(none.perDay)
        assertNull(none.todayLeft)
        assertEquals(100_000L, none.average)
    }

    @Test fun dailyBudgetFromEntries() {
        val b = DailyBudget.of(d("2026-12-02"), 3_100_000, listOf(e("2026-12-01", 100_000), e("2026-12-02", 20_000), e("2026-12-02", 5_000, type = TxType.CREDIT)))
        assertEquals(100_000L, b.perDay)     // (31,00,000 − 1,00,000) / 30
        assertEquals(80_000L, b.todayLeft)
    }

    // Splits over WhatsApp

    @Test fun shareTextListsItemsAndShares() {
        val t = ShareText.split(
            "Paragon", d("2026-12-05"),
            listOf(SplitItem("Biryani", 60_000, setOf(ME, "Medha"))), listOf(SplitExtra("Tax", 10_000)),
            70_000, linkedMapOf(ME to 35_000L, "Medha" to 35_000L, "Arun" to 0L),
        )
        assertTrue(t.startsWith("Paragon · 5 Dec\n"))
        assertTrue(t.contains("Biryani: ₹600 (Me, Medha)"))
        assertTrue(t.contains("Tax: ₹100"))
        assertTrue(t.contains("Total: ₹700"))
        assertTrue(t.contains("Medha: ₹350"))
        assertFalse(t.contains("Arun"))
    }

    @Test fun reminderText() {
        assertEquals("Hi Medha, your share for Dinner on 5 Dec is ₹800.", ShareText.reminder("Medha", "Dinner", d("2026-12-05"), 80_000))
    }

    // Reminders and alerts

    @Test fun billWindowIsThreeDaysToDue() {
        val due = d("2026-12-20")
        assertFalse(Reminders.inWindow(d("2026-12-16"), due))
        assertTrue(Reminders.inWindow(d("2026-12-17"), due))
        assertTrue(Reminders.inWindow(due, due))
        assertFalse(Reminders.inWindow(d("2026-12-21"), due))
    }

    @Test fun budgetAlertsFireOncePerLevel() {
        val m = YearMonth.of(2026, 12)
        val budgets = mapOf<Long?, Long>(null to 1_000_000, 1L to 100_000)
        val c = Alerts.crossings(m, budgets, mapOf(null to 850_000L, 1L to 120_000L), mapOf(1L to "Food"), emptySet())
        assertEquals(setOf("all:202612" to 80, "1:202612" to 100), c.map { it.key to it.level }.toSet())
        assertTrue(Alerts.crossings(m, budgets, mapOf(null to 850_000L), emptyMap(), setOf("all:202612:80")).isEmpty())
        assertTrue(Alerts.crossings(m, budgets, mapOf(null to 850_000L), emptyMap(), setOf("all:202612:100")).isEmpty())
        assertEquals(100, Alerts.crossings(m, budgets, mapOf(null to 1_000_000L), emptyMap(), setOf("all:202612:80")).single().level)
    }
}
