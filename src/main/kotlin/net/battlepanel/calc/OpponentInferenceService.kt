package net.battlepanel.calc

import net.battlepanel.BattleMoveSupport

/** What the player has picked by hand for one opponent, by value so new reveals can't shift it. */
data class ScoutChoice(
    val item: String? = null,
    val ability: String? = null,
    val spreadLabel: String? = null
) {
    val isEmpty: Boolean get() = item == null && ability == null && spreadLabel == null
}

/**
 * Fills in what isn't known about the opponent, and keeps track of which parts are guesses.
 *
 * Order of trust: seen in this battle, picked by the player, a common published set for the
 * exact species, then an ordinary build worked out from base stats. Wild Pokémon are treated
 * as untrained and never given a competitive moveset or item.
 */
class OpponentInferenceService(
    private val resolveMoveId: (String) -> String = BattleMoveSupport::resolveMoveId,
    private val resolveMoveName: (String) -> String = BattleMoveSupport::resolveDisplayName
) {
    fun infer(
        opponent: CalcPokemonSnapshot?,
        commonSet: BattleSetEntry?,
        wild: Boolean,
        choice: ScoutChoice = ScoutChoice()
    ): EffectiveBattleSet {
        if (opponent == null) {
            return EffectiveBattleSet(
                speciesId = null,
                item = null to InferenceValueState.UNKNOWN,
                ability = null to InferenceValueState.UNKNOWN,
                spread = null,
                sourceLabel = "No opponent",
                moves = emptyList()
            )
        }
        val set = commonSet.takeUnless { wild }
        val spreads = spreadOptions(opponent, set, wild)
        val items = itemOptions(opponent, set)
        val abilities = abilityOptions(opponent, set)

        val pickedSpread = choice.spreadLabel?.let { label -> spreads.firstOrNull { it.label == label } }
        return EffectiveBattleSet(
            speciesId = opponent.speciesKey ?: opponent.speciesId,
            item = when {
                opponent.itemName != null -> opponent.itemName to InferenceValueState.REVEALED
                opponent.itemGone -> null to InferenceValueState.REVEALED
                choice.item == NO_ITEM -> null to InferenceValueState.MANUAL
                choice.item != null -> choice.item to InferenceValueState.MANUAL
                else -> items.first().let { it to if (it == null) InferenceValueState.UNKNOWN else InferenceValueState.GUESSED }
            },
            ability = when {
                opponent.abilityName != null -> opponent.abilityName to InferenceValueState.REVEALED
                choice.ability != null -> choice.ability to InferenceValueState.MANUAL
                else -> abilities.first().let { it to if (it == null) InferenceValueState.UNKNOWN else InferenceValueState.GUESSED }
            },
            spread = pickedSpread?.copy(state = InferenceValueState.MANUAL) ?: spreads.firstOrNull(),
            sourceLabel = when {
                wild -> "Wild Pokémon"
                set != null -> "Common set"
                else -> "Base stats"
            },
            moves = moves(opponent, set),
            itemOptions = items,
            abilityOptions = abilities,
            spreadOptions = spreads
        )
    }

    private fun spreadOptions(opponent: CalcPokemonSnapshot, set: BattleSetEntry?, wild: Boolean): List<InferenceSpread> {
        val base = opponent.baseStats ?: return emptyList()
        val published = set?.spreads?.firstOrNull()?.let {
            InferenceSpread(
                nature = it.nature,
                evs = CalcStats(
                    it.evs["hp"] ?: 0, it.evs["atk"] ?: 0, it.evs["def"] ?: 0,
                    it.evs["spa"] ?: 0, it.evs["spd"] ?: 0, it.evs["spe"] ?: 0
                ),
                ivs = CalcStats(31, 31, 31, 31, 31, 31),
                label = "Common set",
                state = InferenceValueState.GUESSED
            )
        }
        return listOfNotNull(published) + BuildProfiles.forSpecies(base, wild)
    }

    private fun itemOptions(opponent: CalcPokemonSnapshot, set: BattleSetEntry?): List<String?> {
        // A guessed Mega Stone would silently swap in a whole new form, so those are only
        // ever offered as a manual choice.
        val guess = set?.items?.firstOrNull()?.displayName?.takeUnless(MegaForms::isStone)
        val others = set?.items.orEmpty().map { it.displayName }.filterNot(MegaForms::isStone) +
            MegaForms.stonesFor(opponent.speciesId) + COMMON_ITEMS + NO_ITEM
        return listOf(guess) + others.distinctBy(::normalizeToken).filter { normalizeToken(it) != normalizeToken(guess) }
    }

    private fun abilityOptions(opponent: CalcPokemonSnapshot, set: BattleSetEntry?): List<String?> {
        val legal = opponent.legalAbilities.distinctBy(::normalizeToken)
        // Published names are only trusted when the installed game agrees the species can have them.
        val published = set?.abilities?.firstOrNull()?.displayName
            ?.let { name -> if (legal.isEmpty()) name else legal.firstOrNull { normalizeToken(it) == normalizeToken(name) } }
        val guess = legal.singleOrNull() ?: published
        return listOf(guess) + legal.filter { normalizeToken(it) != normalizeToken(guess) }
    }

    private fun moves(opponent: CalcPokemonSnapshot, set: BattleSetEntry?): List<InferenceMoveSlot> {
        fun key(name: String) = normalizeToken(resolveMoveId(name))
        val seen = opponent.revealedMoves.distinctBy(::key)
        val seenKeys = seen.map(::key).toSet()
        val guesses = set?.moves.orEmpty()
            .filterNot { it.displayName.equals("Other", ignoreCase = true) }
            .distinctBy { key(it.id.ifBlank { it.displayName }) }
            .filter { key(it.id.ifBlank { it.displayName }) !in seenKeys }
            .take((4 - seen.size).coerceAtLeast(0))
        return seen.map { InferenceMoveSlot(resolveMoveName(it), InferenceValueState.REVEALED) } +
            guesses.map { InferenceMoveSlot(resolveMoveName(it.displayName), InferenceValueState.GUESSED) }
    }

    companion object {
        const val NO_ITEM = "No item"

        internal val COMMON_ITEMS = listOf(
            "Leftovers", "Life Orb", "Choice Band", "Choice Specs", "Choice Scarf",
            "Assault Vest", "Focus Sash", "Eviolite", "Expert Belt", "Air Balloon", "Heavy-Duty Boots"
        )
    }
}
