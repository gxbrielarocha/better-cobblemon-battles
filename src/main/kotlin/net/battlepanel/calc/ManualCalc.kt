package net.battlepanel.calc

import net.battlepanel.BattleMoveSupport
import java.util.UUID

enum class CalcField { YOURS, THEIRS, MOVE, YOUR_BOOST, THEIR_BOOST, EV, NATURE, IV, ABILITY, ITEM }

data class CalcKey(val field: CalcField, val stat: String = "")

/** One line of the calculator. A null [value] was left blank; [seen] ones are known from the battle. */
data class CalcRow(
    val key: CalcKey, val label: String, val value: String?, val seen: Boolean = false,
    /** Only for boosts: true when the player changed it to something other than what is in play. */
    val whatIf: Boolean = false
)

data class CalcSheet(
    val youAttack: Boolean,
    val rows: List<CalcRow>,
    /** Blank rows. Blank stats could be anything, so they widen [result]; a blank ability or item isn't counted. */
    val blank: List<CalcField>,
    val result: DamageEstimate? = null,
    val message: String? = null,
    /** Hardest and weakest outcome, when they differ. */
    val knockouts: Pair<String, String>? = null,
    /** What the target has left, since the knockout odds depend on it. */
    val targetHp: Int = 100,
    /** Outcome at the top of the range; [result] carries the one at the bottom. */
    val bestCase: CalcMoveOutcome? = result?.outcome,
    /** Something was entered for this matchup, so there is something to reset. */
    val edited: Boolean = false
)

/** What the player has entered about one opposing Pokémon. Everything starts empty. */
data class FoeInputs(
    val evs: Map<String, Int> = emptyMap(),
    /** -1 lowered by the nature, 0 neutral, 1 raised. */
    val natures: Map<String, Int> = emptyMap(),
    val iv: Int? = null,
    val ability: String? = null,
    val item: String? = null
)

/**
 * The calculator the player fills in. It never guesses a stat, item, ability or move for the
 * opponent: a blank stat covers everything it could be, so each entry narrows the answer.
 */
class ManualCalc(private val rules: BattleRules = CobblemonRules) {
    private val engine = BattleDamageEngine(rules)
    private val inputs = mutableMapOf<UUID, FoeInputs>()
    /** Stat stages the player wants to try out, by Pokémon and stat. */
    private val boosts = mutableMapOf<UUID, Map<String, Int>>()
    private var battle: UUID? = null
    private var youAttack = true
    private var yoursId: UUID? = null
    private var theirsId: UUID? = null
    private var moveId: String? = null
    private var lastKey: Any? = null
    private var lastSheet: CalcSheet? = null

    fun swap() {
        youAttack = !youAttack
        moveId = null
    }

    fun sheet(snapshot: CalcBattleSnapshot): CalcSheet {
        follow(snapshot)
        // Drawn every frame, so only work it out again when something changed.
        val key = listOf(snapshot.copy(selectedMoveName = null), inputs.toMap(), boosts.toMap(), youAttack, yoursId, theirsId, moveId)
        lastSheet?.let { if (key == lastKey) return it }
        return work(snapshot).copy(edited = edited(snapshot)).also {
            lastKey = key
            lastSheet = it
        }
    }

