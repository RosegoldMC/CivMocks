package dev.rosegold.civmocks

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockMultiPlaceEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.java.JavaPlugin
import kotlin.random.Random
import java.util.UUID

class Citadel private constructor() : Listener {
    private data class RightClick(val pos: CitadelPosition, val tick: Long, val world: UUID)

    private val modes = mutableMapOf<UUID, CitadelModes>()
    private val rightClicks = mutableMapOf<UUID, RightClick>()
    private val excludedBlocks = """
        air cave_air void_air bedrock end_portal end_portal_frame oak_sapling birch_sapling spruce_sapling jungle_sapling
        dark_oak_sapling acacia_sapling bamboo_sapling tall_grass dead_bush piston sticky_piston moving_piston piston_head
        poppy dandelion blue_orchid allium red_tulip orange_tulip white_tulip pink_tulip oxeye_daisy cornflower lily_of_the_valley
        sunflower sea_pickle lilac peony rose_bush brown_mushroom red_mushroom crimson_fungus warped_fungus crimson_roots
        warped_roots nether_sprouts weeping_vines twisting_vines twisting_vines_plant tnt wheat beetroots potatoes carrots
        fern large_fern short_grass seagrass tall_seagrass bamboo sugar_cane sweet_berry_bush kelp nether_wart fire soul_fire
        snow powder_snow ice cactus kelp_plant nether_portal cake pumpkin_stem melon_stem vine brain_coral brain_coral_fan
        brain_coral_wall_fan bubble_coral bubble_coral_fan bubble_coral_wall_fan fire_coral fire_coral_fan fire_coral_wall_fan
        horn_coral horn_coral_fan horn_coral_wall_fan tube_coral tube_coral_fan tube_coral_wall_fan dead_brain_coral
        dead_brain_coral_fan dead_brain_coral_wall_fan dead_bubble_coral dead_bubble_coral_fan dead_bubble_coral_wall_fan
        dead_fire_coral dead_fire_coral_fan dead_fire_coral_wall_fan dead_horn_coral dead_horn_coral_fan dead_horn_coral_wall_fan
        dead_tube_coral dead_tube_coral_fan dead_tube_coral_wall_fan scaffolding cobweb glow_lichen sculk_vein resin_clump
    """.trim().split(Regex("\\s+")).toSet()

    companion object {
        fun register(plugin: JavaPlugin) {
            val citadel = Citadel()
            plugin.server.pluginManager.registerEvents(citadel, plugin)
            for (name in listOf("ctr", "ctf", "cta", "cti", "ctb", "cto", "ctclear")) {
                requireNotNull(plugin.getCommand(name)).setExecutor { sender, _, _, args ->
                    if (sender !is Player) {
                        sender.sendMessage("This command needs a player.")
                        true
                    } else {
                        citadel.command(sender, name, args)
                    }
                }
            }
        }
    }

    private fun command(player: Player, name: String, args: Array<out String>): Boolean {
        val session = modes.getOrPut(player.uniqueId) { CitadelModes() }
        if (name == "ctclear") return clear(player, args)
        if (name !in setOf("ctr", "ctf", "cta") && args.isNotEmpty()) return false
        val group = if (args.isEmpty()) null else citadelGroupArgument(args) ?: return false
        when (name) {
            "ctr" -> {
                val selected = group ?: player.name
                session.reinforce(selected)
                feedback(player, if (session.build == null) "No reinforcement mode" else "Reinforcing mode on $selected")
            }
            "ctf" -> fortify(player, session, group)
            "cta" -> advanced(player, session, group)
            "cto" -> {
                session.exit()
                feedback(player, "No reinforcement mode")
            }
            "ctb" -> {
                session.bypass = !session.bypass
                feedback(player, "Bypass mode has been ${if (session.bypass) "enabled" else "disabled"}.")
            }
            "cti" -> {
                session.inspect = !session.inspect
                feedback(player, "Toggled reinforcement information mode ${if (session.inspect) "on" else "off"}")
            }
        }
        return true
    }

