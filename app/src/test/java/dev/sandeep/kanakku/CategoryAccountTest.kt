package dev.sandeep.kanakku

import dev.sandeep.kanakku.ai.PromptContext
import dev.sandeep.kanakku.ai.Prompts
import dev.sandeep.kanakku.data.DefaultCategories
import dev.sandeep.kanakku.voice.CategoryKeywords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CategoryAccountTest {
    private val core = DefaultCategories.list.map { it.name }

    @Test fun travelIsGoneAndItsWordsGoToTransport() {
        assertFalse("Travel" in core)
        assertEquals("Transport", CategoryKeywords.match(listOf("flight", "to", "delhi"), core))
        assertEquals("Transport", CategoryKeywords.match(listOf("irctc"), core))
    }

    @Test fun optionalCategoryWinsOnlyWhenYouHaveIt() {
        assertEquals("Food", CategoryKeywords.match(listOf("coffee"), core))
        assertEquals("Coffee & Snacks", CategoryKeywords.match(listOf("coffee"), core + "Coffee & Snacks"))
        assertEquals("Bills & Utilities", CategoryKeywords.match(listOf("jio", "recharge"), core))
        assertEquals("Mobile & Internet", CategoryKeywords.match(listOf("jio", "recharge"), core + "Mobile & Internet"))
    }

    @Test fun shortKeywordsDontCatchOtherWords() {
        val all = core + DefaultCategories.optional.map { it.first }
        assertEquals("Groceries", CategoryKeywords.match(listOf("maida", "rice"), all))
        assertEquals(null, CategoryKeywords.match(listOf("chitra"), all))
        assertEquals("Fuel", CategoryKeywords.match(listOf("premium", "petrol"), all))
        assertEquals("Transport", CategoryKeywords.match(listOf("uber", "to", "temple"), all))
    }

    @Test fun oldTravelNameLandsInTransport() {
        val cats = DefaultCategories.list.mapIndexed { i, c -> c.copy(id = i + 1L) }
        assertEquals("Transport", CategoryPick.resolve("Travel", cats)?.name)
    }

    @Test fun everyOptionalCategoryHasAKnownIcon() {
        val keys = dev.sandeep.kanakku.ui.categoryIconKeys
        DefaultCategories.optional.forEach { (n, icon) -> assertTrue("$n: $icon", icon in keys) }
        DefaultCategories.list.forEach { assertTrue(it.icon, it.icon in keys) }
    }

    @Test fun systemInstructionListsCategoriesAndAccounts() {
        val ctx = PromptContext(
            LocalDateTime.of(2026, 12, 7, 10, 0), core + "Pets", listOf("HDFC Credit card ··4421", "Cash"),
            accountWords = mapOf("HDFC Credit card ··4421" to listOf("hdfc", "credit card", "card ending 4421"), "Cash" to listOf("cash")),
            customCategories = listOf("Pets"),
        )
        val s = Prompts.voiceSystem(ctx)
        assertTrue(s.contains("They added Pets themselves"))
        assertTrue(s.contains("- HDFC Credit card ··4421: hdfc, credit card, card ending 4421"))
        assertTrue(s.contains("- Cash: cash"))
        assertTrue(s.contains("default account"))
    }
}