    private fun work(snapshot: CalcBattleSnapshot): CalcSheet {
        val nowYou = yours(snapshot) ?: return CalcSheet(youAttack, emptyList(), emptyList(), message = "Your Pokémon isn't ready yet")
        val nowFoe = theirs(snapshot) ?: return CalcSheet(youAttack, emptyList(), emptyList(), message = "No opponent seen yet")
        val you = nowYou.withStages(boosts[nowYou.uuid].orEmpty())
        val foe = nowFoe.withStages(boosts[nowFoe.uuid].orEmpty())
        val rows = mutableListOf(
            CalcRow(CalcKey(CalcField.YOURS), "Yours", you.speciesLabel),
            CalcRow(CalcKey(CalcField.THEIRS), "Theirs", "${foe.speciesLabel} Lv${foe.level}")
        )
        val move = moves(you, foe).let { all -> all.firstOrNull { it.id == moveId } ?: all.firstOrNull() }
            ?: return CalcSheet(youAttack, rows, emptyList(), message = if (youAttack) "No attacking moves" else "They haven't shown an attacking move yet")
        rows += CalcRow(CalcKey(CalcField.MOVE), "Move", move.displayName)

        val entered = inputs[foe.uuid] ?: FoeInputs()
        val ability = seenAbility(foe) ?: entered.ability
        val item = seenItem(foe) ?: entered.item
        val facts = rules.move(move.id, move.displayName)
        val (attacking, defending) = boostStats(facts)
        fun boostRow(yours: Boolean, stat: String) {
            val stage = (if (yours) you else foe).stageFor(stat)
            rows += CalcRow(
                CalcKey(if (yours) CalcField.YOUR_BOOST else CalcField.THEIR_BOOST, stat), "${if (yours) "Your" else "Their"} ${name(stat)}",
                if (stage > 0) "+$stage" else "$stage", whatIf = stage != (if (yours) nowYou else nowFoe).stageFor(stat)
            )
        }
        attacking.forEach { boostRow(youAttack, it) }
        defending.forEach { boostRow(!youAttack, it) }
        val needed = neededStats(facts, ability, youAttack)
        needed.forEach { stat ->
            rows += CalcRow(CalcKey(CalcField.EV, stat), "${name(stat)} EVs", entered.evs[stat]?.toString())
            if (stat != "hp") rows += CalcRow(CalcKey(CalcField.NATURE, stat), "${name(stat)} nature", entered.natures[stat]?.let(::natureName))
        }
        if (needed.isNotEmpty()) rows += CalcRow(CalcKey(CalcField.IV), "IVs", entered.iv?.toString())
        rows += CalcRow(CalcKey(CalcField.ABILITY), "Ability", ability, seen = seenAbility(foe) != null)
        rows += CalcRow(CalcKey(CalcField.ITEM), "Item", if (item == NO_ITEM) "None / other" else item, seen = seenItem(foe) != null)

        val blank = rows.filter { it.value == null }.map { it.key.field }.distinct()
        val results = spreads(foe, needed, entered).mapNotNull { estimate(snapshot, you, foe, move, it, ability, item) }
        val weakest = results.minByOrNull { it.minPercent ?: 0.0 } ?: return CalcSheet(youAttack, rows, blank)
        val hardest = results.maxBy { it.maxPercent ?: 0.0 }
        return CalcSheet(
            youAttack, rows, blank,
            weakest.copy(
                minDamage = results.mapNotNull { it.minDamage }.minOrNull(), maxDamage = results.mapNotNull { it.maxDamage }.maxOrNull(),
                maxPercent = hardest.maxPercent
            ),
            knockouts = (hardest.koLabel to weakest.koLabel).takeIf { it.first != it.second },
            targetHp = (if (youAttack) foe else you).hpPercent(),
            bestCase = hardest.outcome
        )
    }

    /** Every lowest and highest combination the blank stats allow; just one once they are all filled in. */
    private fun spreads(foe: CalcPokemonSnapshot, needed: List<String>, entered: FoeInputs): List<CalcStats> {
        val base = foe.baseStats ?: return emptyList()
        fun value(stat: String, iv: Int, ev: Int, nature: Int): Int {
            val from = when (stat) { "hp" -> base.hp; "atk" -> base.atk; "def" -> base.def; "spa" -> base.spa; "spd" -> base.spd; else -> base.spe }
            return if (stat == "hp") DamageMath.hp(from, foe.level, entered.iv ?: iv, entered.evs[stat] ?: ev)
            else DamageMath.stat(from, foe.level, entered.iv ?: iv, entered.evs[stat] ?: ev, 100 + 10 * (entered.natures[stat] ?: nature))
        }
        var combinations = listOf(emptyMap<String, Int>())
        listOf("hp", "atk", "def", "spa", "spd", "spe").forEach { stat ->
            val options = if (stat in needed) listOf(value(stat, 0, 0, -1), value(stat, 31, 252, 1)).distinct() else listOf(value(stat, 0, 0, 0))
            combinations = combinations.flatMap { done -> options.map { done + (stat to it) } }
        }
        return combinations.map { CalcStats(it.getValue("hp"), it.getValue("atk"), it.getValue("def"), it.getValue("spa"), it.getValue("spd"), it.getValue("spe")) }
    }

    private fun estimate(
        snapshot: CalcBattleSnapshot, you: CalcPokemonSnapshot, foe: CalcPokemonSnapshot, move: CalcMoveRef,
        stats: CalcStats, ability: String?, item: String?
    ): DamageEstimate? {
        val held = item.takeUnless { it == NO_ITEM }
        val target = foe.copy(actualStats = stats, abilityName = ability, itemName = held, statsEstimated = false)
        val set = EffectiveBattleSet(
            speciesId = foe.speciesId,
            item = held to InferenceValueState.MANUAL,
            ability = ability to InferenceValueState.MANUAL,
            spread = null,
            sourceLabel = "Entered by hand",
            moves = if (youAttack) emptyList() else listOf(InferenceMoveSlot(move.displayName, InferenceValueState.REVEALED))
        )
        val attacker = if (youAttack) you.copy(moveList = listOf(move)) else you.copy(moveList = emptyList())
        val field = snapshot.copy(
            opponentTeam = snapshot.opponentTeam.map { if (it.uuid == foe.uuid) target else it },
            playerActive = attacker, playerActiveUuid = you.uuid, opponentActive = target, opponentActiveUuid = foe.uuid
        )
        val result = engine.compute(field, attacker, target, set, you.currentHp, highlightSelectedMove = false)
        return (if (youAttack) result.yourMoves else result.opponentMoves).firstOrNull()
    }

