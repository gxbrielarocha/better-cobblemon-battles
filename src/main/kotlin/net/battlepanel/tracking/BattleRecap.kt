package net.battlepanel.tracking

import com.cobblemon.mod.common.client.CobblemonClient
import net.battlepanel.BattleMoveSupport
import net.battlepanel.BattleStateTracker
import net.battlepanel.battle.messages.MessageParser
import net.battlepanel.battle.state.PokemonRegistry
import net.battlepanel.calc.FairPlay
import net.minecraft.client.MinecraftClient
import java.util.UUID

data class RecapHit(val turn: Int, val attacker: String, val target: String, val move: String, val percent: Float, val yours: Boolean)
data class RecapKnockout(val turn: Int, val victim: String, val by: String?, val move: String?, val theirs: Boolean)
data class RecapSummary(
    /** Null when the game never said who won. */
    val won: Boolean?,
    val forfeited: Boolean,
    val turns: Int,
    val knockouts: List<RecapKnockout>,
    val bestHit: RecapHit?,
    val worstHit: RecapHit?,
    /** Your Pokémon and the damage they did, in percent of a full health bar. */
    val dealt: List<Pair<String, Float>>
)

/** Writes down one battle as it happens. Damage only counts for a move when nothing else could have caused it. */
class RecapLog {
    private data class Move(val user: String, val name: String, val yours: Boolean)

    private val health = mutableMapOf<UUID, Float>()
    private val hits = mutableListOf<RecapHit>()
    private val knockouts = mutableListOf<RecapKnockout>()
    private var move: Move? = null
    private var hitByMove = mutableMapOf<UUID, Int>()
    private var won: Boolean? = null
    private var forfeited = false

    fun moveUsed(user: String, name: String, yours: Boolean) {
        move = Move(user, name, yours)
        hitByMove.clear()
    }

    /** What follows comes from poison, weather, hazards and the like. */
    fun passive() { move = null }

    fun seen(pokemon: UUID, percent: Float) { health[pokemon] = percent }

    fun health(turn: Int, pokemon: UUID, name: String, yours: Boolean, before: Float, now: Float) {
        val old = health.getOrDefault(pokemon, before)
        health[pokemon] = now
        val lost = old - now
        if (lost <= 0f) return
        val cause = move?.takeIf { it.yours != yours }
        if (cause != null) {
            // Every strike of a multi-hit move is one hit in the recap.
            val at = hitByMove[pokemon]
            if (at == null) {
                hitByMove[pokemon] = hits.size
                hits += RecapHit(turn, cause.user, name, cause.name, lost, cause.yours)
            } else hits[at] = hits[at].let { it.copy(percent = it.percent + lost) }
        }
        if (now <= 0f) knockouts += RecapKnockout(turn, name, cause?.user, cause?.name, theirs = !yours)
    }

    fun forfeit(yours: Boolean) { forfeited = true; won = !yours }
    fun result(yours: Boolean) { won = yours }

    fun summary(turns: Int) = RecapSummary(
        won, forfeited, turns, knockouts.toList(),
        hits.filter { it.yours }.maxByOrNull { it.percent },
        hits.filter { !it.yours }.maxByOrNull { it.percent },
        hits.filter { it.yours }.groupBy { it.attacker }.map { (name, all) -> name to all.sumOf { it.percent.toDouble() }.toFloat() }
            .sortedByDescending { it.second }
    )
}

/** Feeds the live battle into a [RecapLog], and keeps the summary of the last battle against a player. */
object BattleRecap {
    private const val SHOWN_FOR_NANOS = 15_000_000_000L

    private var log = RecapLog()
    private var finished: RecapSummary? = null
    private var finishedAt = 0L
    private var closed = true

    /** The last battle against a player since the game started, however long ago. */
    val last: RecapSummary? get() = finished

    /** The recap to show right now, if any. */
    fun current(): RecapSummary? = finished?.takeIf { !closed && CobblemonClient.battle == null && System.nanoTime() - finishedAt < SHOWN_FOR_NANOS }

    fun dismiss() { closed = true }

    fun begin() {
        log = RecapLog()
        closed = true
    }

    fun onMessage(key: String, args: Array<out Any>) {
        fun text(index: Int) = args.getOrNull(index)?.let(MessageParser::argToString).orEmpty()
        when {
            key.startsWith("cobblemon.battle.used_move") -> {
                val uuid = PokemonRegistry.resolvePokemonUuid(args.firstOrNull()?.let(MessageParser::fullPokemonName).orEmpty()) ?: return log.passive()
                log.moveUsed(
                    shown(uuid, MessageParser.normalizeBattleName(MessageParser.extractPokemonName(args[0]))),
                    BattleMoveSupport.resolveDisplayName(text(1)), PokemonRegistry.isPokemonAlly(uuid)
                )
            }
            key.startsWith("cobblemon.battle.damage.") || key.startsWith("cobblemon.battle.end.") ||
                (key.startsWith("cobblemon.status.") && key.endsWith(".hurt")) || key == "cobblemon.battle.turn" -> log.passive()
            key == "cobblemon.battle.win" -> log.result(isYou(text(0)))
            key == "cobblemon.battle.forfeit" -> log.forfeit(isYou(text(0)))
        }
    }

    fun onSwitchIn(pokemon: UUID, percent: Float) = log.seen(pokemon, percent)

    fun onHealth(pokemon: UUID, name: String, before: Float, now: Float) =
        log.health(BattleStateTracker.currentTurn, pokemon, shown(pokemon, name), BattleStateTracker.isPokemonAlly(pokemon), before, now)

    /** Says whose it is in team battles; your own stay plain. */
    private fun shown(pokemon: UUID, name: String): String {
        val label = "$name (${PokemonRegistry.trainerLabel(pokemon) ?: return name})"
        return label
    }

    /** Called while the ending battle can still be read. */
    fun finish() {
        val turns = BattleStateTracker.currentTurn
        if (turns > 0 && tookPart() && FairPlay.active()) {
            finished = log.summary(turns)
            finishedAt = System.nanoTime()
            closed = false
        }
        log = RecapLog()
    }

    /** Not when only watching. */
    private fun tookPart(): Boolean {
        val battle = CobblemonClient.battle ?: return false
        val uuid = MinecraftClient.getInstance().player?.uuid
        return listOf(battle.side1, battle.side2).any { side -> side.actors.any { it.uuid == uuid } }
    }

    /** Winners are listed as "A & B" in team battles. */
    private fun isYou(names: String): Boolean {
        val battle = CobblemonClient.battle
        val uuid = MinecraftClient.getInstance().player?.uuid
        val yours = sequenceOf(battle?.side1, battle?.side2).filterNotNull()
            .firstOrNull { side -> side.actors.any { it.uuid == uuid } }?.actors.orEmpty().map { it.displayName.string }
        return names.split(" & ").any { it.trim() in yours }
    }
}
