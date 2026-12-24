package net.battlepanel.calc

import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.api.moves.categories.DamageCategories
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.battles.MoveTarget
import com.cobblemon.mod.common.battles.ai.strongBattleAI.AIUtility
import net.battlepanel.BattleMoveSupport
import net.battlepanel.ItemPowerBoostParser
import kotlin.math.max
import kotlin.math.min

/** What the engine needs to know about a move. */
data class MoveFacts(
    val id: String,
    val type: String,
    val category: Category,
    val power: Int,
    val priority: Int = 0,
    val reach: Reach = Reach.ONE,
    val flags: MoveFlagEntry? = null
) {
    enum class Category { PHYSICAL, SPECIAL, STATUS }

    /** Who a move hits, for the multi-target damage cut in doubles. */
    enum class Reach { ONE, ALL_FOES, EVERYONE_NEARBY }
}

/** Where move data and the type chart come from; swapped for plain tables in tests. */
interface BattleRules {
    fun move(id: String, displayName: String): MoveFacts?
    fun effectiveness(attacking: String, defending: String): Double
    fun itemTypeBoost(itemId: String): Pair<String?, Double>?
}

/** Live data from the installed Cobblemon, so server-side move changes are picked up. */
object CobblemonRules : BattleRules {
    override fun move(id: String, displayName: String): MoveFacts? {
        val template = (BattleMoveSupport.moveLookupCandidates(id) + BattleMoveSupport.moveLookupCandidates(displayName))
            .distinct()
            .firstNotNullOfOrNull { Moves.getByName(it) } ?: return null
        return MoveFacts(
            id = normalizeToken(template.name),
            type = normalizeToken(template.elementalType.name),
            category = when (template.damageCategory) {
                DamageCategories.PHYSICAL -> MoveFacts.Category.PHYSICAL
                DamageCategories.SPECIAL -> MoveFacts.Category.SPECIAL
                else -> MoveFacts.Category.STATUS
            },
            power = template.power.toInt(),
            priority = template.priority,
            reach = when (template.target) {
                MoveTarget.allAdjacentFoes -> MoveFacts.Reach.ALL_FOES
                MoveTarget.allAdjacent -> MoveFacts.Reach.EVERYONE_NEARBY
                else -> MoveFacts.Reach.ONE
            },
            flags = MoveFlagDatabase.get(template.name)
        )
    }

    override fun effectiveness(attacking: String, defending: String): Double {
        val attack = ElementalTypes.get(attacking.lowercase()) ?: return 1.0
        val defend = ElementalTypes.get(defending.lowercase()) ?: return 1.0
        return AIUtility.getDamageMultiplier(attack, defend)
    }

    override fun itemTypeBoost(itemId: String): Pair<String?, Double>? =
        ItemPowerBoostParser.getBoostForItem(itemId)?.let { it.boostedType to it.multiplier }
}

class BattleDamageEngine(private val rules: BattleRules = CobblemonRules) {

    fun compute(
        snapshot: CalcBattleSnapshot,
        you: CalcPokemonSnapshot?,
        them: CalcPokemonSnapshot?,
        theirSet: EffectiveBattleSet,
        yourHpAfterHazards: Int,
        highlightSelectedMove: Boolean
    ): DamageComputationResult {
        if (you == null || them == null) return DamageComputationResult(emptyList(), emptyList())

        val yourFighter = Fighter.known(you)
        val yourFighterDefending = Fighter.known(you.copy(currentHp = yourHpAfterHazards.coerceIn(0, you.maxHp)))
        val theirFighter = Fighter.guessed(them, theirSet)

        val yourField = field(snapshot, yoursAttacking = true)
        val theirField = field(snapshot, yoursAttacking = false)

        val yourMoves = you.moveList.take(4).map { ref ->
            estimate(
                ref.id, ref.displayName, yourFighter, theirFighter, yourField,
                emphasized = highlightSelectedMove && normalizeToken(ref.id) == normalizeToken(snapshot.selectedMoveName)
            )
        }
        val theirMoves = theirSet.moves.map { slot ->
            estimate(
                BattleMoveSupport.resolveMoveId(slot.moveName), slot.moveName, theirFighter, yourFighterDefending, theirField,
                guessed = slot.state != InferenceValueState.REVEALED
            )
        }
        return DamageComputationResult(yourMoves, theirMoves, (yourMoves + theirMoves).flatMap { it.warnings }.distinct())
    }

    /** Types the opponent gets a same-type bonus with, and how hard each hits [target]. */
    fun typeThreats(attacker: CalcPokemonSnapshot?, target: CalcPokemonSnapshot?): List<TypeThreat> {
        if (attacker == null || target == null) return emptyList()
        return attacker.typeNames.map { type ->
            TypeThreat(type.lowercase(), target.typeNames.fold(1.0) { acc, own -> acc * rules.effectiveness(type, own) })
        }.sortedByDescending { it.multiplier }
    }

    /** The type chart plus anything already seen, such as a revealed Levitate; null for status moves. */
    fun matchup(moveId: String, displayName: String, attacker: CalcPokemonSnapshot, target: CalcPokemonSnapshot, snapshot: CalcBattleSnapshot): Double? {
        val move = rules.move(moveId, displayName) ?: return null
        if (move.category == MoveFacts.Category.STATUS) return null
        val you = Fighter.known(attacker)
        val them = Fighter.known(target)
        val field = field(snapshot, yoursAttacking = true)
        val ignoresAbility = you.ability in ABILITY_IGNORING || move.id in ABILITY_IGNORING_MOVES
        val ability = if (ignoresAbility && them.ability !in UNIGNORABLE) "" else them.ability
        return effectiveness(move, moveType(move, you, field), you, them, ability, field, linkedSetOf())
    }

    fun rockEffectiveness(target: CalcPokemonSnapshot): Double =
        target.typeNames.fold(1.0) { acc, own -> acc * rules.effectiveness("rock", own) }

    // ---------------------------------------------------------------- estimate