    fun step(key: CalcKey, by: Int, snapshot: CalcBattleSnapshot) {
        follow(snapshot)
        val you = yours(snapshot) ?: return
        val foe = theirs(snapshot) ?: return
        val entered = inputs[foe.uuid] ?: FoeInputs()
        when (key.field) {
            CalcField.YOURS -> {
                yoursId = cycle(yourTeam(snapshot).map { it.uuid }, you.uuid, by)
                if (youAttack) moveId = null
            }
            CalcField.THEIRS -> {
                theirsId = cycle(theirTeam(snapshot).map { it.uuid }, foe.uuid, by)
                if (!youAttack) moveId = null
            }
            CalcField.MOVE -> {
                val all = moves(you, foe).map { it.id }
                moveId = cycle(all, moveId ?: all.firstOrNull(), by)
            }
            CalcField.YOUR_BOOST -> stepBoost(you, key.stat, by)
            CalcField.THEIR_BOOST -> stepBoost(foe, key.stat, by)
            CalcField.EV -> inputs[foe.uuid] = entered.copy(evs = entered.evs.with(key.stat, stepNumber(entered.evs[key.stat], by, 252)))
            CalcField.IV -> inputs[foe.uuid] = entered.copy(iv = stepNumber(entered.iv, by, 31))
            CalcField.NATURE -> inputs[foe.uuid] = entered.copy(
                natures = entered.natures.with(key.stat, cycleOrBlank(listOf(0, 1, -1), entered.natures[key.stat], by))
            )
            CalcField.ABILITY -> if (seenAbility(foe) == null) inputs[foe.uuid] = entered.copy(ability = cycleOrBlank(foe.legalAbilities, entered.ability, by))
            CalcField.ITEM -> if (seenItem(foe) == null) inputs[foe.uuid] = entered.copy(item = cycleOrBlank(ITEMS, entered.item, by))
        }
    }

    private fun stepBoost(pokemon: CalcPokemonSnapshot, stat: String, by: Int) {
        val live = pokemon.stageFor(stat)
        val mine = boosts[pokemon.uuid].orEmpty()
        val wanted = ((mine[stat] ?: live) + by).coerceIn(-6, 6)
        // Back at the real value it follows the battle again.
        boosts[pokemon.uuid] = mine.with(stat, wanted.takeIf { it != live })
    }

    private fun edited(snapshot: CalcBattleSnapshot): Boolean {
        val foe = theirs(snapshot)?.uuid
        return inputs[foe]?.let { it != FoeInputs() } == true || !boosts[foe].isNullOrEmpty() || !boosts[yours(snapshot)?.uuid].isNullOrEmpty()
    }

    /** Forgets what was entered about the two Pokémon being compared. */
    fun reset(snapshot: CalcBattleSnapshot) {
        follow(snapshot)
        theirs(snapshot)?.let { inputs.remove(it.uuid); boosts.remove(it.uuid) }
        yours(snapshot)?.let { boosts.remove(it.uuid) }
    }

    private fun follow(snapshot: CalcBattleSnapshot) {
        if (battle == snapshot.battleId) return
        battle = snapshot.battleId
        inputs.clear()
        boosts.clear()
        yoursId = null
        theirsId = null
        moveId = null
        youAttack = true
    }

    private fun yourTeam(snapshot: CalcBattleSnapshot) = snapshot.playerTeam.filter { it.currentHp > 0 && it.actualStats != null }
    private fun theirTeam(snapshot: CalcBattleSnapshot) = snapshot.opponentTeam.filter { it.currentHp > 0 && it.baseStats != null }

    private fun yours(snapshot: CalcBattleSnapshot) = yourTeam(snapshot).let { team ->
        team.firstOrNull { it.uuid == yoursId } ?: team.firstOrNull { it.uuid == snapshot.playerActiveUuid } ?: team.firstOrNull()
    }

    private fun theirs(snapshot: CalcBattleSnapshot) = theirTeam(snapshot).let { team ->
        team.firstOrNull { it.uuid == theirsId } ?: team.firstOrNull { it.uuid == snapshot.opponentActiveUuid } ?: team.firstOrNull()
    }

    /** Your own moves, or only the ones they have actually used. */
    private fun moves(you: CalcPokemonSnapshot, foe: CalcPokemonSnapshot): List<CalcMoveRef> =
        (if (youAttack) you.moveList else foe.revealedMoves.map { CalcMoveRef(BattleMoveSupport.resolveMoveId(it), it) })
            .filter { ref -> rules.move(ref.id, ref.displayName).let { it != null && it.category != MoveFacts.Category.STATUS } }

