package net.battlepanel

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.text.Text
import net.minecraft.util.Formatting

/** The player's half: follows whatever the current server allows. */
object ServerLimits {
    @Volatile
    var rules = ServerRules()
        private set

    val allowMod: Boolean get() = rules.allowMod

    fun register() {
        ClientPlayNetworking.registerGlobalReceiver(ServerRules.ID) { sent, context ->
            if (sent != rules) {
                rules = sent
                // Say so once, or it looks like the mod broke.
                val message = when {
                    !sent.allowMod -> "mod_off"
                    !sent.allowCalculatorInPlayerBattles -> "calculator_off"
                    else -> "allowed"
                }
                context.player().sendMessage(Text.translatable("${BattlePanelMod.MOD_ID}.server.$message").formatted(Formatting.GRAY), false)
            }
        }
        // One server's rules must never follow the player to the next.
        ClientPlayConnectionEvents.INIT.register { _, _ -> rules = ServerRules() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> rules = ServerRules() }
    }
}
