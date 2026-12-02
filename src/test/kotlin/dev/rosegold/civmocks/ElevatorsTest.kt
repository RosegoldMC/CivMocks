package dev.rosegold.civmocks

import org.bukkit.Material
import org.bukkit.util.BlockVector
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ElevatorsTest {
    private val sourceY = 10
    private val column = mutableMapOf<Int, Material>()
    private val solid = setOf(Material.LODESTONE, Material.STONE, Material.IRON_BARS, Material.OAK_TRAPDOOR)

    private fun search(direction: ElevatorDirection, minY: Int = -64, maxY: Int = 320): Int? =
        elevatorFloor(sourceY, direction, minY, maxY, { y ->
            check(y in minY until maxY) { "Read outside the build height: $y" }
            column[y] ?: Material.AIR
        }, solid::contains)

    private fun pad(vararg offsets: Int) {
        for (offset in offsets) column[sourceY + offset] = Material.LODESTONE
    }

    @Test
    fun `choose the nearest usable pad in each direction through intervening stone`() {
        pad(-12, -8, 8, 12)
        column[sourceY + 3] = Material.STONE
        column[sourceY - 3] = Material.STONE
        assertEquals(sourceY + 8, search(ElevatorDirection.UP))
        assertEquals(sourceY - 8, search(ElevatorDirection.DOWN))
    }

    @Test
    fun `skip solid feet or head space but allow water`() {
        pad(4, 8, 12, 16)
        column[sourceY + 5] = Material.STONE
        column[sourceY + 10] = Material.STONE
        column[sourceY + 13] = Material.WATER
        column[sourceY + 14] = Material.WATER
        assertEquals(sourceY + 12, search(ElevatorDirection.UP))
    }

    @Test
    fun `skip floors with solid materials even if their shape leaves space`() {
        pad(-4, -8, -12)
        column[sourceY - 3] = Material.IRON_BARS
        column[sourceY - 6] = Material.OAK_TRAPDOOR
        assertEquals(sourceY - 12, search(ElevatorDirection.DOWN))
    }

    @Test
    fun `a column without lodestones has no destination`() {
        column[sourceY - 4] = Material.STONE
        column[sourceY + 4] = Material.STONE
        assertNull(search(ElevatorDirection.UP))
        assertNull(search(ElevatorDirection.DOWN))
    }

    @Test
    fun `allow the last real floor without reading beyond build height`() {
        pad(4)
        assertEquals(sourceY + 4, search(ElevatorDirection.UP, maxY = 15))
        assertNull(search(ElevatorDirection.UP, maxY = 14))
    }

    @Test
    fun `minimum world y is excluded from descent`() {
        pad(-4)
        assertNull(search(ElevatorDirection.DOWN, minY = 6))
        assertEquals(sourceY - 4, search(ElevatorDirection.DOWN, minY = 5))
    }

    @Test
    fun `persistent modes round trip with stable command names`() {
        assertEquals("jump", ElevatorMode.JUMP.serializedName)
        assertEquals("click", ElevatorMode.CLICK.serializedName)
        for (mode in ElevatorMode.entries) assertEquals(mode, ElevatorMode.fromName(mode.serializedName))
        assertNull(ElevatorMode.fromName(null))
        assertNull(ElevatorMode.fromName("unsupported"))
    }

    @Test
    fun `only duplicate right clicks for the same player and pad in a tick are suppressed`() {
        val clicks = ElevatorRightClicks()
        val player = UUID(0, 1)
        val world = UUID(1, 1)
        val source = BlockVector(-4, sourceY, 7)
        assertTrue(clicks.first(player, world, source))
        assertFalse(clicks.first(player, world, BlockVector(-4, sourceY, 7)))
        assertTrue(clicks.first(player, world, BlockVector(-4, sourceY + 4, 7)))
        assertTrue(clicks.first(player, UUID(1, 2), source))
        assertTrue(clicks.first(UUID(0, 2), world, source))
        clicks.clear()
        assertTrue(clicks.first(player, world, source))
    }

    @Test
    fun `notice names the usable opposite control for each mode`() {
        assertEquals("No lodestone block to teleport you up to. Sneak to teleport down instead.", ElevatorDirection.UP.failureMessage(ElevatorMode.JUMP))
        assertEquals("No lodestone block to teleport you down to. Jump to teleport up instead.", ElevatorDirection.DOWN.failureMessage(ElevatorMode.JUMP))
        assertEquals("No lodestone block to teleport you up to. Left click to teleport down instead.", ElevatorDirection.UP.failureMessage(ElevatorMode.CLICK))
        assertEquals("No lodestone block to teleport you down to. Right click to teleport up instead.", ElevatorDirection.DOWN.failureMessage(ElevatorMode.CLICK))
    }
}