    fun estimate(
        moveId: String,
        displayName: String,
        attacker: Fighter,
        defender: Fighter,
        field: Field,
        guessed: Boolean = false,
        emphasized: Boolean = false
    ): DamageEstimate {
        val name = BattleMoveSupport.resolveDisplayName(displayName)
        val move = rules.move(moveId, name)
            ?: return unsupported(name, "Move not recognised", guessed, emphasized)
        if (move.category == MoveFacts.Category.STATUS) return status(name, move.type, guessed, emphasized)
        if (move.id in ONE_HIT_KO) return unsupported(name, "All-or-nothing knockout move", guessed, emphasized, move.type)
        if (move.id in UNPREDICTABLE) return unsupported(name, "Power can't be known ahead", guessed, emphasized, move.type)
        val attackerStats = attacker.stats
        val defenderStats = defender.stats
        if (attackerStats == null || defenderStats == null || defender.snapshot.typeNames.isEmpty()) {
            return unsupported(name, "Species data missing", guessed, emphasized, move.type)
        }

        val notes = linkedSetOf<String>()
        val ignoresAbility = attacker.ability in ABILITY_IGNORING || move.id in ABILITY_IGNORING_MOVES
        val defenderAbility = if (ignoresAbility && defender.ability !in UNIGNORABLE) "" else defender.ability

        val type = moveType(move, attacker, field)
        val effectiveness = effectiveness(move, type, attacker, defender, defenderAbility, field, notes)
        val maxHp = defender.maxHp
        val hp = defender.currentHp
        val fullHp = maxHp > 0 && hp >= maxHp

        fun result(
            minDamage: Int, maxDamage: Int, forecast: KoForecast,
            rolls: List<Int> = emptyList(), crit: StrikePlan? = null, hits: IntRange = 1..1
        ) = DamageEstimate(
            moveId = move.id,
            moveName = name,
            typeName = type,
            minDamage = minDamage,
            maxDamage = maxDamage,
            minPercent = percent(minDamage, maxHp),
            maxPercent = percent(maxDamage, maxHp),
            koLabel = forecast.label,
            koChance = forecast.chance,
            confidence = confidence(attacker, defender, guessed),
            warnings = notes.toList(),
            guessed = guessed,
            emphasized = emphasized,
            critMinDamage = crit?.minDamage,
            critMaxDamage = crit?.maxDamage,
            critMinPercent = crit?.let { percent(it.minDamage, maxHp) },
            critMaxPercent = crit?.let { percent(it.maxDamage, maxHp) },
            damageRolls = rolls,
            critDamageRolls = crit?.strikes?.firstOrNull().orEmpty(),
            minHits = hits.first,
            maxHits = hits.last,
            outcome = forecast.outcome
        )

        if (effectiveness == 0.0) {
            return result(0, 0, KoForecast(CalcMoveOutcome.IMMUNE, "Immune", 0.0, 0))
        }

        fixedDamage(move.id, attacker, defender)?.let { fixed ->
            val plan = StrikePlan(listOf(listOf(fixed.first, fixed.last).distinct()))
            return result(fixed.first, fixed.last, KoOdds.forecast(hp, plan, endures = endures(defender, defenderAbility, fullHp, notes)))
        }

        val powers = strikePowers(move, attacker, defender, field)
        if (powers.isEmpty() || powers.all { it <= 0 }) {
            return unsupported(name, "Power can't be known ahead", guessed, emphasized, move.type)
        }
        val category = category(move, attacker, defender, defenderAbility)
        val alwaysCrit = (move.id in ALWAYS_CRIT || (attacker.ability == "merciless" && defender.isPoisoned)) &&
            defenderAbility !in setOf("shellarmor", "battlearmor")
        if (alwaysCrit) notes += "$name always lands a critical hit"

        fun strikes(critical: Boolean, atFullHp: Boolean): List<List<Int>> = powers.mapIndexed { index, power ->
            val echo = attacker.ability == "parentalbond" && powers.size == 2 && index == 1 && move.id !in hitTable
            DamageMath.rolls(
                hit(
                    move, type, category, power, attacker, defender, defenderAbility, field, effectiveness,
                    critical = critical, atFullHp = atFullHp && index == 0, echo = echo, multiStrike = powers.size > 1
                )
            )
        }

        val odds = strikeOdds(move, attacker, powers.size)
        val opening = StrikePlan(strikes(alwaysCrit, fullHp), odds)
        val later = if (fullHp) StrikePlan(strikes(alwaysCrit, atFullHp = false), odds) else opening
        val crit = if (alwaysCrit || defenderAbility in setOf("shellarmor", "battlearmor")) null else StrikePlan(strikes(true, fullHp), odds)
        val forecast = KoOdds.forecast(hp, opening, later, endures(defender, defenderAbility, fullHp, notes))
        if (move.id in EVERY_STRIKE_ROLLS_TO_HIT) notes += "$name assumes every strike lands"
        return result(
            opening.minDamage, opening.maxDamage, forecast,
            rolls = opening.strikes.first(), crit = crit, hits = opening.minStrikes..opening.maxStrikes
        )
    }

    private fun endures(defender: Fighter, ability: String, fullHp: Boolean, notes: MutableSet<String>): Boolean {
        if (!fullHp || defender.maxHp <= 1) return false
        return when {
            ability == "sturdy" -> true.also { notes += "Sturdy survives the first hit on 1 HP" }
            defender.item == "focussash" -> true.also { notes += "Focus Sash survives the first hit on 1 HP" }
            else -> false
        }
    }

    // --------------------------------------------------------------- one strike

    private fun hit(
        move: MoveFacts, type: String, category: MoveFacts.Category, power: Int,
        attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field, effectiveness: Double,
        critical: Boolean, atFullHp: Boolean, echo: Boolean, multiStrike: Boolean
    ): DamageMath.Hit {
        val spread = when (move.reach) {
            MoveFacts.Reach.ONE -> false
            MoveFacts.Reach.ALL_FOES -> field.foesStanding > 1
            MoveFacts.Reach.EVERYONE_NEARBY -> field.foesStanding + field.alliesStanding > 1
        } || (move.id == "expandingforce" && field.terrain == "psychicterrain" && grounded(attacker, field) && field.foesStanding > 1)
        return DamageMath.Hit(
            level = attacker.snapshot.level,
            power = max(1, DamageMath.apply(power, powerModifier(move, type, category, power, attacker, defender, defenderAbility, field, multiStrike))),
            attack = attackStat(move, type, category, attacker, defender, defenderAbility, field, critical),
            defense = defenseStat(move, category, attacker, defender, defenderAbility, field, critical),
            spreadModifier = if (spread) 3072 else DamageMath.ONE,
            echoModifier = if (echo) 1024 else DamageMath.ONE,
            weatherModifier = weatherModifier(move.id, type, defender, field),
            critical = critical,
            stabModifier = stab(type, attacker),
            typeMultiplier = effectiveness,
            burned = attacker.snapshot.status.isStatus("burn") && category == MoveFacts.Category.PHYSICAL &&
                attacker.ability != "guts" && move.id != "facade",
            finalModifier = finalModifier(move, type, category, attacker, defender, defenderAbility, field, effectiveness, critical, atFullHp)
        )
    }

