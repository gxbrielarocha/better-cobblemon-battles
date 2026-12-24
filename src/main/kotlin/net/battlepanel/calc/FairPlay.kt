package net.battlepanel.calc

import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.client.CobblemonClient
import net.minecraft.client.MinecraftClient
import java.util.UUID

/**
 * Against another player the mod only shows what that player could also know: what has been
 * seen, what is on the field, and the type chart. Damage, knockout odds, the best move, who
 * moves first and guesses about their build are never worked out at all.
 *
 * There is deliberately no setting for this.
 */
object FairPlay {
    fun active(): Boolean {
        val battle = CobblemonClient.battle ?: return false
        val you = MinecraftClient.getInstance().player?.uuid
        return applies(listOf(battle.side1, battle.side2).map { side -> side.actors.map { it.uuid to (it.type == ActorType.PLAYER) } }, you)
    }

    /** [sides] lists each side's participants and whether they are players. */
    fun applies(sides: List<List<Pair<UUID, Boolean>>>, you: UUID?): Boolean {
        val yours = sides.firstOrNull { side -> side.any { it.first == you } }
        // Watching a battle: fair play if a player is in it at all.
            ?: return sides.any { side -> side.any { it.second } }
        return sides.any { it !== yours && it.any { (_, isPlayer) -> isPlayer } }
    }
}
