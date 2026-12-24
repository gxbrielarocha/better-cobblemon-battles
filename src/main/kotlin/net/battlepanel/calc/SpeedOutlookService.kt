package net.battlepanel.calc

import com.cobblemon.mod.common.api.pokemon.status.Status
import com.cobblemon.mod.common.api.pokemon.status.Statuses
import net.battlepanel.BattleStateTracker
import net.battlepanel.pokemon.stats.SpeedCalculator

/** Turns two Pokémon and the field into a [SpeedOutlook]. */
object SpeedOutlookService {
    private const val SCARF = 1.5

    fun outlook(
        snapshot: CalcBattleSnapshot,
        you: CalcPokemonSnapshot?,
        them: CalcPokemonSnapshot?,
        set: EffectiveBattleSet
    ): SpeedOutlook? {
        val yourStat = you?.actualStats?.spe ?: return null
        val theirBase = them?.baseStats?.spe ?: return null

        val yours = speed(yourStat, you, you.itemName, you.abilityName, snapshot.playerSide)

        val lowest = DamageMath.stat(theirBase, them.level, 0, 0, 90)
        val highest = DamageMath.stat(theirBase, them.level, 31, if (snapshot.wildBattle) 0 else 252, 110)
        val item = set.item.first
        val itemKnown = set.item.second.isCertain
        val rangeItem = item.takeIf { itemKnown }
        val abilities = if (set.ability.second.isCertain) listOf(set.ability.first) else listOf(null) + them.legalAbilities

        val theirMin = abilities.minOf { speed(lowest, them, rangeItem, it, snapshot.opponentSide) }
        val theirMax = abilities.maxOf { speed(highest, them, rangeItem, it, snapshot.opponentSide) }
        val guess = set.spread?.let {
            speed(BuildProfiles.stats(them.baseStats, them.level, it).spe, them, item, set.ability.first, snapshot.opponentSide)
        }
        val couldHoldScarf = !itemKnown && !snapshot.wildBattle
        return SpeedCompare.judge(
            yours = yours,
            theirMin = theirMin,
            theirMax = theirMax,
            theirGuess = guess,
            theirScarfMax = if (couldHoldScarf) (theirMax * SCARF).toInt() else theirMax,
            trickRoom = snapshot.trickRoom
        )
    }

    private fun speed(stat: Int, pokemon: CalcPokemonSnapshot, item: String?, ability: String?, side: CalcSideState): Int {
        val value = SpeedCalculator.calculateEffectiveSpeed(
            stat, pokemon.stageFor("spe"), ability, status(pokemon.status), item, pokemon.itemGone
        )
        return if (side.hasCondition("Tailwind")) value * 2 else value
    }

    private fun status(name: String?): Status? = when {
        name.isStatus("paralysis") -> Statuses.PARALYSIS
        name.isStatus("burn") -> Statuses.BURN
        name.isStatus("poison") -> Statuses.POISON
        name.isStatus("sleep") -> Statuses.SLEEP
        name.isStatus("frozen") -> Statuses.FROZEN
        else -> null
    }
}
