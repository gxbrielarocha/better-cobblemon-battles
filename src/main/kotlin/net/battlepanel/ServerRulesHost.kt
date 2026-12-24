package net.battlepanel

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.S2CPlayChannelEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.server.MinecraftServer
import net.minecraft.server.network.ServerPlayNetworkHandler

/** The server's half: reads the settings file and tells players' copies of the mod. Must not touch client classes. */
object ServerRulesHost {
    private const val FILE = "${BattlePanelMod.MOD_ID}-server.json"
    private var rules = ServerRules()

    fun register() {
        PayloadTypeRegistry.playS2C().register(ServerRules.ID, ServerRules.CODEC)
        ServerLifecycleEvents.SERVER_STARTING.register { server ->
            rules = ServerRules()
            load(server)
        }
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register { server, _, _ ->
            load(server)
            server.playerManager.playerList.forEach { send(it.networkHandler) }
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> send(handler) }
        // A player's game may only say it has the mod shortly after joining.
        S2CPlayChannelEvents.REGISTER.register { handler, _, _, channels -> if (ServerRules.ID.id() in channels) send(handler) }
    }

    /** Players without the mod are left alone. */
    private fun send(handler: ServerPlayNetworkHandler) {
        if (ServerPlayNetworking.canSend(handler, ServerRules.ID)) ServerPlayNetworking.send(handler.player, rules)
    }

    private fun load(server: MinecraftServer) {
        val file = FabricLoader.getInstance().configDir.resolve(FILE).toFile()
        try {
            if (file.exists()) {
                rules = ServerRules.fromJson(file.readText())
                BattlePanelMod.LOGGER.info("Server rules: mod allowed: ${rules.allowMod}, calculator in player battles allowed: ${rules.allowCalculatorInPlayerBattles}")
            } else {
                rules = ServerRules()
                // Not in single player, where the file would only be confusing.
                if (server.isDedicated) {
                    file.parentFile.mkdirs()
                    file.writeText(rules.toJson())
                }
            }
        } catch (e: Exception) {
            BattlePanelMod.LOGGER.error("Couldn't read config/$FILE, so these rules stay in use: $rules", e)
        }
    }
}
