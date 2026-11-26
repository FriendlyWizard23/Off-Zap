package io.github.friendlywizard23.offzap.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightsTest {
    @Test
    fun parseSnippetRemovesMarksAndKeepsRanges() {
        val h = Highlights.parseSnippet("…say \u0002hello\u0003 to the \u0002world\u0003")
        assertEquals("…say hello to the world", h.text)
        assertEquals(listOf(5..9, 18..22), h.ranges)
    }

    @Test
    fun parseSnippetIgnoresEmptyAndUnbalancedMarks() {
        val h = Highlights.parseSnippet("a\u0002\u0003b\u0003c")
        assertEquals("abc", h.text)
        assertEquals(emptyList<IntRange>(), h.ranges)
    }

    @Test
    fun findIgnoresCaseAndMergesOverlaps() {
        assertEquals(listOf(0..4, 6..10), Highlights.find("Hello hello", listOf("hello")).ranges)
        assertEquals(listOf(0..3), Highlights.find("aaaa", listOf("aa", "aaa")).ranges)
    }

    @Test
    fun termsDropPunctuationButKeepEmoji() {
        assertEquals(listOf("Hello", "world", "😀"), Highlights.terms("  \"Hello,\" world!!  😀 "))
    }

    @Test
    fun excerptStartsAtAWordBeforeTheMatch() {
        val h = Highlights.excerpt(
            "one two three four five lorem ipsum target end",
            listOf("target"),
            length = 30,
            before = 14,
        )
        assertEquals("…lorem ipsum target end", h.text)
        assertEquals(listOf(13..18), h.ranges)
    }

    @Test
    fun excerptCutsTheEndAndFlattensLines() {
        val cut = Highlights.excerpt("target " + "x".repeat(200), listOf("target"), length = 20)
        assertEquals("target " + "x".repeat(13) + "…", cut.text)
        assertEquals(listOf(0..5), cut.ranges)

        val flat = Highlights.excerpt("line one\nline two", listOf("two"))
        assertEquals("line one line two", flat.text)
        assertEquals(listOf(14..16), flat.ranges)
    }

    @Test
    fun excerptWithoutMatchShowsTheStart() {
        val h = Highlights.excerpt("Just some text", listOf("zzz"))
        assertEquals("Just some text", h.text)
        assertEquals(emptyList<IntRange>(), h.ranges)
    }

    @Test
    fun excerptNeverSplitsSurrogatePairs() {
        val start = Highlights.excerpt("😀😀😀😀😀target", listOf("target"), before = 5)
        assertEquals("…😀😀target", start.text)
        assertEquals(listOf(5..10), start.ranges)

        val end = Highlights.excerpt("target😀😀😀", listOf("target"), length = 7)
        assertEquals("target…", end.text)
    }

    @Test
    fun prefixedMovesRanges() {
        val h = Highlights.prefixed("📷 ", Highlighted("photo", listOf(0..4)))
        assertEquals("📷 photo", h.text)
        assertEquals(listOf(3..7), h.ranges)
    }
}