    companion object {
        const val NO_ITEM = OpponentInferenceService.NO_ITEM

        private val ITEMS = listOf(NO_ITEM) + OpponentInferenceService.COMMON_ITEMS +
            listOf("Muscle Band", "Wise Glasses", "Light Ball", "Thick Club", "Booster Energy")
        private val FIXED = setOf(
            "seismictoss", "nightshade", "superfang", "ruination", "naturesmadness", "dragonrage", "sonicboom", "finalgambit"
        )
        private val HITS_DEFENSE = setOf("psyshock", "psystrike", "secretsword")
        private val EITHER_CATEGORY = setOf("photongeyser", "lightthatburnsthesky", "terablast")

        /** Stats whose boosts matter for this move: the attacker's, then the target's. */
        fun boostStats(move: MoveFacts?): Pair<List<String>, List<String>> {
            if (move == null || move.id in FIXED) return emptyList<String>() to emptyList()
            val physical = move.category == MoveFacts.Category.PHYSICAL
            val either = move.id in EITHER_CATEGORY
            val attacking = when {
                move.id == "foulplay" -> emptyList()
                move.id == "bodypress" -> listOf("def")
                either -> listOf("atk", "spa")
                else -> listOf(if (physical) "atk" else "spa")
            }
            val defending = when {
                either -> listOf("def", "spd")
                physical || move.id in HITS_DEFENSE -> listOf("def")
                else -> listOf("spd")
            }
            return attacking to (if (move.id == "foulplay") listOf("atk") + defending else defending)
        }

        /** The opponent's stats that change the answer, so nothing pointless has to be entered. */
        fun neededStats(move: MoveFacts?, ability: String?, youAttack: Boolean): List<String> {
            if (move == null) return emptyList()
            val stats = linkedSetOf<String>()
            if (youAttack) {
                stats += "hp"
                if (move.id !in FIXED) {
                    if (move.category == MoveFacts.Category.PHYSICAL || move.id in HITS_DEFENSE || move.id in EITHER_CATEGORY) stats += "def"
                    if (move.category == MoveFacts.Category.SPECIAL && move.id !in HITS_DEFENSE || move.id in EITHER_CATEGORY) stats += "spd"
                    if (move.id == "foulplay") stats += "atk"
                }
            } else when (move.id) {
                "finalgambit" -> stats += "hp"
                "bodypress" -> stats += "def"
                "foulplay" -> Unit
                in FIXED -> Unit
                in EITHER_CATEGORY -> stats += listOf("atk", "spa")
                else -> stats += if (move.category == MoveFacts.Category.PHYSICAL) "atk" else "spa"
            }
            if (move.id == "gyroball" || move.id == "electroball") stats += "spe"
            // These raise whichever stat is highest, so all of them matter.
            if (normalizeToken(ability) in setOf("protosynthesis", "quarkdrive")) stats += listOf("atk", "def", "spa", "spd", "spe")
            return stats.toList()
        }

        private fun <T> Map<String, T>.with(key: String, value: T?): Map<String, T> = if (value == null) this - key else this + (key to value)

        /** Blank sits between the maximum and 0, so stepping past either end clears the row. */
        fun stepNumber(current: Int?, by: Int, max: Int): Int? = when {
            current == null -> if (by > 0) 0 else max
            current == max && by > 0 -> null
            current == 0 && by < 0 -> null
            else -> (current + by).coerceIn(0, max)
        }

        /** Blank comes round again after the last option. */
        fun <T : Any> cycleOrBlank(options: List<T>, current: T?, by: Int): T? = cycle(listOf(null) + options, current, by)

        fun <T> cycle(options: List<T>, current: T?, by: Int): T? {
            if (options.isEmpty()) return null
            val at = options.indexOf(current)
            if (at < 0) return if (by > 0) options.first() else options.last()
            return options[Math.floorMod(at + Integer.signum(by), options.size)]
        }

        private fun seenAbility(foe: CalcPokemonSnapshot): String? = foe.abilityName ?: foe.legalAbilities.singleOrNull()
        private fun seenItem(foe: CalcPokemonSnapshot): String? = if (foe.itemGone) NO_ITEM else foe.itemName
        private fun natureName(value: Int) = when (value) { 1 -> "Raised"; -1 -> "Lowered"; else -> "Neutral" }
        private fun name(stat: String) = when (stat) {
            "hp" -> "HP"; "atk" -> "Atk"; "def" -> "Def"; "spa" -> "SpA"; "spd" -> "SpD"; else -> "Spe"
        }
    }
}