    private fun clear(player: Player, args: Array<out String>): Boolean {
        if (!player.hasPermission("civmocks.citadel.clear")) {
            error(player, "You do not have permission to clear Citadel reinforcement records")
            return true
        }
        if (args.size != 3 && args.size != 6) return false
        val coordinates = args.map { it.toIntOrNull() ?: return false }
        val first = CitadelPosition(coordinates[0], coordinates[1], coordinates[2])
        val last = if (args.size == 3) first else CitadelPosition(coordinates[3], coordinates[4], coordinates[5])
        val world = player.world
        val region = CitadelRegion.between(first, last, world.minHeight until world.maxHeight)
        if (region == null) {
            error(player, "Choose a region within world bounds with at most 32768 blocks and 64 chunks")
            return true
        }
        var cleared = 0
        for (x in region.chunkX) {
            for (z in region.chunkZ) {
                if (!world.isChunkLoaded(x, z) && !world.isChunkGenerated(x, z)) continue
                val records = CitadelChunkRecords(world.getChunkAt(x, z).persistentDataContainer)
                cleared += records.clear(x, z, region)
            }
        }
        feedback(player, "Cleared $cleared Citadel reinforcement records")
        return true
    }

    private fun material(stack: ItemStack?, player: Player): CitadelMaterial? =
        CitadelMaterial.entries.firstOrNull { it.allowedIn(player.world.key) && it.matches(stack) }

    private fun fortify(player: Player, session: CitadelModes, group: String?) {
        if (!session.fortify(group, player.name, material(player.inventory.itemInMainHand, player))) {
            return error(player, "You can not reinforce with this item")
        }
        val rule = (session.build as? CitadelBuildMode.Fortifying)?.rule
        feedback(player, if (rule == null) "No reinforcement mode" else "Fortifying mode with ${rule.material.displayName} on ${rule.group}")
    }