    private fun powerModifier(
        move: MoveFacts, type: String, category: MoveFacts.Category, power: Int,
        attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field, multiStrike: Boolean
    ): Int {
        val mods = mutableListOf<Int>()
        val flags = move.flags
        when (attacker.ability) {
            "technician" -> if (power <= 60) mods += 6144
            "toughclaws" -> if (flags?.isContact == true) mods += 5325
            "ironfist" -> if (flags?.isPunch == true) mods += 4915
            "strongjaw" -> if (flags?.isBite == true) mods += 6144
            "megalauncher" -> if (flags?.isPulse == true) mods += 6144
            "sharpness" -> if (flags?.isSlicing == true) mods += 6144
            "punkrock" -> if (flags?.isSound == true) mods += 5325
            "reckless" -> if (flags?.isRecoil == true) mods += 4915
            "sheerforce" -> if (flags?.hasSecondary == true) mods += 5325
            "sandforce" -> if (field.weather == "sandstorm" && type in setOf("rock", "ground", "steel")) mods += 5325
            "steelyspirit" -> if (type == "steel") mods += 6144
            "flareboost" -> if (category == MoveFacts.Category.SPECIAL && attacker.snapshot.status.isStatus("burn")) mods += 6144
            "toxicboost" -> if (category == MoveFacts.Category.PHYSICAL && attacker.isPoisoned) mods += 6144
            "aerilate", "pixilate", "refrigerate", "galvanize" -> if (move.type == "normal" && move.id !in KEEPS_ITS_TYPE) mods += 4915
            "normalize" -> if (move.id !in KEEPS_ITS_TYPE) mods += 4915
            "supremeoverlord" -> mods += SUPREME_OVERLORD[field.faintedAllies.coerceIn(0, 5)]
        }
        if (defenderAbility == "dryskin" && type == "fire") mods += 5120
        val auras = setOf(attacker.ability, defender.ability)
        if ("auraBreak".lowercase() in auras) {
            if ((type == "fairy" && "fairyaura" in auras) || (type == "dark" && "darkaura" in auras)) mods += 3072
        } else if ((type == "fairy" && "fairyaura" in auras) || (type == "dark" && "darkaura" in auras)) {
            mods += 5448
        }
        if (move.id == "knockoff" && canLoseItem(defender)) mods += 6144
        if ((move.id == "solarbeam" || move.id == "solarblade") && field.weather in setOf("rain", "sandstorm", "hail", "snow")) mods += 2048

        mods += itemPowerModifier(attacker, type, category)
        val attackerGrounded = grounded(attacker, field)
        when (field.terrain) {
            "electricterrain" -> if (attackerGrounded && type == "electric") mods += 5325
            "grassyterrain" -> {
                if (attackerGrounded && type == "grass") mods += 5325
                if (move.id in setOf("earthquake", "bulldoze", "magnitude") && grounded(defender, field)) mods += 2048
            }
            "psychicterrain" -> if (attackerGrounded && type == "psychic") mods += 5325
            "mistyterrain" -> if (type == "dragon" && grounded(defender, field)) mods += 2048
        }
        val total = DamageMath.chain(mods)
        // A Terastallized Pokémon's weak same-type moves are raised to 60 power.
        if (!multiStrike && attacker.isTerastallized && type == attacker.teraType && power in 1..59 && move.priority <= 0 && move.id !in VARIABLE_POWER) {
            val boosted = DamageMath.apply(power, total)
            if (boosted < 60) return DamageMath.ONE * 60 / power
        }
        return total
    }

    private fun itemPowerModifier(attacker: Fighter, type: String, category: MoveFacts.Category): List<Int> {
        val item = attacker.item
        if (item.isBlank()) return emptyList()
        when (item) {
            "muscleband" -> return if (category == MoveFacts.Category.PHYSICAL) listOf(4505) else emptyList()
            "wiseglasses" -> return if (category == MoveFacts.Category.SPECIAL) listOf(4505) else emptyList()
            "lifeorb", "expertbelt" -> return emptyList() // applied at the end of the formula
        }
        if (item.endsWith("gem") && item.removeSuffix("gem") == type) return listOf(5325)
        TYPE_ITEMS[item]?.let { return if (it == type) listOf(4915) else emptyList() }
        SPECIES_ORBS[item]?.let { (species, types) ->
            return if (type in types && species.any { it in attacker.speciesKey }) listOf(4915) else emptyList()
        }
        val parsed = rules.itemTypeBoost(item) ?: return emptyList()
        val boosted = parsed.first ?: return emptyList()
        return if (normalizeToken(boosted) == type) listOf(DamageMath.mod(parsed.second)) else emptyList()
    }

