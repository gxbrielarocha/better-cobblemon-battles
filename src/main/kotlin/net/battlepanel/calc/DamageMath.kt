package net.battlepanel.calc

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The arithmetic of a hit, with no game classes involved so it can be tested directly.
 *
 * Works in whole numbers and rounds at each step in the order the battle engine does.
 * Multiplying everything together as decimals drifts by a point or two, which is enough
 * to turn "survives on 1 HP" into a promised knockout.
 */
object DamageMath {
    /** Modifiers are fractions of 4096, so 6144 means x1.5. */
    const val ONE = 4096

    fun mod(multiplier: Double): Int = (multiplier * ONE).roundToInt()

    /** Applies one modifier; an exact half rounds down. */
    fun apply(value: Int, modifier: Int): Int = ((value.toLong() * modifier + (ONE / 2 - 1)) / ONE).toInt()

    /** Combines two modifiers into one. */
    fun chain(first: Int, second: Int): Int = ((first.toLong() * second + ONE / 2) / ONE).toInt()

    fun chain(modifiers: Iterable<Int>): Int = modifiers.fold(ONE) { acc, next -> chain(acc, next) }

    fun baseDamage(level: Int, power: Int, attack: Int, defense: Int): Int {
        val levelFactor = (2 * level / 5 + 2).toLong()
        return (levelFactor * power * attack / max(1, defense) / 50 + 2).toInt()
    }

    data class Hit(
        val level: Int,
        val power: Int,
        val attack: Int,
        val defense: Int,
        val spreadModifier: Int = ONE,
        /** Quarter-strength second strike from Parental Bond. */
        val echoModifier: Int = ONE,
        val weatherModifier: Int = ONE,
        val critical: Boolean = false,
        val stabModifier: Int = ONE,
        val typeMultiplier: Double = 1.0,
        val burned: Boolean = false,
        val finalModifier: Int = ONE
    )

    /** The sixteen equally likely results of one hit, lowest first. */
    fun rolls(hit: Hit): List<Int> {
        if (hit.typeMultiplier <= 0.0) return List(16) { 0 }
        var base = baseDamage(hit.level, hit.power, hit.attack, hit.defense)
        base = apply(base, hit.spreadModifier)
        base = apply(base, hit.echoModifier)
        base = apply(base, hit.weatherModifier)
        if (hit.critical) base = base * 3 / 2
        return (85..100).map { percent ->
            var damage = base * percent / 100
            damage = apply(damage, hit.stabModifier)
            damage = floor(damage * hit.typeMultiplier).toInt()
            if (hit.burned) damage /= 2
            max(1, apply(damage, hit.finalModifier))
        }
    }

    fun stageStat(stat: Int, stage: Int): Int {
        val s = stage.coerceIn(-6, 6)
        return if (s >= 0) stat * (2 + s) / 2 else stat * 2 / (2 - s)
    }

    fun hp(base: Int, level: Int, iv: Int, ev: Int): Int =
        if (base == 1) 1 else (2 * base + iv + ev / 4) * level / 100 + level + 10

    fun stat(base: Int, level: Int, iv: Int, ev: Int, naturePercent: Int): Int =
        ((2 * base + iv + ev / 4) * level / 100 + 5) * naturePercent / 100

    /**
     * Moves a known stat onto a different form's base value (Mega Evolution, Aegislash's
     * stances) while keeping the Pokémon's own training. The training is recovered from the
     * stat itself: every IV/EV total that would produce it is tried and the middle one used.
     */
    fun rebaseStat(actual: Int, oldBase: Int, newBase: Int, level: Int, naturePercent: Int): Int {
        if (oldBase == newBase) return actual
        fun at(base: Int, training: Int) = ((2 * base + training) * level / 100 + 5) * naturePercent / 100
        val fits = (0..94).filter { at(oldBase, it) == actual }
        if (fits.isEmpty()) return max(1, actual + (newBase - oldBase) * 2 * level / 100 * naturePercent / 100)
        return at(newBase, fits[fits.size / 2])
    }
}

/**
 * One use of a move: the possible results of each strike in order, and how likely each
 * number of strikes is.
 */
data class StrikePlan(
    val strikes: List<List<Int>>,
    val countOdds: Map<Int, Double> = mapOf(strikes.size to 1.0)
) {
    val minStrikes: Int get() = countOdds.keys.min()
    val maxStrikes: Int get() = countOdds.keys.max()
    val minDamage: Int get() = strikes.take(minStrikes).sumOf { it.min() }
    val maxDamage: Int get() = strikes.take(maxStrikes).sumOf { it.max() }
}

data class KoForecast(
    val outcome: CalcMoveOutcome,
    val label: String,
    /** Chance the target is down after [uses] uses, 0 to 1. */
    val chance: Double,
    val uses: Int
)

object KoOdds {
    /** Below this a multi-turn knockout is not worth promising. */
    private const val WORTH_SAYING = 0.10
    private const val CERTAIN = 0.99995

