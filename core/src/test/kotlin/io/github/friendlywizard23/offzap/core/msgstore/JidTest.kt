package io.github.friendlywizard23.offzap.core.msgstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JidTest {
    @Test
    fun parsesAndStripsDeviceSuffixes() {
        val user = Jid.parse("15551234567@s.whatsapp.net")!!
        assertEquals("15551234567", user.phoneDigits)
        assertEquals(user, Jid.parse("15551234567:12@s.whatsapp.net"))
        assertEquals(user, Jid.parse("15551234567.0:3@s.whatsapp.net"))
        assertEquals(user, Jid.of("15551234567", "s.whatsapp.net"))
        assertEquals("15551234567", Jid.of("15551234567", "c.us")!!.phoneDigits)
        assertEquals("15551234567@s.whatsapp.net", user.raw)

        val group = Jid.parse("15551234567-1400000000@g.us")!!
        assertTrue(group.isGroup)
        assertEquals("15551234567-1400000000", group.user)
        assertNull(group.phoneDigits)

        assertNull(Jid.parse("  "))
        assertNull(Jid.of(null, null))
        assertNull("too short for a phone number", Jid("1234", Jid.SERVER_USER).phoneDigits)
        assertNull(Jid.parse("987654321@lid")!!.phoneDigits)
    }

    @Test
    fun classifiesChats() {
        assertEquals(ChatKind.INDIVIDUAL, ChatKind.of(Jid.parse("15551234567@s.whatsapp.net")))
        assertEquals(ChatKind.INDIVIDUAL, ChatKind.of(Jid.parse("987654321@lid")))
        assertEquals(ChatKind.GROUP, ChatKind.of(Jid.parse("1-2@g.us")))
        assertEquals(ChatKind.STATUS, ChatKind.of(Jid.parse("status@broadcast")))
        assertEquals(ChatKind.BROADCAST, ChatKind.of(Jid.parse("1400000000@broadcast")))
        assertEquals(ChatKind.CHANNEL, ChatKind.of(Jid.parse("1200000000@newsletter")))
        assertEquals(ChatKind.OTHER, ChatKind.of(Jid.parse("-1")))
        assertEquals(ChatKind.OTHER, ChatKind.of(null))
    }
}