    private fun attackStat(
        move: MoveFacts, type: String, category: MoveFacts.Category,
        attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field, critical: Boolean
    ): Int {
        val physical = category == MoveFacts.Category.PHYSICAL
        val source = if (move.id == "foulplay") defender else attacker
        val stats = source.stats ?: return 1
        val statName = when {
            move.id == "bodypress" -> "def"
            physical -> "atk"
            else -> "spa"
        }
        var stage = source.snapshot.stageFor(statName)
        if (move.id == "spectralthief") stage = (stage + max(0, defender.snapshot.stageFor(statName))).coerceAtMost(6)
        if (defenderAbility == "unaware") stage = 0
        if (critical) stage = max(0, stage)
        var value = DamageMath.stageStat(stats.named(statName), stage)

        if (attacker.ability == "hustle" && physical) value = DamageMath.apply(value, 6144)
        val mods = mutableListOf<Int>()
        when (attacker.ability) {
            "hugepower", "purepower" -> if (physical) mods += 8192
            "guts" -> if (physical && attacker.snapshot.status.isAnyStatus()) mods += 6144
            "gorillatactics" -> if (physical) mods += 6144
            "solarpower" -> if (!physical && field.sunny) mods += 6144
            "defeatist" -> if (attacker.currentHp * 2 <= attacker.maxHp) mods += 2048
            "blaze" -> if (type == "fire" && attacker.isPinched) mods += 6144
            "torrent" -> if (type == "water" && attacker.isPinched) mods += 6144
            "overgrow" -> if (type == "grass" && attacker.isPinched) mods += 6144
            "swarm" -> if (type == "bug" && attacker.isPinched) mods += 6144
            "steelworker" -> if (type == "steel") mods += 6144
            "dragonsmaw" -> if (type == "dragon") mods += 6144
            "rockypayload" -> if (type == "rock") mods += 6144
            "transistor" -> if (type == "electric") mods += 5325
            "waterbubble" -> if (type == "water") mods += 8192
            "orichalcumpulse" -> if (physical && field.sunny) mods += 5461
            "hadronengine" -> if (!physical && field.terrain == "electricterrain") mods += 5461
            "protosynthesis" -> if (field.sunny && attacker.bestStat() == statName) mods += 5325
            "quarkdrive" -> if (field.terrain == "electricterrain" && attacker.bestStat() == statName) mods += 5325
        }
        when (defenderAbility) {
            "thickfat" -> if (type == "fire" || type == "ice") mods += 2048
            "heatproof", "waterbubble" -> if (type == "fire") mods += 2048
            "purifyingsalt" -> if (type == "ghost") mods += 2048
            "tabletsofruin" -> if (physical && attacker.ability != "tabletsofruin") mods += 3072
            "vesselofruin" -> if (!physical && attacker.ability != "vesselofruin") mods += 3072
        }
        val species = attacker.speciesKey
        when (attacker.item) {
            "choiceband" -> if (physical) mods += 6144
            "choicespecs" -> if (!physical) mods += 6144
            "lightball" -> if (species.startsWith("pikachu")) mods += 8192
            "thickclub" -> if (physical && (species.startsWith("cubone") || species.startsWith("marowak"))) mods += 8192
            "deepseatooth" -> if (!physical && species == "clamperl") mods += 8192
        }
        return max(1, DamageMath.apply(value, DamageMath.chain(mods)))
    }

    private fun defenseStat(
        move: MoveFacts, category: MoveFacts.Category,
        attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field, critical: Boolean
    ): Int {
        val stats = defender.stats ?: return 1
        val physical = category == MoveFacts.Category.PHYSICAL || move.id in HITS_PHYSICAL_DEFENSE
        val statName = if (physical) "def" else "spd"
        var stage = defender.snapshot.stageFor(statName)
        if (move.id in IGNORES_DEFENSE_STAGES || attacker.ability == "unaware") stage = 0
        if (critical) stage = min(0, stage)
        var value = DamageMath.stageStat(stats.named(statName), stage)
        if (field.weather == "sandstorm" && !physical && defender.snapshot.hasType("rock")) value = DamageMath.apply(value, 6144)
        if (field.weather == "snow" && physical && defender.snapshot.hasType("ice")) value = DamageMath.apply(value, 6144)

        val mods = mutableListOf<Int>()
        when (defenderAbility) {
            "furcoat" -> if (physical) mods += 8192
            "marvelscale" -> if (physical && defender.snapshot.status.isAnyStatus()) mods += 6144
            "grasspelt" -> if (physical && field.terrain == "grassyterrain") mods += 6144
            "protosynthesis" -> if (field.sunny && defender.bestStat() == statName) mods += 5325
            "quarkdrive" -> if (field.terrain == "electricterrain" && defender.bestStat() == statName) mods += 5325
        }
        if (attacker.ability == "swordofruin" && physical && defenderAbility != "swordofruin") mods += 3072
        if (attacker.ability == "beadsofruin" && !physical && defenderAbility != "beadsofruin") mods += 3072
        when (defender.item) {
            "eviolite" -> if (defender.snapshot.canEvolve) mods += 6144
            "assaultvest" -> if (!physical) mods += 6144
            "deepseascale" -> if (!physical && defender.speciesKey == "clamperl") mods += 8192
            "metalpowder" -> if (physical && defender.speciesKey == "ditto") mods += 8192
        }
        return max(1, DamageMath.apply(value, DamageMath.chain(mods)))
    }

    private fun finalModifier(
        move: MoveFacts, type: String, category: MoveFacts.Category,
        attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field,
        effectiveness: Double, critical: Boolean, atFullHp: Boolean
    ): Int {
        val mods = mutableListOf<Int>()
        val physical = category == MoveFacts.Category.PHYSICAL
        val screened = field.defenderSide.hasCondition("Aurora Veil") ||
            field.defenderSide.hasCondition(if (physical) "Reflect" else "Light Screen")
        if (screened && !critical && attacker.ability != "infiltrator" && move.id !in BREAKS_SCREENS) {
            mods += if (field.slotsPerSide > 1) 2732 else 2048
        }
        when (attacker.ability) {
            "neuroforce" -> if (effectiveness > 1.0) mods += 5120
            "sniper" -> if (critical) mods += 6144
            "tintedlens" -> if (effectiveness < 1.0) mods += 8192
        }
        val contact = move.flags?.isContact == true && attacker.ability != "longreach" && attacker.item != "protectivepads" &&
            !(attacker.item == "punchingglove" && move.flags.isPunch)
        when (defenderAbility) {
            "multiscale", "shadowshield" -> if (atFullHp) mods += 2048
            "filter", "solidrock", "prismarmor" -> if (effectiveness > 1.0) mods += 3072
            "punkrock" -> if (move.flags?.isSound == true) mods += 2048
            "icescales" -> if (!physical) mods += 2048
            "fluffy" -> {
                if (contact) mods += 2048
                if (type == "fire") mods += 8192
            }
        }
        when (attacker.item) {
            "expertbelt" -> if (effectiveness > 1.0) mods += 4915
            "lifeorb" -> mods += 5324
        }
        if (move.id in setOf("collisioncourse", "electrodrift") && effectiveness > 1.0) mods += 5461
        RESIST_BERRIES[defender.item]?.let { berryType ->
            if (berryType == type && (effectiveness > 1.0 || type == "normal") && attacker.ability !in setOf("unnerve", "asoneglastrier", "asonespectrier")) {
                mods += 2048
            }
        }
        return DamageMath.chain(mods)
    }