    /**
     * How many uses it takes to faint a target on [hp].
     *
     * @param first the opening use, which can differ from later ones (Multiscale)
     * @param endures the target hangs on at 1 HP through the very first strike (Sturdy, Focus Sash)
     */
    fun forecast(hp: Int, first: StrikePlan, later: StrikePlan = first, endures: Boolean = false): KoForecast {
        if (hp <= 0) return KoForecast(CalcMoveOutcome.KO, "Fainted", 1.0, 0)
        if (first.maxDamage <= 0) return KoForecast(CalcMoveOutcome.IMMUNE, "Immune", 0.0, 0)

        var dealt = DoubleArray(hp + 1).also { it[0] = 1.0 }
        for (use in 1..3) {
            dealt = afterUse(dealt, hp, if (use == 1) first else later, endures && use == 1)
            val chance = dealt[hp]
            if (chance >= CERTAIN) return named(use, 1.0)
            if (chance > 0.0 && (use == 1 || chance >= WORTH_SAYING)) return named(use, chance)
        }
        return KoForecast(CalcMoveOutcome.FOUR_HKO_PLUS, "4+ hits", 0.0, 4)
    }

    private fun named(use: Int, chance: Double): KoForecast {
        val word = if (use == 1) "OHKO" else "${use}HKO"
        val outcome = when (use) {
            1 -> if (chance >= 1.0) CalcMoveOutcome.GUARANTEED_OHKO else CalcMoveOutcome.LIKELY_OHKO
            2 -> CalcMoveOutcome.TWO_HKO
            else -> CalcMoveOutcome.THREE_HKO
        }
        return KoForecast(outcome, if (chance >= 1.0) word else "${percent(chance)} $word", chance, use)
    }

    private fun percent(chance: Double): String = when {
        chance < 0.01 -> "<1%"
        chance > 0.99 -> "99%"
        else -> "${(chance * 100).roundToInt()}%"
    }

    /** Damage dealt so far, as odds per total; everything at or past [hp] shares the last slot. */
    private fun afterUse(before: DoubleArray, hp: Int, plan: StrikePlan, endures: Boolean): DoubleArray {
        val result = DoubleArray(hp + 1)
        var running = before
        plan.strikes.forEachIndexed { index, rolls ->
            val next = DoubleArray(hp + 1)
            val share = 1.0 / rolls.size
            for (total in 0..hp) {
                val odds = running[total]
                if (odds == 0.0) continue
                if (total == hp) {
                    next[hp] += odds
                    continue
                }
                for (roll in rolls) {
                    val holdsOn = endures && index == 0 && total == 0
                    val landed = min(total + roll, if (holdsOn) hp - 1 else hp)
                    next[landed] += odds * share
                }
            }
            running = next
            val stopsHere = plan.countOdds[index + 1] ?: 0.0
            if (stopsHere > 0.0) for (i in 0..hp) result[i] += running[i] * stopsHere
        }
        return result
    }
}

/** Who acts first, worked out only from speeds; move priority is separate. */
enum class SpeedVerdict { YOU_FIRST, YOU_LIKELY, UNCLEAR, THEY_LIKELY, THEY_FIRST }

data class SpeedOutlook(
    val verdict: SpeedVerdict,
    val yourSpeed: Int,
    val theirMin: Int,
    val theirMax: Int,
    val theirGuess: Int?,
    val trickRoom: Boolean = false,
    /** The faster end of the range only happens with a Choice Scarf that hasn't been seen. */
    val scarfWouldFlip: Boolean = false
)

object SpeedCompare {
    /**
     * Only says "you move first" outright when no legal build of theirs is faster, including
     * an unseen Choice Scarf ([theirScarfMax]).
     */
    fun judge(
        yours: Int,
        theirMin: Int,
        theirMax: Int,
        theirGuess: Int?,
        theirScarfMax: Int = theirMax,
        trickRoom: Boolean = false
    ): SpeedOutlook {
        val plain = when {
            yours > max(theirMax, theirScarfMax) -> SpeedVerdict.YOU_FIRST
            yours < theirMin -> SpeedVerdict.THEY_FIRST
            yours > theirMax -> SpeedVerdict.YOU_LIKELY
            theirGuess == null || yours == theirGuess -> SpeedVerdict.UNCLEAR
            yours > theirGuess -> SpeedVerdict.YOU_LIKELY
            else -> SpeedVerdict.THEY_LIKELY
        }
        val verdict = if (!trickRoom) plain else when (plain) {
            SpeedVerdict.YOU_FIRST -> SpeedVerdict.THEY_FIRST
            SpeedVerdict.YOU_LIKELY -> SpeedVerdict.THEY_LIKELY
            SpeedVerdict.UNCLEAR -> SpeedVerdict.UNCLEAR
            SpeedVerdict.THEY_LIKELY -> SpeedVerdict.YOU_LIKELY
            SpeedVerdict.THEY_FIRST -> SpeedVerdict.YOU_FIRST
        }
        return SpeedOutlook(
            verdict = verdict,
            yourSpeed = yours,
            theirMin = theirMin,
            theirMax = theirMax,
            theirGuess = theirGuess,
            trickRoom = trickRoom,
            scarfWouldFlip = yours in (theirMax + 1)..theirScarfMax
        )
    }
}
