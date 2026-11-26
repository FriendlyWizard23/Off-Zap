package io.github.friendlywizard23.offzap.core.contacts

import io.github.friendlywizard23.offzap.core.msgstore.Jid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsTest {

    @Test
    fun csvParserHandlesQuotesNewlinesAndDelimiters() {
        val rows = CsvParser.parse("\uFEFFa,\"b \"\"quoted\"\"\nline\",c\r\n\r\nd,e,f")
        assertEquals(listOf(listOf("a", "b \"quoted\"\nline", "c"), listOf("d", "e", "f")), rows)
        assertEquals(';', CsvParser.detectDelimiter("\"x;y\";1,5;2"))
        assertEquals('\t', CsvParser.detectDelimiter("Name\tPhone\n"))
    }

    @Test
    fun importsGoogleContactsExports() {
        val csv = """
            First Name,Middle Name,Last Name,Phonetic First Name,Nickname,Phone 1 - Label,Phone 1 - Value,Phone 2 - Label,Phone 2 - Value
            Anna,,Rossi,,,Mobile,+39 333 111 2222 ::: 06 1234 5678,Work,"+39 02 9876 5432"
            ,,,,,Mobile,+1 555 000 1111,,
            ,,,,Bobby,Mobile,+1 555 000 2222,,
            Solo,,,,,,,,
        """.trimIndent()
        val result = ContactsCsvImporter.parse(csv)
        assertTrue(result.hasHeader)
        assertEquals(4, result.rowCount)
        assertEquals(2, result.skippedRows)
        val anna = result.contacts.first()
        assertEquals("Anna Rossi", anna.name)
        assertEquals(listOf("+39 333 111 2222", "06 1234 5678", "+39 02 9876 5432"), anna.phones)
        assertEquals("nickname is used when there is no name", "Bobby", result.contacts[1].name)
    }

    @Test
    fun importsOutlookAndSimpleExports() {
        val outlook = ContactsCsvImporter.parse(
            "First Name,Last Name,Business Fax,Mobile Phone\nCarla,Bianchi,+39 02 1111 1111,333 222 3333\n",
        )
        assertEquals(listOf("333 222 3333"), outlook.contacts.single().phones)
        val simple = ContactsCsvImporter.parse("Name;Telefono\nDario;+39 345 000 1111\n")
        assertEquals("Dario", simple.contacts.single().name)
    }

    @Test
    fun importsFilesWithoutHeader() {
        val result = ContactsCsvImporter.parse("\"Rossi; Mario\";+39 333 444 5555\nLuigi;0039 333 666 7777\n")
        assertFalse(result.hasHeader)
        assertEquals(listOf("Rossi; Mario", "Luigi"), result.contacts.map { it.name })
        assertEquals(listOf("0039 333 666 7777"), result.contacts[1].phones)
    }

    @Test
    fun decodesCommonEncodings() {
        assertEquals("José", ContactsCsvImporter.decode(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + "José".toByteArray()))
        assertEquals("José", ContactsCsvImporter.decode(byteArrayOf(0x4a, 0x6f, 0x73, 0xe9.toByte())))
        assertEquals("Zoë", ContactsCsvImporter.decode(byteArrayOf(0xff.toByte(), 0xfe.toByte()) + "Zoë".toByteArray(Charsets.UTF_16LE)))
        assertTrue(ContactsCsvImporter.looksLikePhone("+1 (555) 000-1111"))
        assertFalse(ContactsCsvImporter.looksLikePhone("12345"))
        assertFalse(ContactsCsvImporter.looksLikePhone("Room 1234567"))
    }

    @Test
    fun normalizesNumbersToWhatsAppForm() {
        val italy = PhoneMatcher("IT")
        assertEquals("393331112222", italy.normalize("333 111 2222"))
        assertEquals("390612345678", italy.normalize("06 1234 5678"))
        assertEquals("447700900123", italy.normalize("0044 7700 900123"))
        assertEquals("15550001111", italy.normalize("+1 (555) 000-1111"))
        assertNull(italy.normalize("12"))
        assertNull(italy.normalize("call me"))
        assertEquals("+39 333 111 2222", italy.formatInternational("393331112222"))
        assertEquals(listOf("5511912345678", "551112345678"), PhoneMatcher.variants("5511912345678"))
        assertEquals(listOf("551112345678", "5511912345678"), PhoneMatcher.variants("551112345678"))
    }

    @Test
    fun infersTheMostCommonCountry() {
        assertEquals("IT", PhoneMatcher.inferRegion(listOf("393331112222", "393334445555", "15550001111"), "US"))
        assertEquals("DE", PhoneMatcher.inferRegion(emptyList(), "de"))
        assertEquals(PhoneMatcher.UNKNOWN_REGION, PhoneMatcher.inferRegion(emptyList(), null))
    }

    @Test
    fun contactBookMatchesExactNumbersThenUniqueSuffixes() {
        // Numbers saved without a country code, interpreted with the wrong default region.
        val us = PhoneMatcher("US")
        val book = ContactBook.build(
            listOf(
                CsvContact("Anna", listOf("333 111 2222")),
                CsvContact("Twin A", listOf("+39 333 999 8888")),
                CsvContact("Twin B", listOf("+44 333 999 8888")),
                CsvContact("Brazil", listOf("+55 11 91234 5678")),
            ),
            us,
        )
        assertEquals("Anna", book.nameFor("13331112222"))
        assertEquals("suffix match across country codes", "Anna", book.nameFor("393331112222"))
        assertEquals("Twin A", book.nameFor("393339998888"))
        assertNull("ambiguous suffixes never guess", book.nameFor("493339998888"))
        assertEquals("old Brazilian number without the extra 9", "Brazil", book.nameFor("551112345678"))
        assertNull(ContactBook.EMPTY.nameFor("393331112222"))
    }

    @Test
    fun resolvesDisplayNames() {
        val matcher = PhoneMatcher("IT")
        val names = NameResolver(ContactBook.build(listOf(CsvContact("Anna", listOf("333 111 2222"))), matcher), matcher)
        assertEquals("Anna", names.displayName(Jid("393331112222", Jid.SERVER_USER), "ignored"))
        assertEquals("~Dora", names.displayName(Jid("123", Jid.SERVER_LID), "Dora"))
        assertEquals(NameResolver.UNKNOWN, names.displayName(Jid("123", Jid.SERVER_LID), null))
        assertEquals("+44 7700 900123", names.displayName(Jid("447700900123", Jid.SERVER_USER), null))
    }
}
