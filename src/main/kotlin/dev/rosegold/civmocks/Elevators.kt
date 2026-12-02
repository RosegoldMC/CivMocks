package dev.rosegold.civmocks

import com.destroystokyo.paper.event.player.PlayerJumpEvent
import com.destroystokyo.paper.event.server.ServerTickEndEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerToggleSneakEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.util.BlockVector
import java.util.UUID

object Elevators {
    fun register(plugin: JavaPlugin) {
        val controls = ElevatorControls(plugin)
        plugin.server.pluginManager.registerEvents(controls, plugin)
        requireNotNull(plugin.getCommand("elevator")).setExecutor { sender, _, _, args ->
            if (sender !is Player || args.size != 2 || !args[0].equals("mode", ignoreCase = true)) {
                return@setExecutor false
            }
            val mode = ElevatorMode.fromName(args[1]) ?: return@setExecutor false
            controls.setMode(sender, mode)
            true
        }
    }
}

private class ElevatorControls(plugin: JavaPlugin) : Listener {
    private val modeKey = NamespacedKey(plugin, "elevator_mode")
    private val rightClicks = ElevatorRightClicks()

    fun setMode(player: Player, mode: ElevatorMode) {
        player.persistentDataContainer.set(modeKey, PersistentDataType.STRING, mode.serializedName)
        player.sendMessage(Component.text("Elevator mode: ${mode.serializedName}"))
    }

    private fun mode(player: Player): ElevatorMode =
        ElevatorMode.fromName(player.persistentDataContainer.get(modeKey, PersistentDataType.STRING)) ?: ElevatorMode.JUMP

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onJump(event: PlayerJumpEvent) {
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR || mode(player) != ElevatorMode.JUMP) return
        val source = event.from.block.getRelative(BlockFace.DOWN)
        val target = destination(player, source, ElevatorDirection.UP, ElevatorMode.JUMP) ?: return
        val at = player.location
        // Canceling the jump and teleporting next tick might help chaining upstream. Match deployed Civ elevators for now.
        travel(player, source, target, at.yaw, at.pitch)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onSneak(event: PlayerToggleSneakEvent) {
        val player = event.player
        if (!event.isSneaking || player.gameMode == GameMode.SPECTATOR || mode(player) != ElevatorMode.JUMP) return
        val at = player.location
        val source = at.block.getRelative(BlockFace.DOWN)
        val target = destination(player, source, ElevatorDirection.DOWN, ElevatorMode.JUMP) ?: return
        travel(player, source, target, at.yaw, at.pitch)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onInteract(event: PlayerInteractEvent) {
        val direction = when (event.action) {
            Action.RIGHT_CLICK_BLOCK -> ElevatorDirection.UP
            Action.LEFT_CLICK_BLOCK -> ElevatorDirection.DOWN
            else -> return
        }
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR || mode(player) != ElevatorMode.CLICK) return
        val clicked = event.clickedBlock ?: return
        val at = player.location
        val source = at.block.getRelative(BlockFace.DOWN)
        if (clicked != source || source.type != Material.LODESTONE) return
        if (direction == ElevatorDirection.UP &&
            !rightClicks.first(player.uniqueId, clicked.world.uid, BlockVector(clicked.x, clicked.y, clicked.z))
        ) return
        val target = destination(player, source, direction, ElevatorMode.CLICK) ?: return
        travel(player, source, target, at.yaw, at.pitch)
    }

    @EventHandler
    fun onTickEnd(event: ServerTickEndEvent) = rightClicks.clear()

    private fun destination(player: Player, source: Block, direction: ElevatorDirection, mode: ElevatorMode): Block? {
        val world = source.world
        if (source.y !in world.minHeight until world.maxHeight || source.type != Material.LODESTONE) return null
        val floor = elevatorFloor(source.y, direction, world.minHeight, world.maxHeight, { y ->
            world.getBlockAt(source.x, y, source.z).type
        })
        if (floor == null) {
            player.sendMessage(Component.text(direction.failureMessage(mode), NamedTextColor.RED))
            return null
        }
        return world.getBlockAt(source.x, floor, source.z)
    }

    private fun travel(player: Player, source: Block, target: Block, yaw: Float, pitch: Float) {
        val landing = Location(target.world, target.x + 0.5, target.y + 1.02, target.z + 0.5, yaw, pitch)
        if (!player.teleport(landing)) return
        source.world.playSound(source.location, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.MASTER, 1.0f, 8.0f)
        player.playSound(landing, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.MASTER, 1.0f, 8.0f)
    }
}

internal enum class ElevatorMode(val serializedName: String) {
    JUMP("jump"), CLICK("click");

    companion object {
        fun fromName(value: String?): ElevatorMode? = entries.firstOrNull { it.serializedName == value }
    }
}

internal enum class ElevatorDirection(val step: Int, private val word: String) {
    UP(1, "up"), DOWN(-1, "down");

    fun failureMessage(mode: ElevatorMode): String {
        val alternative = when (mode) {
            ElevatorMode.JUMP -> if (this == UP) "Sneak to teleport down" else "Jump to teleport up"
            ElevatorMode.CLICK -> if (this == UP) "Left click to teleport down" else "Right click to teleport up"
        }
        return "No lodestone block to teleport you $word to. $alternative instead."
    }
}

internal fun elevatorFloor(
    sourceY: Int,
    direction: ElevatorDirection,
    minY: Int,
    maxYExclusive: Int,
    materialAt: (Int) -> Material,
    isSolid: (Material) -> Boolean = Material::isSolid,
): Int? {
    fun blocksMotion(y: Int): Boolean = y < maxYExclusive && isSolid(materialAt(y))

    var candidate = sourceY + direction.step
    while (candidate > minY && candidate < maxYExclusive) {
        if (materialAt(candidate) == Material.LODESTONE && !blocksMotion(candidate + 1) && !blocksMotion(candidate + 2)) {
            return candidate
        }
        candidate += direction.step
    }
    return null
}

internal class ElevatorRightClicks {
    private val seen = mutableSetOf<Triple<UUID, UUID, BlockVector>>()

    fun first(player: UUID, world: UUID, pos: BlockVector): Boolean = seen.add(Triple(player, world, pos))

    fun clear() = seen.clear()
}
