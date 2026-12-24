package net.battlepanel

import net.fabricmc.api.ModInitializer
import org.slf4j.LoggerFactory

object BattlePanelMod : ModInitializer {
    const val MOD_ID = "cobblemon_battle_panel"
    const val DISPLAY_NAME = "Better Cobblemon Battles"
    val LOGGER = LoggerFactory.getLogger(MOD_ID)

    override fun onInitialize() {
        ServerRulesHost.register()
        LOGGER.info("$DISPLAY_NAME initialized")
    }
}
