package dev.sandeep.kanakku.importer

import java.io.InputStream
import java.util.zip.ZipInputStream

/** A table read from a file: rows of cell text. Row 0 is not necessarily the header (see [Columns.findHeader]). */
typealias Table = List<List<String>>

/** Largest file Kanakku will import or restore. Years of entries fit in a few MB. */
const val MAX_FILE_BYTES = 20 * 1024 * 1024
/** Largest single part of an .xlsx, after unzipping, so a tiny "zip bomb" can't use up memory. */
const val MAX_ZIP_ENTRY_BYTES = 50 * 1024 * 1024

/** Reads at most [max] bytes, and refuses anything bigger rather than running out of memory. */
fun InputStream.readCapped(max: Int, what: String = "This file"): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        require(total <= max) { "$what is too big to import (over ${max / (1024 * 1024)} MB)." }
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** Quote-aware CSV. Detects `,` `;` or tab as the separator from the first lines. */
object Csv {
    fun parse(text: String): Table {
        val body = text.removePrefix("\uFEFF")
        val sample = body.lineSequence().take(10).joinToString("\n")
        val sep = listOf(',', ';', '\t').maxBy { c -> sample.count { it == c } }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < body.length) {
            val ch = body[i]
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < body.length && body[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(ch)
            } else when (ch) {
                '"' -> quoted = true
                sep -> { row += cell.toString().trim(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString().trim(); cell.clear(); rows += row; row = mutableListOf() }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString().trim(); rows += row }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }
}

/**
 * Minimal .xlsx reader: the first worksheet's cell values as text. Numbers stay as written
 * (dates come through as Excel serial numbers; [Dates] understands those).
 */
object Xlsx {
    fun read(input: InputStream): Table {
        var shared = emptyList<String>()
        val sheets = sortedMapOf<String, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == "xl/sharedStrings.xml" -> shared = sharedStrings(zip.readCapped(MAX_ZIP_ENTRY_BYTES, "This Excel file").decodeToString())
                    e.name.startsWith("xl/worksheets/sheet") && e.name.endsWith(".xml") -> sheets[e.name] = zip.readCapped(MAX_ZIP_ENTRY_BYTES, "This Excel file").decodeToString()
                }
            }
        }
        val first = sheets.entries.minByOrNull { it.key.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }?.value
            ?: throw IllegalArgumentException("No sheet found in this Excel file")
        return sheet(first, shared)
    }

    private val SI = Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
    private val T = Regex("<t(?:\\s[^>]*)?>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
    private val ROW = Regex("<row\\b[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
    private val CELL = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private val REF = Regex("\\br=\"([A-Z]+)\\d+\"")
    private val TYPE = Regex("\\bt=\"(\\w+)\"")
    private val V = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)

    internal fun sharedStrings(xml: String): List<String> =
        SI.findAll(xml).map { si -> T.findAll(si.groupValues[1]).joinToString("") { unescape(it.groupValues[1]) } }.toList()

    internal fun sheet(xml: String, shared: List<String>): Table = ROW.findAll(xml).map { r ->
        val cells = sortedMapOf<Int, String>()
        var next = 0
        CELL.findAll(r.groupValues[1]).forEach { c ->
            val attrs = c.groupValues[1]
            val inner = c.groupValues[2]
            val col = REF.find(attrs)?.groupValues?.get(1)?.let(::colIndex) ?: next
            next = col + 1
            val v = V.find(inner)?.groupValues?.get(1)?.let(::unescape)
            cells[col] = when (TYPE.find(attrs)?.groupValues?.get(1)) {
                "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                "inlineStr" -> T.findAll(inner).joinToString("") { unescape(it.groupValues[1]) }
                "b" -> if (v == "1") "TRUE" else "FALSE"
                else -> v ?: ""
            }.trim()
        }
        if (cells.isEmpty()) emptyList() else List(cells.lastKey() + 1) { cells[it] ?: "" }
    }.filter { row -> row.any { it.isNotBlank() } }.toList()

    private fun colIndex(letters: String) = letters.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }.replace("&amp;", "&")
}
