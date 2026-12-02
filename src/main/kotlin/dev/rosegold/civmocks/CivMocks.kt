package dev.rosegold.civmocks

import org.bukkit.plugin.java.JavaPlugin

class CivMocks : JavaPlugin() {
    override fun onEnable() {
        GroupChat.register(this)
        Citadel.register(this)
        Elevators.register(this)
    }
}