    private fun weatherModifier(moveId: String, type: String, defender: Fighter, field: Field): Int {
        if (defender.item == "utilityumbrella") return DamageMath.ONE
        return when {
            field.sunny -> when {
                type == "fire" || moveId == "hydrosteam" -> 6144
                type == "water" -> 2048
                else -> DamageMath.ONE
            }
            field.weather == "rain" -> when (type) {
                "water" -> 6144
                "fire" -> 2048
                else -> DamageMath.ONE
            }
            else -> DamageMath.ONE
        }
    }

    private fun stab(type: String, attacker: Fighter): Int {
        val original = attacker.originalTypes
        val adaptable = attacker.ability == "adaptability"
        if (!attacker.isTerastallized) {
            return if (type !in original) DamageMath.ONE else if (adaptable) 8192 else 6144
        }
        val tera = attacker.teraType
        if (tera == "stellar") return if (type in original) 8192 else 4915
        return when {
            type == tera && type in original -> if (adaptable) 9216 else 8192
            type == tera -> if (adaptable) 8192 else 6144
            type in original -> 6144
            else -> DamageMath.ONE
        }
    }

    // ------------------------------------------------------- types and immunity

    private fun moveType(move: MoveFacts, attacker: Fighter, field: Field): String {
        BattleMoveSupport.resolveIvyCudgelTypeName(
            moveIdOrName = move.id,
            speciesId = attacker.snapshot.speciesId ?: attacker.snapshot.speciesKey,
            formName = attacker.snapshot.formName,
            heldItemName = attacker.item,
            heldItemId = attacker.item,
            pokemonName = attacker.snapshot.speciesLabel
        )?.let { return it }
        val special = when (move.id) {
            "weatherball" -> when {
                field.weather == "rain" -> "water"
                field.sunny -> "fire"
                field.weather == "sandstorm" -> "rock"
                field.weather == "hail" || field.weather == "snow" -> "ice"
                else -> move.type
            }
            "terrainpulse" -> if (!grounded(attacker, field)) move.type else when (field.terrain) {
                "electricterrain" -> "electric"
                "grassyterrain" -> "grass"
                "mistyterrain" -> "fairy"
                "psychicterrain" -> "psychic"
                else -> move.type
            }
            "terablast" -> if (attacker.isTerastallized) attacker.teraType else move.type
            "revelationdance" -> attacker.snapshot.typeNames.firstOrNull()?.let(::normalizeToken) ?: move.type
            else -> null
        }
        if (special != null) return special
        if (move.id in KEEPS_ITS_TYPE) return move.type
        if (attacker.ability == "liquidvoice" && move.flags?.isSound == true) return "water"
        if (attacker.ability == "normalize") return "normal"
        if (move.type == "normal") {
            when (attacker.ability) {
                "pixilate" -> return "fairy"
                "aerilate" -> return "flying"
                "refrigerate" -> return "ice"
                "galvanize" -> return "electric"
            }
        }
        return move.type
    }

    private fun effectiveness(
        move: MoveFacts, type: String, attacker: Fighter, defender: Fighter, defenderAbility: String, field: Field, notes: MutableSet<String>
    ): Double {
        val seesThroughGhosts = attacker.ability == "scrappy" || attacker.ability == "mindseye"
        fun against(attacking: String): Double = defender.snapshot.typeNames.map(::normalizeToken).fold(1.0) { acc, own ->
            var part = rules.effectiveness(attacking, own)
            if (move.id == "freezedry" && own == "water") part = 2.0
            if (own == "ghost" && seesThroughGhosts && attacking in setOf("normal", "fighting")) part = 1.0
            if (own == "flying" && attacking == "ground" && part == 0.0 &&
                (move.id == "thousandarrows" || field.gravity || defender.item == "ironball")
            ) part = 1.0
            if (field.strongWinds && own == "flying" && part > 1.0) {
                part = 1.0
                notes += "Strong winds protect Flying types"
            }
            acc * part
        }

        var total = against(type)
        if (move.id == "flyingpress") total *= against("flying")
        if (attacker.isTerastallized && attacker.teraType == "stellar" && type == "stellar") {
            total = if (defender.isTerastallized) 2.0 else 1.0
        }
        if (total == 0.0) return 0.0

        if (type == "ground" && move.id != "thousandarrows" && !field.gravity && defender.item != "ironball") {
            if (defenderAbility == "levitate" || defender.item == "airballoon") return 0.0
        }
        if (ABSORBED_TYPE[defenderAbility]?.contains(type) == true) return 0.0
        val flags = move.flags
        val blocked = when (defenderAbility) {
            "bulletproof" -> flags?.isBullet == true
            "soundproof" -> flags?.isSound == true
            "windrider" -> flags?.isWind == true
            "queenlymajesty", "dazzling", "armortail" -> move.priority > 0
            "damp" -> move.id in setOf("explosion", "selfdestruct", "mindblown", "mistyexplosion")
            "wonderguard" -> total <= 1.0
            else -> false
        }
        if (blocked) return 0.0
        if (field.terrain == "psychicterrain" && move.priority > 0 && grounded(defender, field)) {
            notes += "Psychic Terrain blocks priority moves"
            return 0.0
        }
        if (defenderAbility == "terashell" && defender.currentHp >= defender.maxHp && total >= 1.0) return 0.5
        return total
    }

    private fun grounded(fighter: Fighter, field: Field): Boolean = when {
        field.gravity || fighter.item == "ironball" -> true
        fighter.snapshot.hasType("flying") -> false
        fighter.ability == "levitate" || fighter.item == "airballoon" -> false
        else -> true
    }

    // ----------------------------------------------------------- power and hits

    private fun category(move: MoveFacts, attacker: Fighter, defender: Fighter, defenderAbility: String): MoveFacts.Category {
        val picksBetterStat = move.id == "photongeyser" || move.id == "lightthatburnsthesky" ||
            (move.id == "terablast" && attacker.isTerastallized)
        if (!picksBetterStat) return move.category
        val stats = attacker.stats ?: return move.category
        val ignoreStages = defenderAbility == "unaware"
        val attack = DamageMath.stageStat(stats.atk, if (ignoreStages) 0 else attacker.snapshot.stageFor("atk"))
        val special = DamageMath.stageStat(stats.spa, if (ignoreStages) 0 else attacker.snapshot.stageFor("spa"))
        return if (attack > special) MoveFacts.Category.PHYSICAL else MoveFacts.Category.SPECIAL
    }

