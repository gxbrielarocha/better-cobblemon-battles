package net.battlepanel.calc

import java.util.UUID

data class CalcMoveRef(
    val id: String,
    val displayName: String
)

data class CalcStats(
    val hp: Int,
    val atk: Int,
    val def: Int,
    val spa: Int,
    val spd: Int,
    val spe: Int
)

data class CalcSideState(
    val sideConditions: Map<String, Int>
) {
    fun hasCondition(condition: String): Boolean {
        val needle = normalizeToken(condition)
        return sideConditions.any { normalizeToken(it.key) == needle }
    }

    fun layersFor(condition: String): Int {
        val needle = normalizeToken(condition)
        return sideConditions.entries.firstOrNull { normalizeToken(it.key) == needle }?.value ?: 0
    }
}

data class CalcPokemonSnapshot(
    val uuid: UUID,
    val displayName: String,
    val speciesId: String?,
    val speciesKey: String?,
    val speciesLabel: String,
    val formName: String?,
    val level: Int,
    val currentHp: Int,
    val maxHp: Int,
    val exactHpValues: Boolean,
    val status: String?,
    val typeNames: List<String>,
    val teraType: String?,
    val itemName: String?,
    val abilityName: String?,
    val revealedMoves: List<String>,
    val statStages: Map<String, Int>,
    val moveList: List<CalcMoveRef>,
    val baseStats: CalcStats?,
    val actualStats: CalcStats?,
    val canEvolve: Boolean,
    val weightKg: Double? = null,
    /** True when [actualStats] were worked out from a guess and not read from the game. */
    val statsEstimated: Boolean = false,
    /** Types before Terastallizing; empty means the same as [typeNames]. */
    val originalTypeNames: List<String> = emptyList(),
    val natureName: String? = null,
    val legalAbilities: List<String> = emptyList(),
    /** The held item is known to be gone (eaten, knocked off, stolen). */
    val itemGone: Boolean = false,
    /** Whose it is, in a battle with several trainers on that side. */
    val trainer: String? = null
) {
    /** HP as the game shows it: rounded up, and only 0 when it has fainted. */
    fun hpPercent(hp: Int = currentHp): Int = if (maxHp <= 0) 0 else shownPercent(hp.toDouble() / maxHp)

    fun stageFor(statName: String): Int {
        val needles = statLookupCandidates(statName)
        return statStages.entries.firstOrNull { statLookupCandidates(it.key).any(needles::contains) }?.value ?: 0
    }

    /** The same Pokémon with some stat stages replaced; [changed] uses short names such as "atk". */
    fun withStages(changed: Map<String, Int>): CalcPokemonSnapshot =
        if (changed.isEmpty()) this
        else copy(statStages = statStages.filterKeys { old -> changed.keys.none { it in statLookupCandidates(old) } } + changed)

    fun hasType(typeName: String): Boolean {
        val needle = normalizeToken(typeName)
        return typeNames.any { normalizeToken(it) == needle }
    }

    companion object {
        /** The small allowance stops 0.5f-style rounding noise adding a whole percent. */
        fun shownPercent(fraction: Double): Int =
            if (fraction <= 0.0) 0 else kotlin.math.ceil(fraction * 100 - 0.001).toInt().coerceIn(1, 100)
    }
}

