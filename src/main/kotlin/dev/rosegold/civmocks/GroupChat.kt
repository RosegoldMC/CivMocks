@file:Suppress("DEPRECATION")

package dev.rosegold.civmocks

import io.papermc.paper.event.player.ChatEvent
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.java.JavaPlugin
import java.util.UUID

object GroupChat {
    fun register(plugin: JavaPlugin) {
        val chat = GroupChatListener()
        plugin.server.pluginManager.registerEvents(chat, plugin)
        requireNotNull(plugin.getCommand("g")).setExecutor { sender, _, _, args ->
            if (sender !is Player) return@setExecutor false
            chat.groupCommand(sender, args.joinToString(" "))
            true
        }
        requireNotNull(plugin.getCommand("local")).setExecutor { sender, _, _, args ->
            if (sender !is Player) return@setExecutor false
            chat.localCommand(sender, args.joinToString(" ").trim())
            true
        }
    }
}

private class GroupChatListener : Listener {
    private val channels = GroupChatChannels()

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onChat(event: ChatEvent) {
        val player = event.player
        val group = channels.selected(player.uniqueId) ?: return
        event.isCancelled = true
        sendToGroup(player, group, event.message())
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) = channels.leave(event.player.uniqueId)

    fun groupCommand(player: Player, input: String) {
        val (group, message) = splitGroupChat(input) ?: return localCommand(player, "")
        if (message.isEmpty()) {
            channels.select(player.uniqueId, group)
            player.sendMessage(Component.text("You are now chatting in group $group."))
            return
        }
        sendToGroup(player, group, Component.text(message))
    }

    private fun sendToGroup(player: Player, group: String, message: Component) {
        val line = groupLine(group, player.displayName(), message)
        for (recipient in player.server.onlinePlayers) {
            if (channels.hears(player.uniqueId, group, recipient.uniqueId)) recipient.sendMessage(line)
        }
    }

    fun localCommand(player: Player, message: String) {
        if (message.isEmpty()) {
            channels.leave(player.uniqueId)
            player.sendMessage(Component.text("You are now in local chat."))
            return
        }
        val line = Component.translatable("chat.type.text", player.displayName(), Component.text(message))
        for (recipient in player.server.onlinePlayers) recipient.sendMessage(line)
    }
}

internal fun groupLine(group: String, displayName: Component, message: Component): Component =
    Component.text("[$group] ").append(displayName).append(Component.text(": ")).append(message)

internal fun splitGroupChat(input: String): Pair<String, String>? {
    val arguments = input.trim()
    val group = arguments.substringBefore(' ')
    if (group.isEmpty()) return null
    return group to arguments.substringAfter(' ', "").trimStart()
}

internal class GroupChatChannels {
    private val selected = mutableMapOf<UUID, String>()

    fun select(player: UUID, group: String) {
        selected[player] = group
    }

    fun leave(player: UUID) {
        selected.remove(player)
    }

    fun selected(player: UUID): String? = selected[player]

    fun hears(sender: UUID, channel: String, recipient: UUID): Boolean =
        sender == recipient || selected(recipient)?.lowercase() == channel.lowercase()
}
