package dev.rosegold.civmocks

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal enum class CitadelMaterial(
    val item: Material,
    val displayName: String,
    val maxHealth: Double,
    matureSeconds: Long,
    private val dimensionName: String? = null,
) {
    STONE(Material.STONE, "Stone", 50.0, 1800, "overworld"),
    NETHER_BRICK(Material.NETHER_BRICK, "Netherbrick", 50.0, 1800, "the_nether"),
    IRON(Material.IRON_INGOT, "Iron", 300.0, 14400, "overworld"),
    GOLD(Material.GOLD_INGOT, "Gold", 300.0, 14400, "the_nether"),
    DIAMOND(Material.DIAMOND, "Diamond", 2000.0, 43200, "overworld"),
    GILDED_BLACKSTONE(Material.GILDED_BLACKSTONE, "GildedBlackstone", 2000.0, 43200, "the_nether"),
    BEDROCK(Material.BEDROCK, "Bedrock", 420420420.0, 1);

    val maturityMillis = matureSeconds * 1000

    fun allowedIn(dimension: NamespacedKey): Boolean =
        dimensionName == null || dimension == NamespacedKey.minecraft(dimensionName)

    fun matches(stack: ItemStack?): Boolean = stack != null && stack.type == item && stack.amount > 0
}

internal fun citadelPlacementCost(ingredientSlot: Int, placingSlot: Int, consumePlacement: Boolean): Int =
    if (consumePlacement && ingredientSlot == placingSlot) 2 else 1

internal fun citadelPlacementIngredient(
    slots: Sequence<Int>, placingSlot: Int, consumePlacement: Boolean, amountInSlot: (Int) -> Int,
): Int? = slots.firstOrNull { amountInSlot(it) >= citadelPlacementCost(it, placingSlot, consumePlacement) }

internal fun citadelGroupArgument(args: Array<out String>): String? {
    val input = args.joinToString(" ")
    if (input.matches(Regex("[0-9a-zA-Z_.+\\-]+"))) return input
    val quote = input.firstOrNull()?.takeIf { it == '"' || it == '\'' } ?: return null
    if (input.length < 2 || input.last() != quote) return null
    return buildString {
        var escaped = false
        for (char in input.substring(1, input.lastIndex)) {
            if (escaped) {
                if (char != quote && char != '\\') return null
                append(char)
                escaped = false
            } else if (char == '\\') {
                escaped = true
            } else {
                if (char == quote) return null
                append(char)
            }
        }
        if (escaped) return null
    }
}

internal data class CitadelRule(val group: String, val material: CitadelMaterial)

internal sealed interface CitadelBuildMode {
    data class Reinforcing(val group: String) : CitadelBuildMode
    data class Fortifying(val rule: CitadelRule) : CitadelBuildMode
    data class Advanced(val rules: MutableMap<Material, CitadelRule>) : CitadelBuildMode
}

internal class CitadelModes {
    var build: CitadelBuildMode? = null
    var inspect = false
    var bypass = false

    fun reinforce(group: String) {
        val previous = build as? CitadelBuildMode.Reinforcing
        build = if (previous?.group.equals(group, ignoreCase = true)) null else CitadelBuildMode.Reinforcing(group)
    }

    fun fortify(group: String?, defaultGroup: String, material: CitadelMaterial?): Boolean {
        val previous = build as? CitadelBuildMode.Fortifying
        if (group == null && previous != null) {
            build = null
            return true
        }
        if (material == null) {
            build = null
            return false
        }
        val rule = CitadelRule(group ?: defaultGroup, material)
        build = if (previous?.rule?.material == material && previous.rule.group.equals(rule.group, ignoreCase = true)) {
            null
        } else {
            CitadelBuildMode.Fortifying(rule)
        }
        return true
    }

    fun exitAdvanced(group: String?): Boolean {
        if (group != null || build !is CitadelBuildMode.Advanced) return false
        build = null
        return true
    }

    fun addAdvanced(blockItem: Material, rule: CitadelRule) {
        val advanced = build as? CitadelBuildMode.Advanced ?: CitadelBuildMode.Advanced(mutableMapOf())
        advanced.rules[blockItem] = rule
        build = advanced
    }

    fun placementRule(blockItem: Material): CitadelRule? = when (val mode = build) {
        is CitadelBuildMode.Fortifying -> mode.rule
        is CitadelBuildMode.Advanced -> mode.rules[blockItem]
        else -> null
    }

    fun exit() {
        build = null
        inspect = false
    }
}

internal data class CitadelReinforcement(
    val group: String,
    val material: CitadelMaterial,
    val health: Double,
    val createdAt: Long,
) {
    fun changed(group: String, material: CitadelMaterial?, now: Long): CitadelReinforcement =
        if (material == null || material == this.material) copy(group = group) else create(CitadelRule(group, material), now)

    fun maturity(now: Long): Double = ((now - createdAt).toDouble() / material.maturityMillis).coerceIn(0.0, 1.0)

    fun afterBreakAttempt(now: Long): CitadelReinforcement? {
        val remaining = health - 1 / maturity(now)
        return if (remaining > 0) copy(health = remaining) else null
    }

    companion object {
        fun create(rule: CitadelRule, now: Long): CitadelReinforcement =
            CitadelReinforcement(rule.group, rule.material, rule.material.maxHealth, now)
    }
}

internal data class CitadelPosition(val x: Int, val y: Int, val z: Int)