data class CalcBattleSnapshot(
    val battleId: UUID,
    val turn: Int,
    val weather: String?,
    val terrain: String?,
    val playerSide: CalcSideState,
    val opponentSide: CalcSideState,
    val playerTeam: List<CalcPokemonSnapshot>,
    val opponentTeam: List<CalcPokemonSnapshot>,
    val playerActiveUuid: UUID?,
    val opponentActiveUuid: UUID?,
    val playerActive: CalcPokemonSnapshot?,
    val opponentActive: CalcPokemonSnapshot?,
    val selectedMoveName: String?,
    val compatNotes: List<String> = emptyList(),
    val trickRoom: Boolean = false,
    val gravity: Boolean = false,
    val wildBattle: Boolean = false,
    val playerSlots: Int = 1,
    val opponentSlots: Int = 1,
    val playerActiveCount: Int = 1,
    val opponentActiveCount: Int = 1
) {
    fun fingerprint(): String {
        val sb = StringBuilder()
        sb.append("21:[")
        sb.append(CalcSnapshotEncoder.encodeToken(battleId.toString()))
        sb.append(CalcSnapshotEncoder.encodeToken(turn.toString()))
        sb.append(CalcSnapshotEncoder.encodeToken(weather))
        sb.append(CalcSnapshotEncoder.encodeToken(terrain))
        sb.append(CalcSnapshotEncoder.encodeMap(playerSide.sideConditions))
        sb.append(CalcSnapshotEncoder.encodeMap(opponentSide.sideConditions))
        sb.append(CalcSnapshotEncoder.encodeToken(playerActiveUuid?.toString()))
        sb.append(CalcSnapshotEncoder.encodeToken(opponentActiveUuid?.toString()))
        sb.append(CalcSnapshotEncoder.encodePokemonList(playerTeam))
        sb.append(CalcSnapshotEncoder.encodePokemonList(opponentTeam))
        sb.append(CalcSnapshotEncoder.encodeToken(playerActive.fingerprintPart()))
        sb.append(CalcSnapshotEncoder.encodeToken(opponentActive.fingerprintPart()))
        sb.append(CalcSnapshotEncoder.encodeToken(selectedMoveName))
        sb.append(CalcSnapshotEncoder.encodeList(compatNotes))
        listOf(trickRoom, gravity, wildBattle, playerSlots, opponentSlots, playerActiveCount, opponentActiveCount)
            .forEach { sb.append(CalcSnapshotEncoder.encodeToken(it.toString())) }
        sb.append("]")
        return sb.toString()
    }

    fun findPlayer(uuid: UUID?): CalcPokemonSnapshot? = playerTeam.firstOrNull { it.uuid == uuid }

    fun findOpponent(uuid: UUID?): CalcPokemonSnapshot? = opponentTeam.firstOrNull { it.uuid == uuid }
}

/** How a detail about the opponent is known. */
enum class InferenceValueState {
    /** A reasonable assumption, nothing more. */
    GUESSED,
    /** Seen in this battle. */
    REVEALED,
    /** Picked by the player in the Scout tab. */
    MANUAL,
    UNKNOWN;

    val isCertain: Boolean get() = this == REVEALED || this == MANUAL
}

data class InferenceMoveSlot(
    val moveName: String,
    val state: InferenceValueState
)

data class InferenceSpread(
    val nature: String,
    val evs: CalcStats,
    val ivs: CalcStats,
    /** Plain-language name such as "Fast attacker". */
    val label: String,
    val state: InferenceValueState
)

/**
 * Everything assumed about the opponent for one calculation. Each option list starts with
 * the default, so stepping through it always comes back round to "what the mod thinks".
 */
data class EffectiveBattleSet(
    val speciesId: String?,
    val item: Pair<String?, InferenceValueState>,
    val ability: Pair<String?, InferenceValueState>,
    val spread: InferenceSpread?,
    val sourceLabel: String,
    val moves: List<InferenceMoveSlot>,
    val itemOptions: List<String?> = emptyList(),
    val abilityOptions: List<String?> = emptyList(),
    val spreadOptions: List<InferenceSpread> = emptyList()
)

enum class CalcMoveOutcome {
    GUARANTEED_OHKO,
    LIKELY_OHKO,
    TWO_HKO,
    THREE_HKO,
    FOUR_HKO_PLUS,
    KO,
    IMMUNE,
    STATUS,
    UNSUPPORTED;

    val isOhko: Boolean get() = this == GUARANTEED_OHKO || this == LIKELY_OHKO
    val isGuaranteedOhko: Boolean get() = this == GUARANTEED_OHKO
    val isLikelyOhko: Boolean get() = this == LIKELY_OHKO
}

enum class DamageConfidence {
    HIGH,
    MEDIUM,
    LOW
}

