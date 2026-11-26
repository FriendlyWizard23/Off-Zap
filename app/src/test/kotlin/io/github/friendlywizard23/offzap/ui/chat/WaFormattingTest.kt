package io.github.friendlywizard23.offzap.ui.chat

import io.github.friendlywizard23.offzap.ui.chat.WaFormatting.Style
import org.junit.Assert.assertEquals
import org.junit.Test

class WaFormattingTest {
    private fun spans(f: WaFormatting.Formatted) = f.spans.map { Triple(it.start, it.end, it.style) }

    @Test
    fun removesMarkersAndReturnsStyles() {
        val f = WaFormatting.parse("~strike~ and _it_ and *bold*")
        assertEquals("strike and it and bold", f.text)
        assertEquals(
            listOf(Triple(0, 6, Style.STRIKETHROUGH), Triple(11, 13, Style.ITALIC), Triple(18, 22, Style.BOLD)),
            spans(f),
        )
    }

    @Test
    fun nestsStylesAndReadsMonospace() {
        val nested = WaFormatting.parse("*bold _italic_*")
        assertEquals("bold italic", nested.text)
        assertEquals(listOf(Triple(5, 11, Style.ITALIC), Triple(0, 11, Style.BOLD)), spans(nested))

        val code = WaFormatting.parse("run ```a*b*c``` now")
        assertEquals("run a*b*c now", code.text)
        assertEquals(listOf(Triple(4, 9, Style.MONOSPACE)), spans(code))
    }

    @Test
    fun leavesOrdinaryTextAlone() {
        for (text in listOf("2*3*4", "snake_case_name", "* item", "x *y*z", "*not\nclosed*", "a ** b")) {
            val f = WaFormatting.parse(text)
            assertEquals(text, f.text)
            assertEquals(text, emptyList<Triple<Int, Int, Style>>(), spans(f))
        }
    }
}

class VCardsTest {
    @Test
    fun readsNameAndPhonesFromWhatsAppVCard() {
        val card = VCards.parse(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Example;Alice;;;\r\nFN:Alice\r\n  Example\r\n" +
                "item1.TEL;waid=15551234567:+1 555-123-4567\r\nitem1.X-ABLabel:Mobile\r\n" +
                "TEL;TYPE=HOME:+44 20 7946 0000\r\nEND:VCARD",
        )
        assertEquals("Alice Example", card.name)
        assertEquals(listOf("+1 555-123-4567", "+44 20 7946 0000"), card.phones)
    }

    @Test
    fun unescapesValues() {
        assertEquals("Smith, John", VCards.parse("BEGIN:VCARD\nFN:Smith\\, John\nEND:VCARD").name)
    }
}