internal data class CitadelRegion(val x: IntRange, val y: IntRange, val z: IntRange) {
    val chunkX = (x.first shr 4)..(x.last shr 4)
    val chunkZ = (z.first shr 4)..(z.last shr 4)

    operator fun contains(pos: CitadelPosition): Boolean = pos.x in x && pos.y in y && pos.z in z

    companion object {
        fun between(first: CitadelPosition, last: CitadelPosition, buildHeight: IntRange): CitadelRegion? {
            val border = -29_999_984..29_999_984
            if (first.x !in border || last.x !in border || first.z !in border || last.z !in border ||
                first.y !in buildHeight || last.y !in buildHeight
            ) return null
            fun span(a: Int, b: Int): IntRange = minOf(a, b)..maxOf(a, b)
            fun length(range: IntRange): Long = range.last.toLong() - range.first + 1
            val region = CitadelRegion(span(first.x, last.x), span(first.y, last.y), span(first.z, last.z))
            return region.takeIf {
                length(it.chunkX) * length(it.chunkZ) <= 64 && length(it.x) * length(it.y) * length(it.z) <= 32_768
            }
        }
    }
}

internal class CitadelChunkRecords(private val data: PersistentDataContainer) {
    private fun key(pos: CitadelPosition): NamespacedKey =
        NamespacedKey.fromString("civmocks:citadel/${pos.x and 15}/${pos.y}/${pos.z and 15}")!!

    fun find(pos: CitadelPosition, actualType: Material): CitadelReinforcement? {
        val key = key(pos)
        val fields = data.get(key, PersistentDataType.STRING)?.split(';', limit = 5) ?: return null
        val material = fields.getOrNull(1)?.let { name -> CitadelMaterial.entries.firstOrNull { it.item.key.key == name } }
        val health = fields.getOrNull(2)?.toDoubleOrNull()
        val createdAt = fields.getOrNull(3)?.toLongOrNull()
        if (fields.size != 5 || fields[0] != actualType.key.toString() || material == null || health == null ||
            !health.isFinite() || health <= 0 || health > material.maxHealth || createdAt == null
        ) {
            data.remove(key)
            return null
        }
        return CitadelReinforcement(fields[4], material, health, createdAt)
    }

    fun write(pos: CitadelPosition, actualType: Material, reinforcement: CitadelReinforcement) {
        val encoded = with(reinforcement) { "${actualType.key};${material.item.key.key};$health;$createdAt;$group" }
        data.set(key(pos), PersistentDataType.STRING, encoded)
    }

    fun forget(pos: CitadelPosition) {
        val key = key(pos)
        if (data.has(key)) data.remove(key)
    }

    fun clear(chunkX: Int, chunkZ: Int, region: CitadelRegion): Int {
        var count = 0
        for (key in data.keys) {
            if (key.namespace != "civmocks" || !key.key.startsWith("citadel/")) continue
            val coordinates = key.key.removePrefix("citadel/").split('/').mapNotNull(String::toIntOrNull)
            if (coordinates.size != 3) continue
            val (x, y, z) = coordinates
            if (x !in 0..15 || z !in 0..15) continue
            if (CitadelPosition((chunkX shl 4) + x, y, (chunkZ shl 4) + z) in region) {
                data.remove(key)
                count++
            }
        }
        return count
    }
}

internal fun citadelInspection(pos: CitadelPosition, reinforcement: CitadelReinforcement?, now: Long): Component {
    val location = HoverEvent.showText(Component.text("Location: ${pos.x} ${pos.y} ${pos.z}"))
    if (reinforcement == null) return Component.text("Not reinforced", NamedTextColor.YELLOW).hoverEvent(location)

    val material = reinforcement.material
    val ratio = reinforcement.health / material.maxHealth
    val color = when {
        ratio >= 1.0 -> NamedTextColor.GREEN
        ratio >= 0.75 -> NamedTextColor.DARK_GREEN
        ratio >= 0.50 -> NamedTextColor.YELLOW
        ratio >= 0.25 -> NamedTextColor.RED
        else -> NamedTextColor.DARK_RED
    }
    val format = DecimalFormat("#.##", DecimalFormatSymbols.getInstance(Locale.ROOT))
    val round = DecimalFormat("0", DecimalFormatSymbols.getInstance(Locale.ROOT))
    val health = "${format.format(ratio * 100)}% (${round.format(reinforcement.health)}/${round.format(material.maxHealth)})"
    val message = Component.text("Reinforced at ", NamedTextColor.GREEN).hoverEvent(location)
        .append(Component.text(health, color))
        .append(Component.text(" health with ")).append(Component.text(material.displayName, NamedTextColor.AQUA))
        .append(Component.text(" on ")).append(Component.text(reinforcement.group, NamedTextColor.LIGHT_PURPLE))
    val progress = reinforcement.maturity(now)
    if (progress < 1) {
        val seconds = (material.maturityMillis - (now - reinforcement.createdAt).coerceAtLeast(0)) / 1000
        val remaining = listOf(seconds / 3600 to " h", (seconds / 60) % 60 to "m", seconds % 60 to "s")
            .filter { it.first > 0 }.joinToString(" ") { "${it.first}${it.second}" }
        val maturity = "${format.format(progress * 100)}% mature $remaining".trimEnd()
        return message.append(Component.text(" $maturity", NamedTextColor.GOLD))
    }
    return message
}
