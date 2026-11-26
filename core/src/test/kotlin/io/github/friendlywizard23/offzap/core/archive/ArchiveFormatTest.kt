package io.github.friendlywizard23.offzap.core.archive

import io.github.friendlywizard23.offzap.core.msgstore.Jid
import io.github.friendlywizard23.offzap.core.msgstore.WaPollOption
import io.github.friendlywizard23.offzap.core.msgstore.WaReaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ArchiveFormatTest {

    @Test
    fun fieldCodecRoundTripsAndNeutralizesSeparators() {
        val poll = FieldCodec.encodePoll(listOf(WaPollOption("Rome", 2), WaPollOption("Pa\u001Fris\u001E", 1)))
        val options = FieldCodec.decodePoll(poll)
        assertEquals(listOf("Rome" to 2, "Pa ris " to 1), options.map { it.name to it.votes })

        val vcard = "BEGIN:VCARD\nFN:Zed\nEND:VCARD"
        assertEquals(listOf(vcard), FieldCodec.decodeVcards(FieldCodec.encodeVcards(listOf(" ", vcard))))

        assertNull(FieldCodec.encodePoll(emptyList()))
        assertTrue(FieldCodec.decode(null).isEmpty())
        assertTrue(FieldCodec.decode("").isEmpty())
    }

    @Test
    fun reactionsKeepAuthorNamesButNotForOwnReactions() {
        val alice = Jid("15550001111", Jid.SERVER_USER)
        val encoded = FieldCodec.encodeReactions(
            listOf(WaReaction(false, alice, "👍", null), WaReaction(true, null, "❤️", null)),
        ) { "Alice" }
        val decoded = FieldCodec.decodeReactions(encoded)
        assertEquals(listOf("👍", "❤️"), decoded.map { it.emoji })
        assertEquals(listOf("Alice", null), decoded.map { it.sender })
        assertEquals(listOf(false, true), decoded.map { it.fromMe })
    }

    @Test
    fun ftsQueryQuotesPrefixTerms() {
        assertEquals("\"Hello*\" \"world*\"", FtsQuery.build("Hello, world!"))
        assertEquals("operators are searched as words", "\"OR*\" \"NEAR*\"", FtsQuery.build("OR NEAR"))
        assertEquals("\"x*\" \"y*\"", FtsQuery.build("x_y"))
        assertEquals("\"a*\"", FtsQuery.build("a a"))
        assertEquals("combining accents stay in the word", "\"e\u0301te\u0301*\"", FtsQuery.build("e\u0301te\u0301"))
        assertNull(FtsQuery.build("  ...  "))
        val many = (1..20).joinToString(" ") { "w$it" }
        assertEquals(12, FtsQuery.build(many)!!.split(' ').size)
    }

    @Test
    fun searchFallsBackToSubstringsWhereFullTextCannotHelp() {
        assertNull(SearchQuery.parse("   "))
        assertEquals("\"pizza*\"", (SearchQuery.parse(" pizza ") as SearchQuery.FullText).match)
        assertEquals("%東京%会い%", (SearchQuery.parse("東京 会い") as SearchQuery.Substring).pattern)
        assertEquals("emoji are not indexed", "%🎉%", (SearchQuery.parse("🎉") as SearchQuery.Substring).pattern)
        assertEquals("%50\\%東%", (SearchQuery.parse("50%東") as SearchQuery.Substring).pattern)
        assertEquals("a\\_b\\\\c", SearchQuery.escapeLike("a_b\\c"))
    }

    @Test
    fun manifestRoundTripsThroughText() {
        val manifest = ArchiveManifest(
            id = "0f1e2d3c",
            name = "Zoë's phone 🎉 = old",
            createdAt = 1700000000000L,
            appVersion = "1.0.0",
            sourceFileName = "msgstore.db.crypt15",
            sourceFormat = ArchiveManifest.SOURCE_CRYPT15,
            whatsappVersion = "2.24.1.6",
            deviceModel = null,
            schema = "MODERN",
            chats = 3,
            messages = 18L,
            people = 5,
            namedFromContacts = 2,
            contactsInCsv = 2,
            mediaExpected = 3,
            mediaVerified = 1,
            mediaUnverified = 1,
            mediaMismatched = 0,
            mediaMissing = 1,
            mediaBytes = 1234L,
            firstMessageAt = 1546300800000L,
            lastMessageAt = null,
            hasSourceCopy = true,
        )
        val out = ByteArrayOutputStream()
        manifest.withName("Renamed: Zoë's phone 🎉").write(out)
        val read = ArchiveManifest.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals("Renamed: Zoë's phone 🎉", read.name)
        assertEquals("0f1e2d3c", read.id)
        assertEquals(ArchiveManifest.CURRENT_FORMAT, read.formatVersion)
        assertEquals("2.24.1.6", read.whatsappVersion)
        assertNull(read.deviceModel)
        assertEquals(18L, read.messages)
        assertEquals(1, read.mediaMissing)
        assertEquals(1546300800000L, read.firstMessageAt)
        assertNull(read.lastMessageAt)
        assertTrue(read.hasSourceCopy)
    }

    @Test(expected = IllegalArgumentException::class)
    fun manifestWithoutIdIsRejected() {
        ArchiveManifest.read(ByteArrayInputStream("formatVersion=1\nname=x\n".toByteArray()))
    }

    @Test
    fun unknownStoredNamesFallBackSafely() {
        assertEquals(MediaState.MISMATCHED, MediaState.parse("MISMATCHED"))
        assertEquals(MediaState.NONE, MediaState.parse("SOMETHING_NEWER"))
        assertTrue(MediaState.MISMATCHED.isArchived)
    }
}
