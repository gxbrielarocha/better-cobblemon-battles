package net.battlepanel

import com.google.gson.GsonBuilder
import net.minecraft.network.RegistryByteBuf
import net.minecraft.network.codec.PacketCodec
import net.minecraft.network.codec.PacketCodecs
import net.minecraft.network.packet.CustomPayload
import net.minecraft.util.Identifier

/**
 * What a server lets this mod do. Sent to players who have the mod when they join.
 * On the wire it is two booleans, in this order. Everything is allowed until a server says otherwise.
 */
data class ServerRules(val allowMod: Boolean = true, val allowCalculatorInPlayerBattles: Boolean = true) : CustomPayload {
    override fun getId(): CustomPayload.Id<out CustomPayload> = ID

    fun calculatorAllowed(playerBattle: Boolean): Boolean = allowMod && (allowCalculatorInPlayerBattles || !playerBattle)

    fun toJson(): String = GSON.toJson(this)

    companion object {
        private val GSON = GsonBuilder().setPrettyPrinting().create()
        val ID: CustomPayload.Id<ServerRules> = CustomPayload.Id(Identifier.of(BattlePanelMod.MOD_ID, "rules"))
        val CODEC: PacketCodec<RegistryByteBuf, ServerRules> = PacketCodec.tuple(
            PacketCodecs.BOOL, ServerRules::allowMod,
            PacketCodecs.BOOL, ServerRules::allowCalculatorInPlayerBattles,
            ::ServerRules
        )

        /** A setting left out of the file stays allowed. Throws when the file can't be read. */
        fun fromJson(text: String): ServerRules =
            GSON.fromJson(text, ServerRules::class.java) ?: throw IllegalArgumentException("the file is empty")
    }
}