    /** Power of each strike in order; one entry for ordinary moves. */
    private fun strikePowers(move: MoveFacts, attacker: Fighter, defender: Fighter, field: Field): List<Int> {
        when (move.id) {
            "tripleaxel" -> return listOf(20, 40, 60)
            "triplekick" -> return listOf(10, 20, 30)
        }
        val power = power(move, attacker, defender, field)
        val most = hitTable[move.id]?.last ?: move.flags?.multihitMax?.takeIf { it > 1 }
        if (most != null) return List(most) { power }
        val doubled = attacker.ability == "parentalbond" && "noparentalbond" !in move.flags?.flags.orEmpty() &&
            (move.reach == MoveFacts.Reach.ONE || field.foesStanding + field.alliesStanding <= 1)
        return if (doubled) listOf(power, power) else listOf(power)
    }

    private fun strikeOdds(move: MoveFacts, attacker: Fighter, strikes: Int): Map<Int, Double> {
        val fewest = hitTable[move.id]?.first ?: move.flags?.multihitMin ?: strikes
        if (strikes == 5 && fewest == 2) {
            return when {
                attacker.ability == "skilllink" -> mapOf(5 to 1.0)
                attacker.item == "loadeddice" -> mapOf(4 to 0.5, 5 to 0.5)
                else -> mapOf(2 to 0.35, 3 to 0.35, 4 to 0.15, 5 to 0.15)
            }
        }
        return mapOf(strikes to 1.0)
    }

    private fun power(move: MoveFacts, attacker: Fighter, defender: Fighter, field: Field): Int {
        val p = move.power
        fun doubledIf(condition: Boolean) = if (condition) p * 2 else p
        return when (move.id) {
            // Friendship isn't visible to the client, so both assume the strongest case.
            "return", "frustration" -> 102
            "hex", "infernalparade" -> doubledIf(defender.snapshot.status.isAnyStatus())
            "venoshock", "barbbarrage" -> doubledIf(defender.isPoisoned)
            "facade" -> doubledIf(attacker.snapshot.status.isStatus("burn") || attacker.isPoisoned || attacker.snapshot.status.isStatus("paralysis"))
            "brine" -> doubledIf(defender.currentHp * 2 <= defender.maxHp)
            "acrobatics" -> doubledIf(attacker.item.isBlank())
            "wakeupslap" -> doubledIf(defender.snapshot.status.isStatus("sleep"))
            "smellingsalts" -> doubledIf(defender.snapshot.status.isStatus("paralysis"))
            "weatherball" -> doubledIf(field.weather.isNotBlank())
            "terrainpulse" -> doubledIf(field.terrain.isNotBlank() && grounded(attacker, field))
            "risingvoltage" -> doubledIf(field.terrain == "electricterrain" && grounded(defender, field))
            "expandingforce" -> if (field.terrain == "psychicterrain" && grounded(attacker, field)) p * 3 / 2 else p
            "mistyexplosion" -> if (field.terrain == "mistyterrain" && grounded(attacker, field)) p * 3 / 2 else p
            "psyblade" -> if (field.terrain == "electricterrain") p * 3 / 2 else p
            "storedpower", "powertrip" -> 20 + 20 * attacker.boosts()
            "punishment" -> min(200, 60 + 20 * defender.boosts())
            "lastrespects" -> min(5050, 50 + 50 * field.faintedAllies)
            "eruption", "waterspout", "dragonenergy" ->
                if (attacker.maxHp <= 0) p else max(1, p * attacker.currentHp / attacker.maxHp)
            "wringout", "crushgrip" -> if (defender.maxHp <= 0) p else max(1, 120 * defender.currentHp / defender.maxHp)
            "hardpress" -> if (defender.maxHp <= 0) p else max(1, 100 * defender.currentHp / defender.maxHp)
            "reversal", "flail" -> {
                val ratio = if (attacker.maxHp <= 0) 48 else attacker.currentHp * 48 / attacker.maxHp
                when {
                    ratio < 2 -> 200
                    ratio < 5 -> 150
                    ratio < 10 -> 100
                    ratio < 17 -> 80
                    ratio < 33 -> 40
                    else -> 20
                }
            }
            "electroball" -> {
                val ratio = attacker.stagedSpeed() / max(1, defender.stagedSpeed())
                listOf(40, 60, 80, 120, 150)[ratio.coerceIn(0, 4)]
            }
            "gyroball" -> min(150, 25 * defender.stagedSpeed() / max(1, attacker.stagedSpeed()) + 1)
            "lowkick", "grassknot" -> weightPower(defender.snapshot.weightKg)
            "heavyslam", "heatcrash" -> weightRatioPower(attacker.snapshot.weightKg, defender.snapshot.weightKg)
            else -> p
        }
    }

    private fun weightPower(kg: Double?): Int = when {
        kg == null -> 60
        kg >= 200 -> 120
        kg >= 100 -> 100
        kg >= 50 -> 80
        kg >= 25 -> 60
        kg >= 10 -> 40
        else -> 20
    }

    private fun weightRatioPower(attackerKg: Double?, defenderKg: Double?): Int {
        if (attackerKg == null || defenderKg == null || defenderKg <= 0.0) return 60
        val ratio = attackerKg / defenderKg
        return when {
            ratio >= 5 -> 120
            ratio >= 4 -> 100
            ratio >= 3 -> 80
            ratio >= 2 -> 60
            else -> 40
        }
    }

    private fun fixedDamage(moveId: String, attacker: Fighter, defender: Fighter): IntRange? = when (moveId) {
        "seismictoss", "nightshade" -> attacker.snapshot.level.let { it..it }
        "psywave" -> max(1, attacker.snapshot.level / 2)..max(1, attacker.snapshot.level * 3 / 2)
        "dragonrage" -> 40..40
        "sonicboom" -> 20..20
        "superfang", "naturesmadness", "ruination" -> max(1, defender.currentHp / 2).let { it..it }
        "finalgambit" -> max(1, attacker.currentHp).let { it..it }
        "endeavor" -> max(0, defender.currentHp - attacker.currentHp).let { it..it }
        else -> null
    }

    private fun canLoseItem(defender: Fighter): Boolean {
        val item = defender.item
        if (item.isBlank() || MegaForms.isStone(item)) return false
        val species = defender.speciesKey
        return when {
            item.endsWith("plate") && "arceus" in species -> false
            item.endsWith("memory") && "silvally" in species -> false
            item.endsWith("drive") && "genesect" in species -> false
            item.endsWith("mask") && "ogerpon" in species -> false
            item.startsWith("griseous") && "giratina" in species -> false
            item.endsWith("iumz") -> false
            else -> true
        }
    }

