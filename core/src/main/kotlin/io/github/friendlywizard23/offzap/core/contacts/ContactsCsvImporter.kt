package io.github.friendlywizard23.offzap.core.contacts

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** A person from the contacts CSV with every phone number listed for them. */
class CsvContact(val name: String, val phones: List<String>)

class ContactsCsvResult(
    val contacts: List<CsvContact>,
    /** Data rows in the file (excluding the header). */
    val rowCount: Int,
    /** Rows without a usable name or phone number. */
    val skippedRows: Int,
    val hasHeader: Boolean,
)

/**
 * Reads contacts exported as CSV by Google Contacts, Outlook, spreadsheets or other tools.
 *
 * With a header row, name and phone columns are recognised by their titles (Google's
 * "Phone 1 - Value", Outlook's "Mobile Phone", a simple "Name,Phone"…). Without one, each row's
 * phone-like fields are taken as numbers and the first other field as the name.
 */
object ContactsCsvImporter {
    private val FULL_NAME = setOf(
        "name", "full name", "fullname", "display name", "displayname", "contact name", "contact",
        "nome", "nome completo", "nombre", "nombre completo", "nom", "nom complet", "vollständiger name",
    )
    private val FIRST_NAME = setOf("first name", "firstname", "given name", "vorname", "prénom", "prenom")
    private val MIDDLE_NAME = setOf("middle name", "additional name", "middlename")
    private val LAST_NAME = setOf(
        "last name", "lastname", "family name", "surname", "cognome", "apellido", "apellidos", "nachname",
        "nom de famille",
    )
    private val FALLBACK_NAME = setOf(
        "nickname", "file as", "organization name", "organization 1 - name", "organisation name", "company",
        "organization", "azienda", "empresa", "firma", "société",
    )
    private val PHONE_WORDS = listOf(
        "phone", "mobile", "cell", "tel", "tél", "number", "numero", "número", "nummer", "handy", "whatsapp",
        "cellulare",
    )
    private val PHONE_EXCLUDED = listOf("label", "type", "fax", "phonetic")

    /** Separator Google Contacts uses for several values in one cell. */
    private const val MULTI_VALUE = ":::"

    fun parse(text: String): ContactsCsvResult {
        val rows = CsvParser.parse(text)
        if (rows.isEmpty()) return ContactsCsvResult(emptyList(), 0, 0, hasHeader = false)
        val header = rows[0].map { normalizeHeader(it) }
        val columns = Columns.detect(header)
        val headerRow = columns != null && rows[0].none { looksLikePhone(it) }
        val dataRows = if (headerRow) rows.drop(1) else rows
        val contacts = ArrayList<CsvContact>()
        var skipped = 0
        for (row in dataRows) {
            val contact = if (headerRow) columns!!.read(row) else readWithoutHeader(row)
            if (contact != null) contacts += contact else skipped++
        }
        return ContactsCsvResult(contacts, dataRows.size, skipped, headerRow)
    }

    /** Decodes CSV bytes: UTF-8 (with or without BOM), UTF-16 with BOM, else Windows-1252. */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xff
            val b1 = bytes[1].toInt() and 0xff
            if (b0 == 0xff && b1 == 0xfe) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xfe && b1 == 0xff) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            val legacy = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)
            String(bytes, legacy)
        }
        return text.removePrefix("\uFEFF")
    }

    private class Columns(
        val fullName: Int?,
        val first: Int?,
        val middle: Int?,
        val last: Int?,
        val fallback: List<Int>,
        val phones: List<Int>,
    ) {
        fun read(row: List<String>): CsvContact? {
            fun cell(index: Int?) = index?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
            val composed = listOfNotNull(cell(first), cell(middle), cell(last)).joinToString(" ").takeIf { it.isNotEmpty() }
            val name = cell(fullName) ?: composed ?: fallback.firstNotNullOfOrNull { cell(it) } ?: return null
            val numbers = phones.flatMap { index -> splitValues(row.getOrNull(index)) }.filter { digitCount(it) >= 3 }
            if (numbers.isEmpty()) return null
            return CsvContact(name, numbers.distinct())
        }

        companion object {
            fun detect(header: List<String>): Columns? {
                fun find(names: Set<String>) = header.indexOfFirst { it in names }.takeIf { it >= 0 }
                val phones = header.indices.filter { i ->
                    val h = header[i]
                    PHONE_WORDS.any { h.contains(it) } && PHONE_EXCLUDED.none { h.contains(it) }
                }
                val fullName = find(FULL_NAME)
                val first = find(FIRST_NAME)
                val middle = find(MIDDLE_NAME)
                val last = find(LAST_NAME)
                val fallback = header.indices.filter { header[it] in FALLBACK_NAME }
                if (phones.isEmpty()) return null
                if (fullName == null && first == null && last == null && fallback.isEmpty()) return null
                return Columns(fullName, first, middle, last, fallback, phones)
            }
        }
    }

    private fun readWithoutHeader(row: List<String>): CsvContact? {
        val phones = ArrayList<String>()
        var name: String? = null
        for (cell in row) {
            for (value in splitValues(cell)) {
                if (looksLikePhone(value)) phones += value else if (name == null) name = value
            }
        }
        if (name == null || phones.isEmpty()) return null
        return CsvContact(name, phones.distinct())
    }

    private fun splitValues(cell: String?): List<String> =
        cell?.split(MULTI_VALUE)?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun normalizeHeader(value: String): String =
        value.trim().trim('"').lowercase().replace(Regex("\\s+"), " ")

    /** Digits with optional "+", spaces, dashes, dots, slashes and parentheses; at least 6 digits. */
    fun looksLikePhone(value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) return false
        if (v.any { !(it.isDigit() || it in "+-()./ \u00a0") }) return false
        return digitCount(v) >= 6
    }

    private fun digitCount(value: String): Int = value.count { it in '0'..'9' }
}
