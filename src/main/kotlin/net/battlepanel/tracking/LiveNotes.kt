package net.battlepanel.tracking

import net.battlepanel.BattleStateTracker
import net.battlepanel.BattleStateTracker.SideCondition
import net.battlepanel.BattleStateTracker.VolatileStatus
import net.battlepanel.calc.CalcPokemonSnapshot
import net.battlepanel.calc.isStatus
import net.battlepanel.calc.normalizeToken
import net.battlepanel.ui.FieldAndBoosts
import net.battlepanel.ui.shared.tr
import java.util.UUID

data class FieldLine(val label: String, val value: String, val hazard: Boolean = false)
data class FieldGroup(val title: String, val lines: List<FieldLine>)

/** What a hovered move does to each opponent on the field; empty results mean a status move. */
data class MoveHint(val moveName: String, val typeName: String?, val results: List<Pair<String, Double>>)

/** Everything one opposing Pokémon has shown in this battle, and nothing else. */
data class FoeNote(
    val uuid: UUID, val name: String, val level: Int, val types: List<String>, val hpPercent: Int, val active: Boolean,
    val status: String?, val item: String?, val ability: String?, val moves: List<String>,
    val boosts: List<FieldAndBoosts.Boost>, val conditions: List<String>, val trainer: String? = null
)

object LiveNotes {
    val HAZARDS = listOf(SideCondition.STEALTH_ROCK, SideCondition.SPIKES, SideCondition.TOXIC_SPIKES, SideCondition.STICKY_WEB)

    /** Conditions whose length is fixed by the rules, so counting them down is safe. */
    private val COUNTED = setOf(
        VolatileStatus.TAUNT, VolatileStatus.ENCORE, VolatileStatus.PERISH_SONG, VolatileStatus.MAGNET_RISE,
        VolatileStatus.EMBARGO, VolatileStatus.HEAL_BLOCK
    )

    fun field(): List<FieldGroup> {
        val tracker = BattleStateTracker
        val whole = listOfNotNull(
            tracker.weather?.let { FieldLine(it.type.displayName, turns(tracker.getWeatherTurnsRemaining())) },
            tracker.terrain?.let { FieldLine(it.type.displayName, turns(tracker.getTerrainTurnsRemaining())) }
        ) + tracker.getFieldConditions().keys.sorted().map { FieldLine(it.displayName, turns(tracker.getFieldConditionTurnsRemaining(it))) }
        return listOf(
            FieldGroup("Whole field", whole),
            FieldGroup("Your side", side(true)),
            FieldGroup("Their side", side(false))
        )
    }

    private fun side(yours: Boolean): List<FieldLine> {
        val conditions = if (yours) BattleStateTracker.getPlayerSideConditions() else BattleStateTracker.getOpponentSideConditions()
        val (hazards, rest) = conditions.values.sortedBy { it.type }.partition { it.type in HAZARDS }
        return hazards.map { FieldLine(it.type.displayName, layers(it.type, it.stacks), hazard = true) } +
            rest.map { FieldLine(it.type.displayName, turns(BattleStateTracker.getSideConditionTurnsRemaining(yours, it.type))) }
    }

    fun layers(type: SideCondition, stacks: Int): String = if (type.maxStacks > 1) tr("%s of %s layers", stacks, type.maxStacks) else tr("Until cleared")

    private fun turns(left: String?): String = when (left) {
        null -> tr("Active")
        "1" -> tr("1 turn left")
        else -> tr("%s turns left", left)
    }

    fun foe(pokemon: CalcPokemonSnapshot, active: Boolean): FoeNote {
        val uuid = pokemon.uuid
        val used = BattleStateTracker.getRevealedMoves(uuid).associate { normalizeToken(it) to BattleStateTracker.getMoveUsageCount(uuid, it) }
        val item = BattleStateTracker.getItem(uuid)
        return FoeNote(
            uuid = uuid,
            trainer = pokemon.trainer,
            name = pokemon.speciesLabel,
            level = pokemon.level,
            types = pokemon.typeNames,
            hpPercent = pokemon.hpPercent(),
            active = active,
            status = statusName(pokemon.status),
            item = if (item == null) pokemon.itemName else item.name + (item.status.displaySuffix?.let { " (${tr(it)})" } ?: ""),
            ability = pokemon.abilityName,
            moves = pokemon.revealedMoves.map { move -> move + (used[normalizeToken(move)]?.takeIf { it > 1 }?.let { " x$it" } ?: "") },
            boosts = FieldAndBoosts.labels(BattleStateTracker.getStatChanges(uuid)) { it.abbr },
            conditions = BattleStateTracker.getVolatileStatuses(uuid).sortedBy { it.type }.map { state ->
                val left = if (state.type in COUNTED) BattleStateTracker.getVolatileTurnsRemaining(state) else null
                state.type.displayName + (left?.let { " (" + tr("%s left", it) + ")" } ?: "")
            }
        )
    }

    fun statusName(status: String?): String? = when {
        status.isNullOrBlank() -> null
        normalizeToken(status).substringAfter(':') in setOf("poisonbadly", "tox", "toxic", "badlypoisoned") -> tr("Badly poisoned")
        status.isStatus("poison") -> tr("Poisoned")
        status.isStatus("burn") -> tr("Burned")
        status.isStatus("paralysis") -> tr("Paralyzed")
        status.isStatus("sleep") -> tr("Asleep")
        status.isStatus("frozen") -> tr("Frozen")
        else -> null
    }
}