    // ------------------------------------------------------------------ results

    private fun percent(damage: Int, maxHp: Int): Double = if (maxHp <= 0) 0.0 else damage * 100.0 / maxHp

    /** High only when nothing that feeds the number was guessed. */
    private fun confidence(attacker: Fighter, defender: Fighter, guessed: Boolean): DamageConfidence = when {
        guessed -> DamageConfidence.LOW
        attacker.estimated || defender.estimated -> DamageConfidence.MEDIUM
        else -> DamageConfidence.HIGH
    }

    /** A Pokémon as the calculation sees it: names normalized, stats settled. */
    class Fighter(
        val snapshot: CalcPokemonSnapshot,
        itemName: String?,
        abilityName: String?,
        val stats: CalcStats?,
        val estimated: Boolean
    ) {
        val item: String = normalizeToken(itemName)
        val ability: String = normalizeToken(abilityName).replace("(", "").replace(")", "")
        val speciesKey: String = normalizeToken((snapshot.speciesKey ?: snapshot.speciesId).orEmpty().substringAfter(':'))
        val teraType: String = normalizeToken(snapshot.teraType)
        val isTerastallized: Boolean = teraType.isNotBlank()
        val originalTypes: Set<String> = snapshot.originalTypeNames.ifEmpty { snapshot.typeNames }.map(::normalizeToken).toSet()
        val maxHp: Int = if (snapshot.exactHpValues) snapshot.maxHp else stats?.hp ?: snapshot.maxHp
        val currentHp: Int = if (snapshot.exactHpValues) snapshot.currentHp else
            // Opponents report whole percents, so round up: a sliver of health is still health.
            ((maxHp.toLong() * snapshot.currentHp + 99) / 100).toInt().coerceIn(0, maxHp)
        val isPoisoned: Boolean = snapshot.status.isStatus("poison")
        val isPinched: Boolean get() = currentHp * 3 <= maxHp

        fun boosts(): Int = snapshot.statStages.values.filter { it > 0 }.sum()
        fun stagedSpeed(): Int = DamageMath.stageStat(stats?.spe ?: 0, snapshot.stageFor("spe"))
        fun bestStat(): String {
            val s = stats ?: return ""
            return listOf("atk", "def", "spa", "spd", "spe").maxByOrNull { DamageMath.stageStat(s.named(it), snapshot.stageFor(it)) }.orEmpty()
        }

        companion object {
            fun known(snapshot: CalcPokemonSnapshot) =
                Fighter(snapshot, snapshot.itemName, snapshot.abilityName, snapshot.actualStats, snapshot.statsEstimated)

            fun guessed(snapshot: CalcPokemonSnapshot, set: EffectiveBattleSet): Fighter {
                val base = snapshot.baseStats
                val stats = if (base != null && set.spread != null) BuildProfiles.stats(base, snapshot.level, set.spread) else snapshot.actualStats
                return Fighter(snapshot, set.item.first, set.ability.first, stats, estimated = true)
            }
        }
    }

    data class Field(
        val weather: String = "",
        val terrain: String = "",
        val gravity: Boolean = false,
        val strongWinds: Boolean = false,
        val defenderSide: CalcSideState = CalcSideState(emptyMap()),
        val slotsPerSide: Int = 1,
        val foesStanding: Int = 1,
        /** The attacker's partners, not counting the attacker. */
        val alliesStanding: Int = 0,
        val faintedAllies: Int = 0
    ) {
        val sunny: Boolean get() = weather == "harshsunlight" || weather == "sun"
    }

    private fun field(snapshot: CalcBattleSnapshot, yoursAttacking: Boolean): Field {
        val actives = listOf(snapshot.playerActive, snapshot.opponentActive)
        val weatherOff = actives.any { normalizeToken(it?.abilityName) in setOf("cloudnine", "airlock") }
        val ownTeam = if (yoursAttacking) snapshot.playerTeam else snapshot.opponentTeam
        val foes = if (yoursAttacking) snapshot.opponentActiveCount else snapshot.playerActiveCount
        val allies = if (yoursAttacking) snapshot.playerActiveCount else snapshot.opponentActiveCount
        return Field(
            weather = if (weatherOff) "" else normalizeToken(snapshot.weather),
            terrain = normalizeToken(snapshot.terrain),
            gravity = snapshot.gravity,
            strongWinds = !weatherOff && actives.any { normalizeToken(it?.abilityName) == "deltastream" },
            defenderSide = if (yoursAttacking) snapshot.opponentSide else snapshot.playerSide,
            slotsPerSide = max(snapshot.playerSlots, snapshot.opponentSlots),
            foesStanding = max(1, foes),
            alliesStanding = max(0, allies - 1),
            faintedAllies = ownTeam.count { it.currentHp <= 0 }
        )
    }

