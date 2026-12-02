package dev.rosegold.civmocks

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.persistence.PersistentDataContainer
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitadelTest {
    @Test
    fun `reinforce and fortify toggle while inspection is independent`() {
        val modes = CitadelModes()
        modes.inspect = true
        modes.reinforce("NeverCreated")
        assertEquals("NeverCreated", assertIs<CitadelBuildMode.Reinforcing>(modes.build).group)
        modes.reinforce("nevercreated")
        assertNull(modes.build)
        assertTrue(modes.inspect)

        val stone = CitadelMaterial.STONE
        assertTrue(modes.fortify(null, "NonOperator", stone))
        assertEquals(CitadelRule("NonOperator", stone), modes.placementRule(Material.OAK_PLANKS))
        assertTrue(modes.fortify(null, "NonOperator", null))
        assertNull(modes.build)
        assertTrue(modes.fortify("AnotherGroup", "NonOperator", stone))
        assertTrue(modes.fortify("anothergroup", "NonOperator", stone))
        assertNull(modes.build)
        assertFalse(modes.fortify("AnotherGroup", "NonOperator", null))
        assertNull(modes.build)

        modes.bypass = true
        modes.reinforce("NeverCreated")
        modes.exit()
        assertNull(modes.build)
        assertFalse(modes.inspect)
        assertTrue(modes.bypass)
    }

    @Test
    fun `advanced fortification retains independent rules and updates only the selected one`() {
        val modes = CitadelModes()
        val planks = Material.OAK_PLANKS
        val bricks = Material.BRICKS
        val dirt = Material.DIRT
        val stone = CitadelRule("Alpha", CitadelMaterial.STONE)
        val iron = CitadelRule("Beta", CitadelMaterial.IRON)
        val diamond = CitadelRule("Gamma", CitadelMaterial.DIAMOND)
        assertFalse(modes.exitAdvanced(null))
        modes.addAdvanced(planks, stone)
        assertFalse(modes.exitAdvanced("Beta"))
        modes.addAdvanced(bricks, iron)
        assertEquals(stone, modes.placementRule(planks))
        assertEquals(iron, modes.placementRule(bricks))
        assertNull(modes.placementRule(dirt))
        modes.addAdvanced(planks, diamond)
        assertEquals(diamond, modes.placementRule(planks))
        assertEquals(iron, modes.placementRule(bricks))
        assertTrue(modes.exitAdvanced(null))
        assertNull(modes.placementRule(planks))
    }

    @Test
    fun `placement reserves one block independently of the reinforcement cost`() {
        val stacks = mutableMapOf(0 to 1, 4 to 0)
        fun ingredient(consumePlacement: Boolean, placingSlot: Int = 0): Int? =
            citadelPlacementIngredient(sequenceOf(0, 4, 40), placingSlot, consumePlacement) { stacks[it] ?: 0 }

        assertNull(ingredient(true))
        stacks[40] = 1
        assertEquals(40, ingredient(true))
        assertEquals(1, citadelPlacementCost(40, 0, true))
        stacks[0] = 2
        assertEquals(0, ingredient(true))
        assertEquals(2, citadelPlacementCost(0, 0, true))
        stacks[0] = 1
        assertEquals(0, ingredient(false))
        assertEquals(1, citadelPlacementCost(0, 0, false))
        assertEquals(0, ingredient(true, placingSlot = 40))
        stacks[0] = 0
        assertNull(ingredient(true, placingSlot = 40))
    }

    @Test
    fun `deployed protection strengths and dimension restrictions control available materials`() {
        val overworld = NamespacedKey.minecraft("overworld")
        val nether = NamespacedKey.minecraft("the_nether")
        assertEquals(listOf(50.0, 300.0, 2000.0, 420420420.0), CitadelMaterial.entries.filter { it.allowedIn(overworld) }.map { it.maxHealth })
        assertEquals(listOf(50.0, 300.0, 2000.0, 420420420.0), CitadelMaterial.entries.filter { it.allowedIn(nether) }.map { it.maxHealth })
        assertFalse(CitadelMaterial.GOLD.allowedIn(overworld))
        assertFalse(CitadelMaterial.DIAMOND.allowedIn(nether))
    }

    @Test
    fun `damage and transfers retain identity while changing material refreshes strength and age`() {
        val original = CitadelReinforcement.create(CitadelRule("Original", CitadelMaterial.IRON), 1)
        val matureAt = 1 + CitadelMaterial.IRON.maturityMillis
        val damaged = original.afterBreakAttempt(matureAt)!!
        assertEquals(299.0, damaged.health)
        val transfer = damaged.changed("NewGroup", null, matureAt)
        assertEquals(damaged.copy(group = "NewGroup"), transfer)
        assertEquals(damaged, damaged.changed("Original", CitadelMaterial.IRON, matureAt))
        assertEquals(CitadelReinforcement("NewGroup", CitadelMaterial.DIAMOND, 2000.0, matureAt),
            damaged.changed("NewGroup", CitadelMaterial.DIAMOND, matureAt))
        assertEquals(298.0, original.afterBreakAttempt(1 + CitadelMaterial.IRON.maturityMillis / 2)?.health)
        assertNull(original.afterBreakAttempt(1))
        assertNull(damaged.copy(health = 1.0).afterBreakAttempt(matureAt))
    }

    @Test
    fun `inspection serializes native show text for reinforced and bare clicked blocks`() {
        val clicked = CitadelPosition(-7, -22, 31)
        val now = CitadelMaterial.IRON.maturityMillis * 2
        val model = CitadelReinforcement("NeverCreated", CitadelMaterial.IRON, 299.0, 0)
        val gson = GsonComponentSerializer.gson()
        val plain = PlainTextComponentSerializer.plainText()
        for ((record, visible) in listOf(model to "Reinforced at 99.67% (299/300) health with Iron on NeverCreated", null to "Not reinforced")) {
            val message = citadelInspection(clicked, record, now)
            assertEquals(visible, plain.serialize(message))
            val encoded = gson.serialize(message)
            val decoded = gson.deserialize(encoded)
            assertEquals(message, decoded)
            assertEquals(HoverEvent.showText(Component.text("Location: -7 -22 31")), decoded.hoverEvent())
            assertContains(encoded, "show_text")
        }
        assertContains(plain.serialize(citadelInspection(clicked, model, CitadelMaterial.IRON.maturityMillis / 2)), "50% mature 2 h")
    }

    @Test
    fun `group arguments preserve quotes and escapes but reject multiple words outside quotes`() {
        assertEquals("Alpha_1-2.", citadelGroupArgument(arrayOf("Alpha_1-2.")))
        assertEquals("Alpha Team", citadelGroupArgument(arrayOf("\"Alpha", "Team\"")))
        assertEquals("Alpha'Beta", citadelGroupArgument(arrayOf("'Alpha\\'Beta'")))
        assertEquals("", citadelGroupArgument(arrayOf("\"\"")))
        assertNull(citadelGroupArgument(arrayOf("Alpha", "Team")))
        assertNull(citadelGroupArgument(arrayOf("'Alpha\\s'")))
    }

    @Test
    fun `chunk records round trip and region reset does not touch another world or neighboring block`() {
        val stored = mutableMapOf<NamespacedKey, String>()
        val nether = chunkRecords(mutableMapOf())
        val target = CitadelPosition(-29, -17, 12)
        val neighbor = target.copy(y = -18)
        val original = CitadelReinforcement("Overworld;Group", CitadelMaterial.DIAMOND, 1999.0, 1)
        val other = CitadelReinforcement("NetherGroup", CitadelMaterial.GOLD, 300.0, 10)
        chunkRecords(stored).write(target, Material.STONE, original)
        chunkRecords(stored).write(neighbor, Material.STONE, original)
        nether.write(target, Material.STONE, other)

        val reopened = chunkRecords(stored)
        assertEquals(original, reopened.find(target, Material.STONE))
        val region = CitadelRegion.between(target.copy(z = 13), target, -64..319)!!
        assertEquals(1, reopened.clear(-2, 0, region))
        assertNull(chunkRecords(stored).find(target, Material.STONE))
        assertEquals(original, chunkRecords(stored).find(neighbor, Material.STONE))
        assertEquals(other, nether.find(target, Material.STONE))
        assertEquals(0, reopened.clear(-2, 0, region))
    }

    @Test
    fun `material changes invalidate stale records even when the original material is later restored`() {
        val records = chunkRecords(mutableMapOf())
        val pos = CitadelPosition(0, 0, 0)
        val reinforcement = CitadelReinforcement.create(CitadelRule("Test", CitadelMaterial.STONE), 0)
        records.write(pos, Material.STONE, reinforcement)
        assertNull(records.find(pos, Material.AIR))
        assertNull(records.find(pos, Material.STONE))
    }

    @Test
    fun `fixture clear rejects oversized regions and coordinates outside build bounds`() {
        val origin = CitadelPosition(0, 0, 0)
        val buildHeight = -64..319
        assertNull(CitadelRegion.between(origin, CitadelPosition(0, 320, 0), buildHeight))
        assertNull(CitadelRegion.between(origin, CitadelPosition(Int.MAX_VALUE, 0, 0), buildHeight))
        assertNull(CitadelRegion.between(origin, CitadelPosition(0, 0, 1024), buildHeight))
        assertNull(CitadelRegion.between(origin, CitadelPosition(31, 32, 31), buildHeight))
        assertEquals(0..1, CitadelRegion.between(CitadelPosition(31, 31, 31), origin, buildHeight)?.chunkX)
    }

    private fun chunkRecords(contents: MutableMap<NamespacedKey, String>): CitadelChunkRecords {
        val api = PersistentDataContainer::class.java
        val container = Proxy.newProxyInstance(api.classLoader, arrayOf(api)) { _, method, args ->
            when (method.name) {
                "get" -> contents[args[0]]
                "set" -> contents.put(args[0] as NamespacedKey, args[2] as String)
                "remove" -> contents.remove(args[0])
                "has" -> contents.containsKey(args[0])
                "getKeys" -> contents.keys.toSet()
                else -> error("Unexpected PDC method: ${method.name}")
            }
        } as PersistentDataContainer
        return CitadelChunkRecords(container)
    }
}