data class DamageEstimate(
    val moveId: String,
    val moveName: String,
    val typeName: String? = null,
    val minDamage: Int?,
    val maxDamage: Int?,
    val minPercent: Double?,
    val maxPercent: Double?,
    val koLabel: String,
    val koChance: Double = 0.0,
    val confidence: DamageConfidence,
    val warnings: List<String> = emptyList(),
    val supported: Boolean = true,
    /** The opponent hasn't shown this move; it's only common on the species. */
    val guessed: Boolean = false,
    val emphasized: Boolean = false,
    val critMinDamage: Int? = null,
    val critMaxDamage: Int? = null,
    val critMinPercent: Double? = null,
    val critMaxPercent: Double? = null,
    val damageRolls: List<Int> = emptyList(),
    val critDamageRolls: List<Int> = emptyList(),
    val minHits: Int = 1,
    val maxHits: Int = 1,
    val outcome: CalcMoveOutcome
)

data class DamageComputationResult(
    val yourMoves: List<DamageEstimate>,
    val opponentMoves: List<DamageEstimate>,
    val warnings: List<String> = emptyList()
)

/** One of the opponent's own types and how hard it hits the Pokémon being viewed. */
data class TypeThreat(val typeName: String, val multiplier: Double)

data class CalcPreviewTab(
    val uuid: UUID,
    val label: String,
    val hpPercent: Int,
    val isSelected: Boolean,
    val isActive: Boolean,
    val isDisabled: Boolean,
    val trainer: String? = null
)

/** Everything the panel needs for one frame. */
data class CalcRenderModel(
    val snapshot: CalcBattleSnapshot,
    val selectedPlayer: CalcPokemonSnapshot?,
    val selectedOpponent: CalcPokemonSnapshot?,
    val playerTabs: List<CalcPreviewTab>,
    val opponentTabs: List<CalcPreviewTab>,
    /** Viewing a matchup other than the one on the field. */
    val isPreview: Boolean,
    val opponentSet: EffectiveBattleSet,
    val yourMoves: List<DamageEstimate>,
    val opponentMoves: List<DamageEstimate>,
    val speed: SpeedOutlook? = null,
    val threats: List<TypeThreat> = emptyList(),
    /** HP after entry hazards; the current HP when already on the field. */
    val yourHpOnEntry: Int = 0,
    val hazardNote: String? = null,
    val notes: List<String> = emptyList(),
    /** A battle against a player: only facts, no estimates. */
    val fairPlay: Boolean = false
)

internal fun CalcPokemonSnapshot?.fingerprintPart(): String {
    if (this == null) return "-1:"
    val sb = StringBuilder()
    sb.append("27:[")
    sb.append(CalcSnapshotEncoder.encodeToken(uuid.toString()))
    sb.append(CalcSnapshotEncoder.encodeToken(displayName))
    sb.append(CalcSnapshotEncoder.encodeToken(speciesId))
    sb.append(CalcSnapshotEncoder.encodeToken(speciesKey))
    sb.append(CalcSnapshotEncoder.encodeToken(speciesLabel))
    sb.append(CalcSnapshotEncoder.encodeToken(formName))
    sb.append(CalcSnapshotEncoder.encodeToken(level.toString()))
    sb.append(CalcSnapshotEncoder.encodeToken(currentHp.toString()))
    sb.append(CalcSnapshotEncoder.encodeToken(maxHp.toString()))
    sb.append(CalcSnapshotEncoder.encodeToken(exactHpValues.toString()))
    sb.append(CalcSnapshotEncoder.encodeToken(status))
    sb.append(CalcSnapshotEncoder.encodeToken(itemName))
    sb.append(CalcSnapshotEncoder.encodeToken(abilityName))
    sb.append(CalcSnapshotEncoder.encodeList(typeNames))
    sb.append(CalcSnapshotEncoder.encodeList(revealedMoves))
    sb.append(CalcSnapshotEncoder.encodeMoveRefs(moveList))
    sb.append(CalcSnapshotEncoder.encodeMap(statStages))
    sb.append(CalcSnapshotEncoder.encodeToken(teraType))
    sb.append(CalcSnapshotEncoder.encodeStats(baseStats))
    sb.append(CalcSnapshotEncoder.encodeStats(actualStats))
    sb.append(CalcSnapshotEncoder.encodeToken(canEvolve.toString()))
    sb.append(CalcSnapshotEncoder.encodeDouble(weightKg))
    sb.append(CalcSnapshotEncoder.encodeToken(statsEstimated.toString()))
    sb.append(CalcSnapshotEncoder.encodeList(originalTypeNames))
    sb.append(CalcSnapshotEncoder.encodeToken(natureName))
    sb.append(CalcSnapshotEncoder.encodeList(legalAbilities))
    sb.append(CalcSnapshotEncoder.encodeToken(itemGone.toString()))
    sb.append("]")
    return sb.toString()
}