    companion object {
        fun status(moveName: String, typeName: String? = null, guessed: Boolean = false, emphasized: Boolean = false) = DamageEstimate(
            moveId = normalizeToken(moveName), moveName = moveName, typeName = typeName,
            minDamage = null, maxDamage = null, minPercent = null, maxPercent = null,
            koLabel = "Status", confidence = if (guessed) DamageConfidence.LOW else DamageConfidence.HIGH,
            guessed = guessed, emphasized = emphasized, outcome = CalcMoveOutcome.STATUS
        )

        fun unsupported(
            moveName: String, reason: String, guessed: Boolean = false, emphasized: Boolean = false, typeName: String? = null
        ) = DamageEstimate(
            moveId = normalizeToken(moveName), moveName = moveName, typeName = typeName,
            minDamage = null, maxDamage = null, minPercent = null, maxPercent = null,
            koLabel = "--", confidence = DamageConfidence.LOW, warnings = listOf(reason), supported = false,
            guessed = guessed, emphasized = emphasized, outcome = CalcMoveOutcome.UNSUPPORTED
        )

        private val hitTable = mapOf("populationbomb" to 10..10, "tripleaxel" to 3..3, "triplekick" to 3..3)
        private val EVERY_STRIKE_ROLLS_TO_HIT = setOf("populationbomb", "tripleaxel", "triplekick")
        private val ONE_HIT_KO = setOf("fissure", "sheercold", "guillotine", "horndrill")
        private val UNPREDICTABLE = setOf(
            "counter", "mirrorcoat", "metalburst", "bide", "comeuppance", "beatup", "fling", "naturalgift",
            "spitup", "present", "magnitude", "trumpcard"
        )
        private val VARIABLE_POWER = setOf(
            "lowkick", "grassknot", "heavyslam", "heatcrash", "electroball", "gyroball", "reversal", "flail",
            "eruption", "waterspout", "dragonenergy", "storedpower", "powertrip", "punishment", "wringout", "crushgrip", "hardpress"
        )
        private val KEEPS_ITS_TYPE = setOf(
            "weatherball", "terrainpulse", "terablast", "revelationdance", "judgment", "multiattack", "technoblast",
            "naturalgift", "struggle", "hiddenpower"
        )
        private val ALWAYS_CRIT = setOf("stormthrow", "frostbreath", "zippyzap", "surgingstrikes", "wickedblow", "flowertrick")
        private val HITS_PHYSICAL_DEFENSE = setOf("psyshock", "psystrike", "secretsword")
        private val IGNORES_DEFENSE_STAGES = setOf("sacredsword", "chipaway", "darkestlariat")
        private val BREAKS_SCREENS = setOf("brickbreak", "psychicfangs", "ragingbull")
        private val ABILITY_IGNORING = setOf("moldbreaker", "turboblaze", "teravolt")
        private val ABILITY_IGNORING_MOVES = setOf("photongeyser", "lightthatburnsthesky", "sunsteelstrike", "moongeistbeam")
        private val UNIGNORABLE = setOf("shadowshield", "prismarmor")
        private val SUPREME_OVERLORD = listOf(4096, 4506, 4915, 5325, 5734, 6144)
        private val ABSORBED_TYPE = mapOf(
            "eartheater" to setOf("ground"),
            "waterabsorb" to setOf("water"), "stormdrain" to setOf("water"), "dryskin" to setOf("water"),
            "flashfire" to setOf("fire"), "wellbakedbody" to setOf("fire"),
            "voltabsorb" to setOf("electric"), "lightningrod" to setOf("electric"), "motordrive" to setOf("electric"),
            "sapsipper" to setOf("grass")
        )
        private val TYPE_ITEMS = mapOf(
            "charcoal" to "fire", "charcoalstick" to "fire", "flameplate" to "fire",
            "mysticwater" to "water", "seaincense" to "water", "waveincense" to "water", "splashplate" to "water",
            "miracleseed" to "grass", "roseincense" to "grass", "meadowplate" to "grass",
            "magnet" to "electric", "zapplate" to "electric",
            "nevermeltice" to "ice", "icicleplate" to "ice",
            "blackbelt" to "fighting", "fistplate" to "fighting",
            "poisonbarb" to "poison", "toxicplate" to "poison",
            "softsand" to "ground", "earthplate" to "ground",
            "sharpbeak" to "flying", "skyplate" to "flying",
            "twistedspoon" to "psychic", "oddincense" to "psychic", "mindplate" to "psychic",
            "silverpowder" to "bug", "insectplate" to "bug",
            "hardstone" to "rock", "rockincense" to "rock", "stoneplate" to "rock",
            "spelltag" to "ghost", "spookyplate" to "ghost",
            "dragonfang" to "dragon", "dracoplate" to "dragon",
            "blackglasses" to "dark", "dreadplate" to "dark",
            "metalcoat" to "steel", "ironplate" to "steel",
            "silkscarf" to "normal",
            "fairyfeather" to "fairy", "pixieplate" to "fairy"
        )
        private val SPECIES_ORBS: Map<String, Pair<Set<String>, Set<String>>> = mapOf(
            "adamantorb" to (setOf("dialga") to setOf("steel", "dragon")),
            "adamantcrystal" to (setOf("dialga") to setOf("steel", "dragon")),
            "lustrousorb" to (setOf("palkia") to setOf("water", "dragon")),
            "lustrousglobe" to (setOf("palkia") to setOf("water", "dragon")),
            "griseousorb" to (setOf("giratina") to setOf("ghost", "dragon")),
            "griseouscore" to (setOf("giratina") to setOf("ghost", "dragon")),
            "souldew" to (setOf("latias", "latios") to setOf("psychic", "dragon")),
            "hearthflamemask" to (setOf("ogerpon") to ALL_TYPES),
            "wellspringmask" to (setOf("ogerpon") to ALL_TYPES),
            "cornerstonemask" to (setOf("ogerpon") to ALL_TYPES)
        )
        private val ALL_TYPES: Set<String> get() = setOf(
            "normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground",
            "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy", "stellar"
        )
        private val RESIST_BERRIES = mapOf(
            "occaberry" to "fire", "passhoberry" to "water", "wacanberry" to "electric", "rindoberry" to "grass",
            "yacheberry" to "ice", "chopleberry" to "fighting", "kebiaberry" to "poison", "shucaberry" to "ground",
            "cobaberry" to "flying", "payapaberry" to "psychic", "tangaberry" to "bug", "chartiberry" to "rock",
            "kasibberry" to "ghost", "habanberry" to "dragon", "colburberry" to "dark", "babiriberry" to "steel",
            "chilanberry" to "normal", "roseliberry" to "fairy"
        )
    }
}

internal fun CalcStats.named(stat: String): Int = when (stat) {
    "hp" -> hp
    "atk" -> atk
    "def" -> def
    "spa" -> spa
    "spd" -> spd
    else -> spe
}

/** Cobblemon, Showdown and chat messages spell statuses differently; compare by family. */
internal fun String?.isStatus(family: String): Boolean {
    val value = normalizeToken(this)
    return when (family) {
        "burn" -> value in setOf("burn", "brn", "burned")
        "poison" -> value in setOf("poison", "psn", "poisoned", "poisonbadly", "badpoison", "badlypoisoned", "toxic", "tox")
        "paralysis" -> value in setOf("paralysis", "paralyze", "paralyzed", "par")
        "sleep" -> value in setOf("sleep", "asleep", "slp")
        "frozen" -> value in setOf("frozen", "freeze", "frz")
        else -> false
    }
}

internal fun String?.isAnyStatus(): Boolean =
    listOf("burn", "poison", "paralysis", "sleep", "frozen").any { isStatus(it) }
