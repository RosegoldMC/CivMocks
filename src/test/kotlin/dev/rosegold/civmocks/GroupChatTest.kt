package dev.rosegold.civmocks

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GroupChatTest {
    private val channels = GroupChatChannels()
    private val sender = UUID.randomUUID()
    private val listener = UUID.randomUUID()
    private val outsider = UUID.randomUUID()
    private val online = listOf(sender, listener, outsider)

    @Test
    fun `plain group chat reaches sender and listeners once without public echo`() {
        channels.select(sender, "Builders")
        channels.select(listener, "builders")
        assertEquals(listOf(sender, listener), plainChatRecipients())
    }

    @Test
    fun `one-shot group delivery includes sender without switching their channel`() {
        channels.select(sender, "Builders")
        channels.select(listener, "Builders")
        channels.select(outsider, "Trädérs!")
        val (group, message) = assertNotNull(splitGroupChat("trädérs! hello from builders"))

        assertEquals("hello from builders", message)
        assertEquals(listOf(sender, outsider), recipients(group))
        assertEquals(listOf(sender, listener), plainChatRecipients())
    }

    @Test
    fun `one-shot group allows an unused group without joining it`() {
        assertEquals(listOf(sender), recipients("BrandNew"))
        assertNull(channels.selected(sender))
    }

    @Test
    fun `leaving clears selection so plain chat returns to public and group messages stop arriving`() {
        channels.select(sender, "Builders")
        channels.select(listener, "Builders")
        channels.leave(sender)

        assertEquals(online, plainChatRecipients())
        assertEquals(listOf(listener), recipients("Builders", sender = listener))
    }

    @Test
    fun `switching groups stops delivery from the previous channel`() {
        channels.select(listener, "Builders")
        channels.select(outsider, "Traders")
        channels.select(sender, "Builders")
        assertEquals(listOf(sender, listener), plainChatRecipients())
        channels.select(sender, "Traders")

        assertEquals(listOf(sender, outsider), plainChatRecipients())
        assertEquals(listOf(listener), recipients("Builders", sender = listener))
    }

    @Test
    fun `selection and leave do not require message arguments`() {
        assertNull(splitGroupChat(" "))
        assertEquals("Builders" to "", splitGroupChat("  Builders  "))
        assertEquals("Builders" to "hello  there", splitGroupChat("Builders   hello  there "))
    }

    @Test
    fun `group output preserves literal group names and messages`() {
        val line = groupLine("<red>", Component.text("builder"), Component.text("<green>hello"))
        assertEquals("[<red>] builder: <green>hello", PlainTextComponentSerializer.plainText().serialize(line))
    }

    private fun plainChatRecipients(): List<UUID> = channels.selected(sender)?.let(::recipients) ?: online

    private fun recipients(group: String, sender: UUID = this.sender): List<UUID> =
        online.filter { channels.hears(sender, group, it) }
}
