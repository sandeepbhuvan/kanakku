package dev.sandeep.kanakku

import dev.sandeep.kanakku.data.Frequency
import dev.sandeep.kanakku.data.RecurringRule
import dev.sandeep.kanakku.ui.lastInstalment
import dev.sandeep.kanakku.util.CardCycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CardCycleTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun purchaseAfterStatementGoesOnNextBill() {
        // Statement on the 2nd, due the 20th. Spending on 3 Dec is paid in January.
        val b = CardCycle.billFor(d("2026-12-03"), 2, 20)
        assertEquals(d("2027-01-02"), b.statement)
        assertEquals(d("2027-01-20"), b.due)
        assertEquals(d("2026-12-03"), b.start)
        assertEquals("January bill", b.name)
    }

    @Test fun purchaseOnStatementDayIsOnThatBill() {
        val b = CardCycle.billFor(d("2026-12-25"), 25, 14)
        assertEquals(d("2026-12-25"), b.statement)
        assertEquals(d("2027-01-14"), b.due)
        assertEquals(d("2026-11-26"), b.start)
        assertTrue(b.contains(d("2026-11-26")))
    }

    @Test fun day31InShortMonths() {
        val b = CardCycle.billFor(d("2027-02-10"), 31, null)
        assertEquals(d("2027-02-28"), b.statement)
        assertEquals(d("2027-02-01"), b.start)
        assertEquals(d("2027-03-20"), b.due)          // 20 days after when no due day
        val next = CardCycle.billFor(d("2027-03-01"), 31, null)
        assertEquals(d("2027-03-31"), next.statement)
        assertEquals(d("2027-03-01"), next.start)
        assertEquals(CardCycle.billFor(d("2027-02-28"), 31, null), CardCycle.previous(next, 31, null))
    }

    @Test fun limitsAgainstTotal() {
        assertEquals(0L, CardCycle.overTotal(listOf(100_000_00, 50_000_00), 150_000_00))
        assertEquals(20_000_00L, CardCycle.overTotal(listOf(100_000_00, 70_000_00), 150_000_00))
        assertEquals(0L, CardCycle.overTotal(listOf(999_999_00), null))
    }

    @Test fun emiEndsAfterRemaining() {
        val r = RecurringRule(amountPaise = 5000_00, payee = "Phone", anchorDay = 31, nextDueEpochDay = d("2027-01-31").toEpochDay(),
            frequency = Frequency.MONTHLY, remaining = 3, isEmi = true)
        assertEquals(d("2027-03-31"), r.lastInstalment())
        assertEquals(null, r.copy(remaining = 0).lastInstalment())
    }
}
