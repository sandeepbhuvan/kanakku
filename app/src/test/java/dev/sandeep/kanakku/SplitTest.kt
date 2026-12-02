package dev.sandeep.kanakku

import dev.sandeep.kanakku.split.AiItem
import dev.sandeep.kanakku.split.AiShare
import dev.sandeep.kanakku.split.AiSplit
import dev.sandeep.kanakku.split.LocalSplitParser
import dev.sandeep.kanakku.split.ME
import dev.sandeep.kanakku.split.Names
import dev.sandeep.kanakku.split.Share
import dev.sandeep.kanakku.split.ShareKind
import dev.sandeep.kanakku.split.SplitExtra
import dev.sandeep.kanakku.split.SplitItem
import dev.sandeep.kanakku.split.SplitMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTest {
    private val known = listOf("Medha", "Arun", "Sandeep", "Mishal")

    @Test fun equalSplitAddsUpExactly() {
        val r = SplitMath.compute(listOf(ME, "Medha", "Arun"), emptyList(), emptyList(), 100_00, emptyList())
        assertEquals(listOf(3334L, 3333L, 3333L), r.perPerson.values.toList())
        assertEquals(100_00L, r.computedTotal)
        assertEquals(0L, r.gapPaise)
    }

    @Test fun itemsWithSharersAndTaxInProportion() {
        val items = listOf(
            SplitItem("Biryani", 300_00),                       // everyone
            SplitItem("Beer", 400_00, setOf(ME, "Medha")),       // not Arun
            SplitItem("Juice", 60_00, setOf("Arun")),
        )
        val r = SplitMath.compute(listOf(ME, "Medha", "Arun"), items, listOf(SplitExtra("GST", 38_00)), 798_00, emptyList())
        // Subtotals: Me 100+200 = 300, Medha 300, Arun 100+60 = 160 (total 760). GST 38 split 300:300:160.
        assertEquals(300_00L + 15_00L, r.perPerson[ME])
        assertEquals(300_00L + 15_00L, r.perPerson["Medha"])
        assertEquals(160_00L + 8_00L, r.perPerson["Arun"])
        assertEquals(798_00L, r.computedTotal)
        assertEquals(0L, r.gapPaise)
        assertTrue(r.breakdown["Arun"]!!.any { it.first == "Juice" && it.second == 60_00L })
    }

    @Test fun discountIsNegative() {
        val r = SplitMath.compute(listOf(ME, "Medha"), listOf(SplitItem("Pizza", 500_00)), listOf(SplitExtra("Coupon", -100_00)), null, emptyList())
        assertEquals(200_00L, r.perPerson[ME]); assertEquals(200_00L, r.perPerson["Medha"])
    }

    @Test fun mismatchWithBillTotalIsReported() {
        val r = SplitMath.compute(listOf(ME), listOf(SplitItem("Tea", 40_00)), emptyList(), 50_00, emptyList())
        assertEquals(10_00L, r.gapPaise)
    }

    @Test fun percentAmountAndParts() {
        val r = SplitMath.compute(
            listOf(ME, "Medha", "Arun", "Mishal"), emptyList(), emptyList(), 1000_00,
            listOf(Share("Medha", ShareKind.PERCENT, 40.0), Share("Arun", ShareKind.AMOUNT, 150.0), Share(ME, ShareKind.PARTS, 2.0)),
        )
        // Medha 400, Arun 150, rest 450 split Me 2 : Mishal 1.
        assertEquals(400_00L, r.perPerson["Medha"]); assertEquals(150_00L, r.perPerson["Arun"])
        assertEquals(300_00L, r.perPerson[ME]); assertEquals(150_00L, r.perPerson["Mishal"])
        assertEquals(0L, r.gapPaise)
    }

    @Test fun allocateNegativeAndUneven() {
        assertEquals(listOf(-34L, -33L, -33L), SplitMath.allocate(-100, listOf(1.0, 1.0, 1.0)))
        assertEquals(listOf(67L, 33L), SplitMath.allocate(100, listOf(2.0, 1.0)))
    }

    @Test fun namesFuzzy() {
        assertEquals("Medha", Names.match("medah", known))
        assertEquals("Mishal", Names.match("Mishaal", known))
        assertEquals(ME, Names.match("I", known))
        assertEquals(null, Names.match("Rahul", known))
    }

    @Test fun typedTotalWithPeople() {
        val g = LocalSplitParser.parseText("Dinner at Paragon 2,400 with Medha, Arun and Rahul", known)
        assertEquals(240000L, g.totalPaise)
        assertEquals(listOf(ME, "Medha", "Arun", "Rahul"), g.people)
        assertEquals("Paragon", g.merchant)
    }

    @Test fun typedItems() {
        val g = LocalSplitParser.parseText("biryani 300, juice 120, porotta 60 with medha", known)
        assertEquals(listOf("Biryani", "Juice", "Porotta"), g.items.map { it.name })
        assertEquals(listOf(30000L, 12000L, 6000L), g.items.map { it.amountPaise })
        assertEquals(listOf(ME, "Medha"), g.people)
    }

    @Test fun kShorthand() {
        assertEquals(1500000L, LocalSplitParser.parseText("trip 15k between me arun and mishal", known).totalPaise)
    }

    @Test fun billText() {
        val bill = """
            HOTEL ARYAAS
            GSTIN 32ABCDE1234F1Z5
            Bill No: 1234  Date: 01/12/2026
            Chicken Biryani 2 x 180 360.00
            Fresh Lime 60.00
            Sub Total 420.00
            CGST 2.5% 10.50
            SGST 2.5% 10.50
            Grand Total 441.00
        """.trimIndent()
        val g = LocalSplitParser.parseBill(bill, known)
        assertEquals("Hotel Aryaas", g.merchant)
        assertEquals(listOf("Chicken Biryani", "Fresh Lime"), g.items.map { it.name })
        assertEquals(listOf(36000L, 6000L), g.items.map { it.amountPaise })
        assertEquals(listOf(1050L, 1050L), g.extras.map { it.amountPaise })
        assertEquals(44100L, g.totalPaise)
    }

    @Test fun aiAnswerMatchesKnownPeople() {
        val (g, shares) = LocalSplitParser.fromAi(
            AiSplit(people = listOf("Me", "medah", "Rahul"), items = listOf(AiItem("Beer", 400.0, listOf("me", "Medha"))),
                shares = listOf(AiShare("rahul", "parts", 2.0))),
            known,
        )
        assertEquals(listOf(ME, "Medha", "Rahul"), g.people)
        assertEquals(setOf(ME, "Medha"), g.items[0].sharedBy)
        assertEquals(ShareKind.PARTS, shares[0].kind)
    }
}
