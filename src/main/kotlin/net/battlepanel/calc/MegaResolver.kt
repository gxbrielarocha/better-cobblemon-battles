package net.battlepanel.calc

/**
 * Shows a Pokémon holding its own Mega Stone as the Mega it is about to become, since Mega
 * Evolution happens before either side attacks.
 */
class MegaResolver(private val findSpecies: (String) -> BattleSpeciesEntry?) {

    data class Result(val pokemon: CalcPokemonSnapshot, val ability: String?)

    /** Null when nothing changes: wrong stone, already Mega, or the side has used its Mega. */
    fun evolve(pokemon: CalcPokemonSnapshot?, itemName: String?, team: List<CalcPokemonSnapshot>): Result? {
        pokemon ?: return null
        if (isMega(pokemon)) return null
        if (team.any { it.uuid != pokemon.uuid && isMega(it) }) return null
        val entry = MegaForms.match(pokemon.speciesId, itemName) ?: return null
        // A regional or battle form can't use the original's stone.
        if (!isOrdinaryForm(pokemon)) return null
        val form = findSpecies(entry.formKey) ?: return null
        val newBase = form.baseStats?.let { CalcStats(it.hp, it.atk, it.def, it.spa, it.spd, it.spe) } ?: return null

        return Result(
            pokemon.copy(
                speciesKey = form.speciesKey,
                speciesLabel = form.displayName,
                formName = form.formName ?: "Mega",
                baseStats = newBase,
                actualStats = rebase(pokemon.actualStats, pokemon.baseStats, newBase, pokemon.level, pokemon.natureName),
                typeNames = if (pokemon.teraType == null) form.typeNames else pokemon.typeNames,
                originalTypeNames = form.typeNames,
                abilityName = entry.ability,
                legalAbilities = listOf(entry.ability),
                weightKg = form.weightKg ?: pokemon.weightKg
            ),
            entry.ability
        )
    }

    private fun isOrdinaryForm(pokemon: CalcPokemonSnapshot): Boolean {
        val form = normalizeToken(pokemon.formName)
        return form.isBlank() || form in setOf("normal", "base", "standard", "male", "female") ||
            form == normalizeToken(pokemon.speciesId?.substringAfter(':'))
    }

    companion object {
        fun isMega(pokemon: CalcPokemonSnapshot): Boolean =
            normalizeToken(pokemon.formName).startsWith("mega") || Regex("-mega(-[xy])?$").containsMatchIn(pokemon.speciesKey.orEmpty())

        /** Moves real stats onto a new form, keeping the Pokémon's own IVs, EVs and nature. HP never changes. */
        fun rebase(actual: CalcStats?, from: CalcStats?, to: CalcStats, level: Int, nature: String?): CalcStats? {
            if (actual == null || from == null || from == to) return actual
            fun move(stat: String) = DamageMath.rebaseStat(
                actual.named(stat), from.named(stat), to.named(stat), level, Natures.percent(nature, stat)
            )
            return CalcStats(actual.hp, move("atk"), move("def"), move("spa"), move("spd"), move("spe"))
        }
    }
}
