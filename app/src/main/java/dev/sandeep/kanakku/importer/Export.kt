package dev.sandeep.kanakku.importer

import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.util.Time
import java.io.OutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Entries as a sheet. The headers are ones the importer recognises, so an export can be imported back. */
object Export {
    val HEADER = listOf("Date", "Time", "Type", "Amount", "Payee", "Category", "Account", "Note", "Source")
    private const val AMOUNT_COL = 3
    private val DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    fun rows(expenses: List<Expense>, cats: List<Category>, accs: List<Account>): List<List<String>> = expenses.map { e ->
        val dt = Time.dateTime(e.timestamp)
        listOf(
            dt.format(DATE), dt.format(TIME),
            if (e.type == TxType.CREDIT) "Received" else "Spent",
            "%d.%02d".format(e.amountPaise / 100, e.amountPaise % 100),
            e.payee,
            cats.firstOrNull { it.id == e.categoryId }?.name.orEmpty(),
            accs.firstOrNull { it.id == e.accountId }?.displayName().orEmpty(),
            e.note,
            when (e.source) {
                Source.MANUAL -> "Typed"; Source.VOICE_AI, Source.VOICE_OFFLINE -> "Voice"; Source.SMS -> "SMS"
                Source.RECURRING -> "Recurring"; Source.IMPORT -> "Imported"
            },
        )
    }

    private val NUMBER = Regex("""-?\d+(\.\d+)?""")

    /**
     * Excel and Sheets run a cell that starts with = + - @ as a formula. A payee from a shared SMS
     * or an imported file could be one, so such text gets a leading ' (numbers are left alone).
     */
    fun noFormula(v: String): String =
        if (v.isNotEmpty() && v[0] in "=+-@\t\r" && !NUMBER.matches(v)) "'$v" else v

    fun csv(rows: List<List<String>>): String = buildString {
        append('﻿') // so Excel reads ₹ and Malayalam correctly
        (listOf(HEADER) + rows).forEach { r ->
            append(r.map(::noFormula).joinToString(",") { v -> if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v })
            append("\r\n")
        }
    }

    /** A plain .xlsx: one sheet, text cells inline, amounts as numbers. */
    fun xlsx(rows: List<List<String>>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Kanakku" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
            val sheet = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
            (listOf(HEADER) + rows).forEachIndexed { i, r ->
                sheet.append("<row r=\"${i + 1}\">")
                r.forEachIndexed { c, v ->
                    val ref = col(c) + (i + 1)
                    if (i > 0 && c == AMOUNT_COL && v.toDoubleOrNull() != null) sheet.append("<c r=\"$ref\"><v>$v</v></c>")
                    else sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>")
                }
                sheet.append("</row>")
            }
            sheet.append("</sheetData></worksheet>")
            put("xl/worksheets/sheet1.xml", sheet.toString())
        }
    }

    private fun col(i: Int): String { var n = i + 1; var s = ""; while (n > 0) { val m = (n - 1) % 26; s = ('A' + m) + s; n = (n - 1) / 26 }; return s }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it == '\r' || it >= ' ' }
}
