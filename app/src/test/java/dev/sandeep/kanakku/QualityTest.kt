package dev.sandeep.kanakku

import dev.sandeep.kanakku.backup.AutoBackup
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Backup
import dev.sandeep.kanakku.importer.readCapped
import dev.sandeep.kanakku.data.AccountMode
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.SplitShare
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.importer.Columns
import dev.sandeep.kanakku.importer.Csv
import dev.sandeep.kanakku.importer.Export
import dev.sandeep.kanakku.importer.Field
import dev.sandeep.kanakku.importer.Xlsx
import dev.sandeep.kanakku.split.ME
import dev.sandeep.kanakku.split.SplitHistory
import dev.sandeep.kanakku.util.Time
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class QualityTest {
    private fun cat(id: Long, name: String) = Category(id = id, name = name, color = 0, colorDark = 0)
    private val cats = listOf(cat(1, "Food"), cat(2, "Travel"), cat(3, "Others"))

    @Test fun categoryNamedOrOthers() {
        assertEquals(1L, CategoryPick.resolve("food", cats)?.id)
        assertEquals(1L, CategoryPick.resolve(" Food ", cats)?.id)
        assertEquals(3L, CategoryPick.resolve("Petrol", cats)?.id)   // not one of yours
        assertEquals(3L, CategoryPick.resolve(null, cats)?.id)
        assertEquals(3L, CategoryPick.resolve("", cats)?.id)
    }

    @Test fun noOthersMeansYouPick() {
        val noOthers = cats.filter { it.name != "Others" }
        assertNull(CategoryPick.resolve("Petrol", noOthers))
        assertEquals(2L, CategoryPick.resolve("travel", noOthers)?.id)
    }

    private val expenses = listOf(
        Expense(amountPaise = 45050, payee = "Paragon, Kozhikode", categoryId = 1, accountId = 7,
            timestamp = Time.millis(LocalDateTime.of(2026, 11, 3, 13, 5)), note = "Said \"thanks\"", source = Source.VOICE_AI),
        Expense(amountPaise = 5000000, type = TxType.CREDIT, payee = "Salary", categoryId = null,
            timestamp = Time.millis(LocalDateTime.of(2026, 11, 30, 9, 0)), source = Source.SMS),
    )
    private val accs = listOf(Account(id = 7, mode = AccountMode.CASH, nickname = "Cash"))

    private fun checkRoundTrip(t: List<List<String>>) {
        val h = Columns.findHeader(t)
        val map = Columns.guess(t[h])
        listOf(Field.DATE, Field.TIME, Field.TYPE, Field.AMOUNT, Field.PAYEE, Field.CATEGORY, Field.ACCOUNT, Field.NOTE).forEach {
            assert(it in map) { "$it not recognised in ${t[h]}" }
        }
        val rows = Columns.rows(t.drop(h + 1), map)
        assertEquals(2, rows.size)
        assertEquals(LocalDate.of(2026, 11, 3), rows[0].date); assertEquals(LocalTime.of(13, 5), rows[0].time)
        assertEquals(45050L, rows[0].amountPaise); assertEquals(TxType.DEBIT, rows[0].type)
        assertEquals("Paragon, Kozhikode", rows[0].payee); assertEquals("Food", rows[0].category); assertEquals("Cash", rows[0].account)
        assertEquals("Said \"thanks\"", rows[0].note)
        assertEquals(5000000L, rows[1].amountPaise); assertEquals(TxType.CREDIT, rows[1].type)
    }

    @Test fun csvExportImportsBack() {
        val text = Export.csv(Export.rows(expenses, cats, accs))
        checkRoundTrip(Csv.parse(text.removePrefix("﻿")))
    }

    @Test fun xlsxExportImportsBack() {
        val out = ByteArrayOutputStream()
        Export.xlsx(Export.rows(expenses, cats, accs), out)
        checkRoundTrip(Xlsx.read(ByteArrayInputStream(out.toByteArray())))
    }

    @Test fun pruneKeepsNewestAutomaticBackupsOnly() {
        val names = (1..12).map { "kanakku-2026-12-%02d-090000.json".format(it) } + listOf("kanakku-2026-12-01.kanakku.json", "notes.txt")
        val gone = AutoBackup.toPrune(names, keep = 10)
        assertEquals(listOf("kanakku-2026-12-02-090000.json", "kanakku-2026-12-01-090000.json"), gone)
        assertEquals("kanakku-2026-12-02-143005.json", AutoBackup.fileName(LocalDateTime.of(2026, 12, 2, 14, 30, 5)))
    }

    @Test fun splitHistoryOutstanding() {
        val s = listOf(SplitShare(ME, 300_00), SplitShare("Medha", 250_00, settled = true), SplitShare("Arun", 200_00))
        assertEquals(200_00L, SplitHistory.outstanding(s))
    }

    @Test fun csvNeutralisesFormulas() {
        assertEquals("'=HYPERLINK(\"x\")", Export.noFormula("=HYPERLINK(\"x\")"))
        assertEquals("'@SUM(A1)", Export.noFormula("@SUM(A1)"))
        assertEquals("'+91 98470", Export.noFormula("+91 98470"))
        assertEquals("-450.00", Export.noFormula("-450.00"))   // numbers stay numbers
        assertEquals("Paragon", Export.noFormula("Paragon"))
    }

    @Test fun restoreDropsUntrustedPaths() {
        val dir = kotlin.io.path.createTempDirectory("photos").toFile()
        val ok = java.io.File(dir, "a.jpg").apply { writeText("x") }
        val outside = kotlin.io.path.createTempFile("db").toFile()
        val es = listOf(
            Expense(amountPaise = 1, timestamp = 0, photoPath = ok.path, clipPath = outside.path),
            Expense(amountPaise = 2, timestamp = 0, photoPath = outside.path),
            Expense(amountPaise = 3, timestamp = 0, photoPath = java.io.File(dir, "../" + outside.name).path),
            Expense(amountPaise = 4, timestamp = 0, photoPath = java.io.File(dir, "gone.jpg").path),
        )
        val safe = Backup.safePaths(es, dir)
        assertEquals(ok.canonicalPath, safe[0].photoPath)
        assertNull(safe[0].clipPath)
        assertNull(safe[1].photoPath); assertNull(safe[2].photoPath); assertNull(safe[3].photoPath)
    }

    @Test fun readCappedRefusesBigInput() {
        assertEquals(10, ByteArrayInputStream(ByteArray(10)).readCapped(10).size)
        val e = runCatching { ByteArrayInputStream(ByteArray(11)).readCapped(10) }.exceptionOrNull()
        assert(e is IllegalArgumentException)
    }

    @Test fun currencyFormatting() {
        val usd = dev.sandeep.kanakku.util.Currencies.of("USD")
        assertEquals("$123,456.50", dev.sandeep.kanakku.util.Money.format(12345650, cur = usd))
        assertEquals("₹1,23,456.50", dev.sandeep.kanakku.util.Money.format(12345650, cur = dev.sandeep.kanakku.util.Currencies.INR))
        assertEquals("AED 1,000", dev.sandeep.kanakku.util.Money.format(100000, cur = dev.sandeep.kanakku.util.Currencies.of("AED")))
        assertEquals("−£5", dev.sandeep.kanakku.util.Money.format(-500, cur = dev.sandeep.kanakku.util.Currencies.of("GBP")))
    }

    @Test fun spokenCurrency() {
        val c = dev.sandeep.kanakku.util.Currencies
        assertEquals("USD", c.spoken("lunch 20 dollars yesterday"))
        assertEquals("AED", c.spoken("taxi 35 dirham"))
        assertEquals("QAR", c.spoken("coffee 12 qatari riyals"))
        assertEquals("SAR", c.spoken("groceries 80 riyal"))
        assertEquals("EUR", c.spoken("museum €15"))
        assertEquals("INR", c.spoken("auto 80 rupees"))
        assertNull(c.spoken("auto 80 innale"))
        assertNull(c.spoken("bus fare 40 to Paris"))   // "par" inside words isn't a currency
    }

    @Test fun ratesFromCacheAndConversion() {
        val dir = kotlin.io.path.createTempDirectory("rates").toFile()
        java.io.File(dir, "rates-INR.json").writeText(
            """{"result":"success","time_last_update_unix":1764720000,"rates":{"INR":1,"USD":0.0119,"AED":0.0437}}""")
        val r = dev.sandeep.kanakku.util.Rates(dir)
        val q = r.quote("USD", "INR")!!
        assertEquals(84.03, q.rate, 0.01)
        assertEquals(168067L, dev.sandeep.kanakku.util.Rates.convert(2000, q.rate))   // $20 → ₹1,680.67
        assertEquals(1.0, r.quote("INR", "INR")!!.rate, 0.0)
    }

    @Test fun foreignAmountConvertsAndNotes() {
        val f = dev.sandeep.kanakku.util.Foreign("USD", 2000, 93.08)
        assertEquals(186160L, f.converted)
        assertEquals("\$20 at ₹93.08", f.noteText())
        assertEquals(null, f.copy(rate = null).converted)
        val e = dev.sandeep.kanakku.Draft(amountPaise = f.converted, note = "Lunch", foreign = f).toExpense()
        assertEquals("Lunch · \$20 at ₹93.08", e.note)
        // Saving twice doesn't repeat it.
        assertEquals(e.note, dev.sandeep.kanakku.Draft(amountPaise = 1, note = e.note, foreign = f).toExpense().note)
    }
}
