package io.github.friendlywizard23.offzap.core.msgstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageTextTest {
    private val anna = Jid("111", Jid.SERVER_USER)
    private val bruno = Jid("222", Jid.SERVER_USER)
    private val carla = Jid("333", Jid.SERVER_USER)
    private val people = mapOf("111" to "Anna", "222" to "Bruno", "333" to "Carla")
    private val names = NameLookup { jid, _ -> people[jid.user] ?: jid.user }

    private fun event(
        action: Int?,
        actor: Jid? = null,
        actorIsMe: Boolean = false,
        participants: List<Jid> = emptyList(),
        text: String? = null,
        oldValue: String? = null,
        ephemeralSeconds: Long? = null,
        blocked: Boolean? = null,
        numberChangeOld: Jid? = null,
        numberChangeNew: Jid? = null,
        deviceChange: Boolean = false,
        verifiedBusinessName: String? = null,
    ): String? = SystemEventFormatter.format(
        WaSystemEvent(
            action = action,
            actor = actor,
            actorLidName = null,
            actorIsMe = actorIsMe,
            participants = participants,
            participantLidNames = participants.map { null },
            text = text,
            oldValue = oldValue,
            ephemeralSeconds = ephemeralSeconds,
            blocked = blocked,
            numberChangeOld = numberChangeOld,
            numberChangeNew = numberChangeNew,
            deviceChange = deviceChange,
            verifiedBusinessName = verifiedBusinessName,
        ),
        names,
    )

    @Test
    fun formatsGroupEvents() {
        val f = SystemEventFormatter
        assertEquals("Anna changed the group name from \"Old\" to \"New\"", event(f.SUBJECT_CHANGED, anna, text = "New", oldValue = "Old"))
        assertEquals("You changed the group name to \"New\"", event(f.SUBJECT_CHANGED, actorIsMe = true, text = "New"))
        assertEquals("Anna created group \"Trip\"", event(f.GROUP_CREATED, anna, text = "Trip"))
        assertEquals("Anna added Bruno and Carla", event(f.ADDED, anna, participants = listOf(bruno, carla)))
        assertEquals("Bruno joined", event(f.ADDED, bruno, participants = listOf(bruno)))
        assertEquals("Bruno joined", event(f.ADDED, participants = listOf(bruno)))
        assertEquals("Bruno left", event(f.LEFT, participants = listOf(bruno)))
        assertEquals("You removed Carla", event(f.REMOVED, actorIsMe = true, participants = listOf(carla)))
        assertEquals("Bruno and Carla were removed", event(f.REMOVED, participants = listOf(bruno, carla)))
        assertEquals("Bruno is now an admin", event(f.PROMOTED, anna, participants = listOf(bruno)))
        assertEquals("You're now an admin", event(f.PROMOTED, actorIsMe = true))
        assertEquals("Only admins can send messages in this group", event(f.ANNOUNCEMENT_MODE, anna, text = "true"))
        assertNull(event(f.ANNOUNCEMENT_MODE, anna, text = "maybe"))
        assertNull("unknown actions are hidden rather than guessed", event(9999, anna))
    }

    @Test
    fun formatsPrivacyAndNumberEvents() {
        val f = SystemEventFormatter
        assertEquals(
            "Anna turned on disappearing messages: new messages disappear after 7 days",
            event(f.DISAPPEARING_SETTING, anna, ephemeralSeconds = 604_800),
        )
        assertEquals("Anna turned off disappearing messages", event(f.DISAPPEARING_SETTING, anna, ephemeralSeconds = 0))
        assertEquals("New messages in this chat disappear after 1 day", event(f.DEFAULT_TIMER, text = "86400"))
        assertEquals("Messages and calls are end-to-end encrypted.", event(f.ENCRYPTION_NOTICE))
        assertEquals(
            "This chat is with the business account \"Shop\". Messages and calls are end-to-end encrypted.",
            event(f.ENCRYPTION_NOTICE, verifiedBusinessName = "Shop"),
        )
        assertEquals("Bruno changed their phone number to 555", event(null, numberChangeOld = bruno, numberChangeNew = Jid("555", Jid.SERVER_USER)))
        assertEquals("You blocked this contact", event(null, blocked = true))
        assertEquals("Your security code with Anna changed", event(null, participants = listOf(anna), deviceChange = true))
    }

    @Test
    fun joinsNamesAndDurations() {
        assertNull(SystemEventFormatter.joinNames(emptyList()))
        assertEquals("A", SystemEventFormatter.joinNames(listOf("A")))
        assertEquals("A, B and C", SystemEventFormatter.joinNames(listOf("A", "B", "C")))
        assertEquals("A, B, C and 1 other", SystemEventFormatter.joinNames(listOf("A", "B", "C", "D")))
        assertEquals("A, B, C and 2 others", SystemEventFormatter.joinNames(listOf("A", "B", "C", "D", "E")))
        assertEquals("1 day", SystemEventFormatter.duration(86_400))
        assertEquals("2 hours", SystemEventFormatter.duration(7_200))
        assertEquals("2 minutes", SystemEventFormatter.duration(120))
        assertEquals("90 seconds", SystemEventFormatter.duration(90))
    }

    @Test
    fun summarizesMessagesForPreviews() {
        fun summary(kind: MessageKind, text: String? = null, file: String? = null, seconds: Int? = null, call: WaCall? = null, system: String? = null) =
            MessagePreview.summary(kind, text, file, seconds, call, system)
        assertEquals("hello", summary(MessageKind.TEXT, "  \n hello  \nsecond line"))
        assertEquals("📷 Holiday", summary(MessageKind.IMAGE, "Holiday"))
        assertEquals("📷 Photo", summary(MessageKind.IMAGE))
        assertEquals("🎤 Voice message (0:12)", summary(MessageKind.VOICE, seconds = 12))
        assertEquals("📄 notes.pdf", summary(MessageKind.DOCUMENT, file = "notes.pdf"))
        assertEquals("📞 Video call · 2:05", summary(MessageKind.CALL, call = WaCall(video = true, durationSeconds = 125, fromMe = true)))
        assertEquals("📞 Missed voice call", summary(MessageKind.CALL, call = WaCall(video = false, durationSeconds = 0, fromMe = false)))
        assertEquals("📞 Unanswered voice call", summary(MessageKind.CALL, call = WaCall(video = false, durationSeconds = 0, fromMe = true)))
        assertEquals("Anna left", summary(MessageKind.SYSTEM, system = "Anna left"))
        assertEquals("🚫 This message was deleted", summary(MessageKind.DELETED, "secret"))
        assertEquals("1:02:03", MessagePreview.duration(3_723))
        assertEquals("12:30", MessagePreview.duration(750))
    }
}