    private fun advanced(player: Player, session: CitadelModes, group: String?) {
        val targetGroup = group?.takeUnless { it.isEmpty() }
        if (session.exitAdvanced(targetGroup)) return feedback(player, "No reinforcement mode")
        val main = player.inventory.itemInMainHand.type
        val block = main.asItemType()?.takeIf { it.hasBlockType() }?.blockType
            ?: return error(player, "You need to hold an item in your main hand to specify the block type to reinforce")
        val offhand = player.inventory.itemInOffHand
        if (offhand.isEmpty) return error(player, "You need to hold a reinforcement item in your off hand")
        val material = material(offhand, player)
            ?: return error(player, "You can not reinforce with the item in your off hand")
        val blockName = Component.translatable(block.translationKey())
        if (block.key.key in excludedBlocks) {
            player.sendMessage(Component.text("${material.displayName} can not reinforce ", NamedTextColor.RED).append(blockName))
            return
        }
        val selected = targetGroup ?: player.name
        session.addAdvanced(main, CitadelRule(selected, material))
        player.sendMessage(Component.text("", NamedTextColor.GREEN).append(blockName)
            .append(Component.text(" will be reinforced with ${material.displayName} on $selected")))
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun interact(event: PlayerInteractEvent) {
        val block = event.clickedBlock ?: return
        val attack = event.action == Action.LEFT_CLICK_BLOCK
        if (!attack && event.action != Action.RIGHT_CLICK_BLOCK) return
        val hand = event.hand ?: return
        val player = event.player
        val session = modes[player.uniqueId] ?: return
        val group = (session.build as? CitadelBuildMode.Reinforcing)?.group
        if (player.gameMode == GameMode.SPECTATOR || (!session.inspect && group == null) || block.type.isAir) return
        val pos = block.citadelPosition()
        if (!attack) {
            val click = RightClick(pos, block.world.gameTime, block.world.uid)
            if (rightClicks.put(player.uniqueId, click) == click) {
                if (group != null) event.isCancelled = true
                return
            }
        }
        val records = block.citadelRecords()
        val current = records.find(pos, block.type)
        val now = System.currentTimeMillis()
        if (session.inspect) player.sendMessage(citadelInspection(pos, current, now))
        if (group == null || event.useItemInHand() == Event.Result.DENY) {
            if (attack && player.gameMode == GameMode.CREATIVE && current != null && !session.bypass) event.isCancelled = true
            return
        }

        event.isCancelled = true
        val slot = handSlot(player, hand)
        val held = player.inventory.getItem(slot)
        val material = material(held, player)
        when {
            current == null && material == null -> error(player, "You need to hold a valid reinforcement material to reinforce a new block")
            material != null && !canReinforce(block.type) -> player.sendMessage(
                Component.text("${material.displayName} can not reinforce ", NamedTextColor.RED).append(Component.translatable(block.translationKey())),
            )
            material != null && material != current?.material -> {
                consume(player, slot, requireNotNull(held), 1)
                records.write(pos, block.type, current?.changed(group, material, now) ?: CitadelReinforcement.create(CitadelRule(group, material), now))
                if (current == null) playCreationEffect(block, material) else refund(player, current)
                feedback(player, if (current == null) "Reinforced with ${material.displayName} on $group" else "Updated reinforcement to ${material.displayName} on $group")
            }
            current != null && !current.group.equals(group, ignoreCase = true) -> {
                records.write(pos, block.type, current.changed(group, material, now))
                feedback(player, "Updated group to $group")
            }
            else -> feedback(player, "This reinforcement is already on $group", NamedTextColor.YELLOW)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun checkPlace(event: BlockPlaceEvent) {
        if (!event.canBuild()) return
        val session = modes[event.player.uniqueId] ?: return
        val rule = placementRule(event, session) ?: return
        val player = event.player
        val problem = when {
            !rule.material.allowedIn(player.world.key) -> "${rule.material.displayName} can not reinforce in this dimension"
            placementIngredient(event, rule.material) == null -> "You have no items left to reinforce with ${rule.material.displayName}"
            else -> return
        }
        session.build = null
        event.isCancelled = true
        error(player, problem)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun finishPlace(event: BlockPlaceEvent) {
        if (!event.canBuild()) return
        val snapshots = if (event is BlockMultiPlaceEvent) event.replacedBlockStates else listOf(event.blockReplacedState)
        for (snapshot in snapshots) {
            if (snapshot.type != snapshot.block.type) forget(snapshot.block)
        }
        val session = modes[event.player.uniqueId] ?: return
        val rule = placementRule(event, session)
        if (rule == null) {
            if (session.build is CitadelBuildMode.Advanced && event.itemInHand.type.asItemType()?.hasBlockType() == true &&
                session.placementRule(event.itemInHand.type) == null
            ) error(event.player, "No setup configured for this block type, no reinforcement was applied")
            return
        }
        if (!rule.material.allowedIn(event.player.world.key)) return
        val player = event.player
        val slot = placementIngredient(event, rule.material) ?: return
        val ingredient = player.inventory.getItem(slot) ?: return
        val placingSlot = handSlot(player, event.hand)
        val cost = citadelPlacementCost(slot, placingSlot, player.gameMode != GameMode.CREATIVE)
        // Paper still debits the original placement stack, so a replacement stack accounts for both costs.
        consume(player, slot, ingredient, cost)
        val block = event.blockPlaced
        block.citadelRecords().write(block.citadelPosition(), block.type, CitadelReinforcement.create(rule, System.currentTimeMillis()))
        playCreationEffect(block, rule.material)
    }

    private fun playCreationEffect(block: Block, material: CitadelMaterial) {
        val center = block.location.toCenterLocation()
        when (material) {
            CitadelMaterial.STONE, CitadelMaterial.NETHER_BRICK ->
                block.world.spawnParticle(Particle.PORTAL, center, 200, 0.0, 0.0, 0.0, 0.8)
            CitadelMaterial.IRON, CitadelMaterial.GOLD ->
                block.world.spawnParticle(Particle.ENCHANT, center, 100, 0.1, 0.1, 0.1, 1.0)
            CitadelMaterial.DIAMOND, CitadelMaterial.GILDED_BLACKSTONE ->
                block.world.spawnParticle(Particle.NAUTILUS, center, 100, 0.1, 0.1, 0.1, 0.6)
            CitadelMaterial.BEDROCK -> Unit
        }
    }

    private fun placementRule(event: BlockPlaceEvent, session: CitadelModes): CitadelRule? {
        val placed = event.blockPlaced
        if (!canReinforce(placed.type) || event.itemInHand.type.asItemType()?.hasBlockType() != true) return null
        if (event.blockReplacedState.type == placed.type &&
            placed.citadelRecords().find(placed.citadelPosition(), placed.type) != null
        ) return null
        return session.placementRule(event.itemInHand.type)
    }

    private fun placementIngredient(event: BlockPlaceEvent, material: CitadelMaterial): Int? {
        val player = event.player
        val slots = player.inventory.storageContents.indices.asSequence() + sequenceOf(OFFHAND_SLOT)
        return citadelPlacementIngredient(slots, handSlot(player, event.hand), player.gameMode != GameMode.CREATIVE) { slot ->
            player.inventory.getItem(slot)?.takeIf(material::matches)?.amount ?: 0
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun checkBreak(event: BlockBreakEvent) {
        val block = event.block
        val pos = block.citadelPosition()
        val records = block.citadelRecords()
        val current = records.find(pos, block.type) ?: return
        if (modes[event.player.uniqueId]?.bypass == true) return
        val updated = current.afterBreakAttempt(System.currentTimeMillis()) ?: return
        records.write(pos, block.type, updated)
        feedback(event.player, "You could bypass this reinforcement if you turn bypass mode on with '/ctb'")
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun finishBreak(event: BlockBreakEvent) {
        val block = event.block
        val records = block.citadelRecords()
        val pos = block.citadelPosition()
        val current = records.find(pos, block.type) ?: return
        records.forget(pos)
        if (modes[event.player.uniqueId]?.bypass == true) refund(event.player, current)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun explode(event: BlockExplodeEvent) {
        forget(event.block)
        event.blockList().forEach(::forget)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun explode(event: EntityExplodeEvent) = event.blockList().forEach(::forget)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun piston(event: BlockPistonExtendEvent) = event.blocks.forEach(::forget)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun piston(event: BlockPistonRetractEvent) = event.blocks.forEach(::forget)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun burn(event: BlockBurnEvent) = forget(event.block)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun fade(event: BlockFadeEvent) {
        if (event.newState.type != event.block.type) forget(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun entityChange(event: EntityChangeBlockEvent) {
        if (event.to != event.block.type) forget(event.block)
    }

    @EventHandler
    fun quit(event: PlayerQuitEvent) {
        modes.remove(event.player.uniqueId)
        rightClicks.remove(event.player.uniqueId)
    }

    private fun refund(player: Player, reinforcement: CitadelReinforcement) {
        if (Random.nextDouble() < reinforcement.health / reinforcement.material.maxHealth) {
            val leftovers = player.inventory.addItem(ItemStack.of(reinforcement.material.item))
            for (stack in leftovers.values) player.world.dropItemNaturally(player.location, stack)
        }
    }

    private fun handSlot(player: Player, hand: EquipmentSlot): Int =
        if (hand == EquipmentSlot.OFF_HAND) OFFHAND_SLOT else player.inventory.heldItemSlot

    private fun consume(player: Player, slot: Int, item: ItemStack, cost: Int) {
        val remaining = item.amount - cost
        player.inventory.setItem(slot, if (remaining > 0) item.asQuantity(remaining) else null)
    }

    private fun Block.citadelPosition() = CitadelPosition(x, y, z)

    private fun Block.citadelRecords() = CitadelChunkRecords(chunk.persistentDataContainer)

    private fun forget(block: Block) = block.citadelRecords().forget(block.citadelPosition())

    private fun canReinforce(type: Material): Boolean = type.key.key !in excludedBlocks

    private fun feedback(player: Player, text: String, color: NamedTextColor = NamedTextColor.GREEN) {
        player.sendMessage(Component.text(text, color))
    }

    private fun error(player: Player, text: String) = feedback(player, text, NamedTextColor.RED)
}

private const val OFFHAND_SLOT = 40
