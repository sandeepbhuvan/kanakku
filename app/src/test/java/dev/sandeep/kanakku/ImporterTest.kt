package dev.sandeep.kanakku

import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.importer.Columns
import dev.sandeep.kanakku.importer.Csv
import dev.sandeep.kanakku.importer.Field
import dev.sandeep.kanakku.importer.JsonRows
import dev.sandeep.kanakku.importer.Xlsx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImporterTest {

    @Test fun csvQuotesAndSeparators() {
        val t = Csv.parse("Date,Description,Amount\n01/11/2026,\"Lunch, Paragon\",450\n02/11/2026,\"He said \"\"hi\"\"\",10\n")
        assertEquals(3, t.size)
        assertEquals("Lunch, Paragon", t[1][1])
        assertEquals("He said \"hi\"", t[2][1])
        assertEquals(listOf("a", "b"), Csv.parse("a;b\n")[0])
    }

    @Test fun bankStatementDebitCredit() {
        val t = Csv.parse(
            "HDFC BANK statement,,,,,\n" +
                "Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.,Closing Balance\n" +
                "05/11/26,UPI-SWIGGY,123,\"1,240.00\",,10000\n" +
                "06/11/26,SALARY NOV,456,,\"45,000.00\",55000\n",
        )
        val h = Columns.findHeader(t)
        assertEquals(1, h)
        val map = Columns.guess(t[h])
        assertEquals(0, map[Field.DATE]); assertEquals(1, map[Field.PAYEE]); assertEquals(3, map[Field.DEBIT]); assertEquals(4, map[Field.CREDIT])
        val rows = Columns.rows(t.drop(h + 1), map)
        assertEquals(LocalDate.of(2026, 11, 5), rows[0].date)
        assertEquals(124000L, rows[0].amountPaise); assertEquals(TxType.DEBIT, rows[0].type)
        assertEquals(4500000L, rows[1].amountPaise); assertEquals(TxType.CREDIT, rows[1].type)
    }

    @Test fun dayFirstUnlessOnlyMonthFirstFits() {
        val dayFirst = Columns.rows(listOf(listOf("03/04/2026", "x", "10")), mapOf(Field.DATE to 0, Field.PAYEE to 1, Field.AMOUNT to 2))
        assertEquals(LocalDate.of(2026, 4, 3), dayFirst[0].date)
        val usStyle = Columns.rows(
            listOf(listOf("03/04/2026", "x", "10"), listOf("03/25/2026", "y", "20")),
            mapOf(Field.DATE to 0, Field.PAYEE to 1, Field.AMOUNT to 2),
        )
        assertEquals(LocalDate.of(2026, 3, 25), usStyle[1].date)
        assertEquals(LocalDate.of(2026, 3, 4), usStyle[0].date)
    }

    @Test fun excelSerialDatesAndTimes() {
        val r = Columns.rows(listOf(listOf("46338.75", "Fuel", "500")), mapOf(Field.DATE to 0, Field.PAYEE to 1, Field.AMOUNT to 2))
        assertEquals(LocalDate.of(2026, 11, 12), r[0].date)
        assertEquals(LocalTime.of(18, 0), r[0].time)
    }

    @Test fun signsAndMarkers() {
        val map = mapOf(Field.DATE to 0, Field.AMOUNT to 1)
        val mixed = Columns.rows(listOf(listOf("2026-11-01", "-200"), listOf("2026-11-02", "300")), map)
        assertEquals(TxType.DEBIT, mixed[0].type); assertEquals(TxType.CREDIT, mixed[1].type)
        val allPositive = Columns.rows(listOf(listOf("2026-11-01", "₹1,200"), listOf("2026-11-02", "300")), map)
        assertEquals(TxType.DEBIT, allPositive[1].type); assertEquals(120000L, allPositive[0].amountPaise)
        val marked = Columns.rows(listOf(listOf("1 Nov 2026", "1,500.50 Cr")), map)
        assertEquals(TxType.CREDIT, marked[0].type); assertEquals(150050L, marked[0].amountPaise)
        assertEquals(LocalDate.of(2026, 11, 1), marked[0].date)
    }

    @Test fun dateWithTimeInOneCell() {
        val r = Columns.rows(listOf(listOf("12-Nov-2026 7:45 PM", "10")), mapOf(Field.DATE to 0, Field.AMOUNT to 1))
        assertEquals(LocalDate.of(2026, 11, 12), r[0].date)
        assertEquals(LocalTime.of(19, 45), r[0].time)
    }

    @Test fun genericJsonList() {
        val t = JsonRows.table("""{"transactions":[{"date":"2026-11-03","merchant":"Uber","amount":230.5,"category":"Transport"},{"date":"2026-11-04","merchant":"Zomato","amount":410}]}""")
        val map = Columns.guess(t[0])
        val rows = Columns.rows(t.drop(1), map)
        assertEquals(2, rows.size)
        assertEquals(23050L, rows[0].amountPaise)
        assertEquals("Uber", rows[0].payee)
        assertEquals("Transport", rows[0].category)
        assertNull(rows[1].category)
        assertTrue(JsonRows.isKanakkuBackup("""{"app":"kanakku","expenses":[]}"""))
    }

    @Test fun xlsxSharedAndInlineStrings() {
        val shared = """<sst><si><t>Date</t></si><si><t>Item</t></si><si><r><t>Ama</t></r><r><t xml:space="preserve">zon &amp; co</t></r></si></sst>"""
        val sheet = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="inlineStr"><is><t>Amount</t></is></c></row>
            <row r="2"><c r="A2" s="1"><v>46338</v></c><c r="B2" t="s"><v>2</v></c><c r="C2"><v>1999.5</v></c></row>
            <row r="3"><c r="A3"><v>46339</v></c><c r="C3"><v>50</v></c></row>
        </sheetData></worksheet>"""
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(shared.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(sheet.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        val t = Xlsx.read(bytes.inputStream())
        assertEquals(listOf("Date", "Item", "Amount"), t[0])
        assertEquals("Amazon & co", t[1][1])
        assertEquals("", t[2][1])
        val rows = Columns.rows(t.drop(1), Columns.guess(t[0]))
        assertEquals(LocalDate.of(2026, 11, 12), rows[0].date)
        assertEquals(199950L, rows[0].amountPaise)
    }
}