internal object CalcSnapshotEncoder {
    fun encodeToken(token: String?): String {
        return if (token == null) "-1:" else "${token.length}:$token"
    }

    fun encodeList(items: List<String>): String {
        val sb = StringBuilder()
        sb.append(items.size).append(":[")
        for (item in items) {
            sb.append(encodeToken(item))
        }
        sb.append("]")
        return sb.toString()
    }

    fun encodeMap(map: Map<String, Int>): String {
        val sorted = map.entries.sortedBy { it.key }
        val sb = StringBuilder()
        sb.append(sorted.size).append(":[")
        for (entry in sorted) {
            sb.append(encodeToken(entry.key))
            sb.append(encodeToken(entry.value.toString()))
        }
        sb.append("]")
        return sb.toString()
    }

    fun encodeMoveRefs(moves: List<CalcMoveRef>): String {
        val sb = StringBuilder()
        sb.append(moves.size).append(":[")
        for (m in moves) {
            sb.append(encodeToken(m.id))
            sb.append(encodeToken(m.displayName))
        }
        sb.append("]")
        return sb.toString()
    }

    fun encodeStats(stats: CalcStats?): String {
        if (stats == null) return encodeToken(null)
        val sb = StringBuilder()
        sb.append("6:[")
        sb.append(encodeToken(stats.hp.toString()))
        sb.append(encodeToken(stats.atk.toString()))
        sb.append(encodeToken(stats.def.toString()))
        sb.append(encodeToken(stats.spa.toString()))
        sb.append(encodeToken(stats.spd.toString()))
        sb.append(encodeToken(stats.spe.toString()))
        sb.append("]")
        return sb.toString()
    }

    fun encodeDouble(value: Double?): String {
        return if (value == null) encodeToken(null) else encodeToken(value.toBits().toString())
    }

    fun encodePokemonList(pokemon: List<CalcPokemonSnapshot>): String {
        val sb = StringBuilder()
        sb.append(pokemon.size).append(":[")
        for (p in pokemon) {
            sb.append(encodeToken(p.fingerprintPart()))
        }
        sb.append("]")
        return sb.toString()
    }
}

internal fun normalizeToken(value: String?): String {
    return value.orEmpty().lowercase()
        .replace(" ", "")
        .replace("-", "")
        .replace("_", "")
        .replace("'", "")
        .replace(".", "")
}

private fun statLookupCandidates(value: String?): Set<String> {
    val normalized = normalizeToken(value)
    if (normalized.isBlank()) return emptySet()

    return when (normalized) {
        "atk", "attack" -> setOf("atk", "attack")
        "def", "defense", "defence" -> setOf("def", "defense", "defence")
        "spa", "spatk", "specialattack" -> setOf("spa", "spatk", "specialattack")
        "spd", "spdef", "specialdefense", "specialdefence" -> setOf("spd", "spdef", "specialdefense", "specialdefence")
        "spe", "speed" -> setOf("spe", "speed")
        "acc", "accuracy" -> setOf("acc", "accuracy")
        "eva", "evasion", "evasiveness" -> setOf("eva", "evasion", "evasiveness")
        else -> setOf(normalized)
    }
}
