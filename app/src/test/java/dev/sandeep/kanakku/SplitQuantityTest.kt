package dev.sandeep.kanakku

import dev.sandeep.kanakku.split.AiItem
import dev.sandeep.kanakku.split.AiQty
import dev.sandeep.kanakku.split.AiSplit
import dev.sandeep.kanakku.split.LocalSplitParser
import dev.sandeep.kanakku.split.ME
import dev.sandeep.kanakku.split.SplitItem
import dev.sandeep.kanakku.split.SplitMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SplitQuantityTest {
    private val people = listOf(ME, "Medha", "Arun")

    @Test fun lineTotalSharedByHowManyEachHad() {
        // Biryani ₹600 in all: I had 2 plates, Medha 1, Arun none.
        val item = SplitItem("Biryani", 600_00, mapOf(ME to 2.0, "Medha" to 1.0), byQuantity = true)
        val r = SplitMath.compute(people, listOf(item), emptyList(), null, emptyList())
        assertEquals(mapOf(ME to 400_00L, "Medha" to 200_00L, "Arun" to 0L), r.perPerson)
        assertEquals("Biryani ×2" to 400_00L, r.breakdown[ME]!!.single())
    }

    @Test fun priceForOneTimesQuantity() {
        // Roti ₹20 each: Me 2, Medha 1.5, Arun 0.5.
        val item = SplitItem("Roti", 0, byQuantity = true).withUnitPrice(20_00)
            .withUnits(ME, 2.0).withUnits("Medha", 1.5).withUnits("Arun", 0.5)
        assertEquals(80_00L, item.amountPaise)
        val r = SplitMath.compute(people, listOf(item), emptyList(), null, emptyList())
        assertEquals(mapOf(ME to 40_00L, "Medha" to 30_00L, "Arun" to 10_00L), r.perPerson)
        // Changing a count keeps the line total in step.
        assertEquals(100_00L, item.withUnits(ME, 3.0).amountPaise)
        // Back to a line total: the amount stays.
        val plain = item.withUnitPrice(null)
        assertNull(plain.unitPaise)
        assertEquals(80_00L, plain.amountPaise)
    }

    @Test fun nobodyMarkedMeansEveryoneEqually() {
        val r = SplitMath.compute(people, listOf(SplitItem("Water", 90_00, emptyMap(), byQuantity = true)), emptyList(), null, emptyList())
        assertEquals(listOf(30_00L, 30_00L, 30_00L), r.perPerson.values.toList())
    }

    @Test fun geminiUnitPriceIsMultipliedByTheApp() {
        val a = AiSplit(
            people = listOf("me", "Medha"),
            items = listOf(
                AiItem("Chapati", amount = 15.0, unitPrice = 15.0, quantities = listOf(AiQty("me", 3.0), AiQty("Medha", 2.0))),
                AiItem("Chicken curry", amount = 300.0, quantities = listOf(AiQty("me", 1.0), AiQty("Medha", 1.0))),
                AiItem("Lime juice", amount = 60.0, sharedBy = listOf("Medha")),
            ),
        )
        val (g, _) = LocalSplitParser.fromAi(a, listOf("Medha"))
        val chapati = g.items[0]
        assertEquals(75_00L, chapati.amountPaise)
        assertEquals(15_00L, chapati.unitPaise)
        assertEquals(mapOf(ME to 3.0, "Medha" to 2.0), chapati.units)
        assertEquals(300_00L, g.items[1].amountPaise)
        assertEquals(setOf("Medha"), g.items[2].sharedBy)
        val r = SplitMath.compute(g.people, g.items, emptyList(), null, emptyList())
        assertEquals(mapOf(ME to 195_00L, "Medha" to 240_00L), r.perPerson)
    }
}
