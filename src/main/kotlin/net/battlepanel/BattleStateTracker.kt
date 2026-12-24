package net.battlepanel

import com.cobblemon.mod.common.pokemon.FormData
import net.battlepanel.battle.state.*
import net.minecraft.text.Text
import net.minecraft.util.Identifier
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Facade for all battle state tracking. Delegates to focused sub-trackers
 * in the battle.state package while maintaining a stable public API.
 *
 * All enums, data classes, and public function signatures are preserved
 * for backward compatibility with callers (BattleInfoPanel, BattleMessageInterceptor,
 * TeamIndicatorUI, etc.).
 */
object BattleStateTracker {

    // ═══════════════════════════════════════════════════════════════════════════
    // Enums & Data Classes (stable public API)
    // ═══════════════════════════════════════════════════════════════════════════

    enum class BattleStat(val translationKey: String, val abbrKey: String) {
        ATTACK("cobblemon_battle_panel.stat.attack", "cobblemon_battle_panel.stat.attack.abbr"),
        DEFENSE("cobblemon_battle_panel.stat.defense", "cobblemon_battle_panel.stat.defense.abbr"),
        SPECIAL_ATTACK("cobblemon_battle_panel.stat.special_attack", "cobblemon_battle_panel.stat.special_attack.abbr"),
        SPECIAL_DEFENSE("cobblemon_battle_panel.stat.special_defense", "cobblemon_battle_panel.stat.special_defense.abbr"),
        SPEED("cobblemon_battle_panel.stat.speed", "cobblemon_battle_panel.stat.speed.abbr"),
        ACCURACY("cobblemon_battle_panel.stat.accuracy", "cobblemon_battle_panel.stat.accuracy.abbr"),
        EVASION("cobblemon_battle_panel.stat.evasion", "cobblemon_battle_panel.stat.evasion.abbr");

        val displayName: String get() = Text.translatable(translationKey).string
        val abbr: String get() = Text.translatable(abbrKey).string
    }

    data class DynamicTypeState(
        val primaryType: String?,
        val secondaryType: String?,
        val hasLostPrimaryType: Boolean = false,
        val addedTypes: List<String> = emptyList(),
        val originalPrimaryType: String?,
        val originalSecondaryType: String?
    )

    data class FormState(
        val currentForm: String,
        val originalForm: String? = null,
        val isMega: Boolean = false,
        val isTemporary: Boolean = false
    )

    enum class Weather(val translationKey: String, val icon: String) {
        RAIN("cobblemon_battle_panel.weather.rain", "🌧"),
        SUN("cobblemon_battle_panel.weather.sun", "☀"),
        SANDSTORM("cobblemon_battle_panel.weather.sandstorm", "🏜"),
        HAIL("cobblemon_battle_panel.weather.hail", "🌨"),
        SNOW("cobblemon_battle_panel.weather.snow", "❄");

        val displayName: String get() = Text.translatable(translationKey).string
    }

    data class WeatherState(
        val type: Weather,
        val startTurn: Int,
        var confirmedExtended: Boolean = false
    )

    enum class Terrain(val translationKey: String, val icon: String) {
        ELECTRIC("cobblemon_battle_panel.terrain.electric", "⚡"),
        GRASSY("cobblemon_battle_panel.terrain.grassy", "🌿"),
        MISTY("cobblemon_battle_panel.terrain.misty", "🌫"),
        PSYCHIC("cobblemon_battle_panel.terrain.psychic", "🔮");

        val displayName: String get() = Text.translatable(translationKey).string
    }

    data class TerrainState(
        val type: Terrain,
        val startTurn: Int,
        var confirmedExtended: Boolean = false
    )

    enum class FieldCondition(val translationKey: String, val icon: String, val baseDuration: Int) {
        TRICK_ROOM("cobblemon_battle_panel.field.trick_room", "🔄", 5),
        GRAVITY("cobblemon_battle_panel.field.gravity", "⬇", 5),
        MAGIC_ROOM("cobblemon_battle_panel.field.magic_room", "✨", 5),
        WONDER_ROOM("cobblemon_battle_panel.field.wonder_room", "🔀", 5),
        MUD_SPORT("cobblemon_battle_panel.field.mud_sport", "🟤", 5),
        WATER_SPORT("cobblemon_battle_panel.field.water_sport", "💧", 5);

        val displayName: String get() = Text.translatable(translationKey).string
    }

    data class FieldConditionState(
        val type: FieldCondition,
        val startTurn: Int
    )

    enum class SideCondition(val translationKey: String, val icon: String, val baseDuration: Int?, val maxStacks: Int = 1) {
        REFLECT("cobblemon_battle_panel.side.reflect", "🛡", 5),
        LIGHT_SCREEN("cobblemon_battle_panel.side.light_screen", "💡", 5),
        AURORA_VEIL("cobblemon_battle_panel.side.aurora_veil", "🌈", 5),
        TAILWIND("cobblemon_battle_panel.side.tailwind", "💨", 4),
        SAFEGUARD("cobblemon_battle_panel.side.safeguard", "🔰", 5),
        LUCKY_CHANT("cobblemon_battle_panel.side.lucky_chant", "🍀", 5),
        MIST("cobblemon_battle_panel.side.mist", "🌁", 5),
        STEALTH_ROCK("cobblemon_battle_panel.side.stealth_rock", "🪨", null),
        SPIKES("cobblemon_battle_panel.side.spikes", "📌", null, 3),
        TOXIC_SPIKES("cobblemon_battle_panel.side.toxic_spikes", "☠", null, 2),
        STICKY_WEB("cobblemon_battle_panel.side.sticky_web", "🕸", null),
        FIRE_PLEDGE("cobblemon_battle_panel.side.fire_pledge", "🔥", 4),
        GRASS_PLEDGE("cobblemon_battle_panel.side.grass_pledge", "🌿", 4),
        WATER_PLEDGE("cobblemon_battle_panel.side.water_pledge", "🌈", 4);

        val displayName: String get() = Text.translatable(translationKey).string
    }

    data class SideConditionState(
        val type: SideCondition,
        val startTurn: Int,
        var stacks: Int = 1,
        var confirmedExtended: Boolean = false
    )

    enum class VolatileStatus(
        val translationKey: String,
        val icon: String,
        val isNegative: Boolean = true,
        val baseDuration: Int? = null,
        val countsDown: Boolean = false
    ) {
        LEECH_SEED("cobblemon_battle_panel.volatile.leech_seed", "🌱"),
        CONFUSION("cobblemon_battle_panel.volatile.confusion", "💫", baseDuration = 4),
        TAUNT("cobblemon_battle_panel.volatile.taunt", "😤", baseDuration = 3),
        ENCORE("cobblemon_battle_panel.volatile.encore", "🔁", baseDuration = 3),
        DISABLE("cobblemon_battle_panel.volatile.disable", "🚫", baseDuration = 4),
        TORMENT("cobblemon_battle_panel.volatile.torment", "😈"),
        INFATUATION("cobblemon_battle_panel.volatile.infatuation", "💕"),
        PERISH_SONG("cobblemon_battle_panel.volatile.perish_song", "💀", baseDuration = 4, countsDown = true),
        DROWSY("cobblemon_battle_panel.volatile.drowsy", "😴", baseDuration = 1),
        CURSE("cobblemon_battle_panel.volatile.curse", "👻"),
        NIGHTMARE("cobblemon_battle_panel.volatile.nightmare", "😱"),
        BOUND("cobblemon_battle_panel.volatile.bound", "⛓", baseDuration = 5),
        TRAPPED("cobblemon_battle_panel.volatile.trapped", "🚷"),
        SUBSTITUTE("cobblemon_battle_panel.volatile.substitute", "🎭", isNegative = false),
        AQUA_RING("cobblemon_battle_panel.volatile.aqua_ring", "💧", isNegative = false),
        INGRAIN("cobblemon_battle_panel.volatile.ingrain", "🌳", isNegative = false),
        FOCUS_ENERGY("cobblemon_battle_panel.volatile.focus_energy", "🎯", isNegative = false),
        MAGNET_RISE("cobblemon_battle_panel.volatile.magnet_rise", "🧲", isNegative = false, baseDuration = 5),
        EMBARGO("cobblemon_battle_panel.volatile.embargo", "📦", baseDuration = 5),
        HEAL_BLOCK("cobblemon_battle_panel.volatile.heal_block", "💔", baseDuration = 5),
        DESTINY_BOND("cobblemon_battle_panel.volatile.destiny_bond", "🔗", isNegative = false),
        FLINCH("cobblemon_battle_panel.volatile.flinch", "💥");

        val displayName: String get() = Text.translatable(translationKey).string
    }

    data class VolatileStatusState(
        val type: VolatileStatus,
        val startTurn: Int
    )

    enum class ItemStatus(val displaySuffix: String?) {
        HELD(null),
        KNOCKED_OFF("knocked off"),
        STOLEN("stolen"),
        SWAPPED("swapped"),
        CONSUMED("used")
    }

    data class TrackedItem(
        val name: String,
        var status: ItemStatus,
        val revealTurn: Int,
        var removalTurn: Int? = null
    )

    class TrackedMove(val name: String, initialPp: Int, val maxPp: Int) {
        private val _currentPp = AtomicInteger(initialPp)
        val currentPp: Int get() = _currentPp.get()

        fun decrementPp(amount: Int = 1): Int {
            return _currentPp.updateAndGet { current -> (current - amount).coerceAtLeast(0) }
        }
    }

    data class BatonPassData(
        val stats: Map<BattleStat, Int>,
        val volatiles: Set<VolatileStatusState>
    )

    // ═══════════════════════════════════════════════════════════════════════════
    // Battle-level state (stays in facade)
    // ═══════════════════════════════════════════════════════════════════════════

    private var lastBattleId: UUID? = null

    var currentTurn: Int = 0
        private set

    fun checkBattleChanged(battleId: UUID) {
        if (lastBattleId != battleId) {
            clear()
            lastBattleId = battleId
        }
    }

    fun setTurn(turn: Int) {
        currentTurn = turn
        ConditionTracker.checkForExpiredConditions(currentTurn)
        BattlePanelMod.LOGGER.debug("BattleStateTracker: Turn $turn")
    }

    fun clear() {
        lastBattleId = null
        currentTurn = 0
        PokemonRegistry.clear()
        StatTracker.clear()
        ConditionTracker.clear()
        VolatileStatusTracker.clear()
        TypeTracker.clear()
        FormTracker.clear()
        AbilityItemTracker.clear()
        MoveTracker.clear()
        pendingBatonPass.clear()
        batonPassUsers.clear()
        BattleMessageInterceptor.clearMoveTracking()
        BattlePanelMod.LOGGER.debug("BattleStateTracker: Cleared all state")
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Pokemon Registry (delegates to PokemonRegistry)
    // ═══════════════════════════════════════════════════════════════════════════

    fun setTrainers(yourSide: List<String>, theirSide: List<String>, yourName: String?) = PokemonRegistry.setTrainers(yourSide, theirSide, yourName)
    fun registerPokemon(uuid: UUID, name: String, isAlly: Boolean, trainer: String? = null) {
        PokemonRegistry.registerPokemon(uuid, name, isAlly, trainer)
        VolatileStatusTracker.ensureInitialized(uuid)
    }
    fun isPokemonAlly(uuid: UUID): Boolean = PokemonRegistry.isPokemonAlly(uuid)
    fun getPokemonUuid(pokemonName: String, preferAlly: Boolean? = null): UUID? = PokemonRegistry.getPokemonUuid(pokemonName, preferAlly)

    // ── KO & Transform Tracking ──────────────────────────────────────────────

    fun markAsKO(pokemonName: String, preferAlly: Boolean? = null) = PokemonRegistry.markAsKO(pokemonName, preferAlly)
    fun markAsKO(uuid: UUID) = PokemonRegistry.markAsKO(uuid)
    fun isKO(uuid: UUID): Boolean = PokemonRegistry.isKO(uuid)

    fun markAsTransformed(pokemonName: String, preferAlly: Boolean? = null) = PokemonRegistry.markAsTransformed(pokemonName, preferAlly)
    fun markAsTransformed(uuid: UUID) = PokemonRegistry.markAsTransformed(uuid)
    fun isTransformed(uuid: UUID): Boolean = PokemonRegistry.isTransformed(uuid)
    fun clearTransformStatus(uuid: UUID) = PokemonRegistry.clearTransformStatus(uuid)
    fun clearTransformStatusByName(pokemonName: String, preferAlly: Boolean? = null) = PokemonRegistry.clearTransformStatusByName(pokemonName, preferAlly)

    // ═══════════════════════════════════════════════════════════════════════════
    // Stat Changes (delegates to StatTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun applyStatChange(pokemonName: String, stat: BattleStat, stages: Int, preferAlly: Boolean? = null) = StatTracker.applyStatChange(pokemonName, stat, stages, preferAlly)
    fun setStatStage(pokemonName: String, stat: BattleStat, stage: Int, preferAlly: Boolean? = null) = StatTracker.setStatStage(pokemonName, stat, stage, preferAlly)
    fun clearPokemonStats(uuid: UUID) = StatTracker.clearPokemonStats(uuid)
    fun clearPokemonStatsByName(pokemonName: String, preferAlly: Boolean? = null) = StatTracker.clearPokemonStatsByName(pokemonName, preferAlly)
    fun clearNegativeStages(uuid: UUID) = StatTracker.clearNegativeStages(uuid)
    fun clearNegativeStagesByName(pokemonName: String, preferAlly: Boolean? = null) = StatTracker.clearNegativeStagesByName(pokemonName, preferAlly)
    fun clearAllStatsForAll() = StatTracker.clearAllStatsForAll()
    fun invertStats(pokemonName: String, preferAlly: Boolean? = null) = StatTracker.invertStats(pokemonName, preferAlly)
    fun copyStats(sourceName: String, targetName: String, sourceIsAlly: Boolean? = null, targetIsAlly: Boolean? = null) = StatTracker.copyStats(sourceName, targetName, sourceIsAlly, targetIsAlly)
    fun swapStats(pokemon1Name: String, pokemon2Name: String, pokemon1IsAlly: Boolean? = null, pokemon2IsAlly: Boolean? = null) = StatTracker.swapStats(pokemon1Name, pokemon2Name, pokemon1IsAlly, pokemon2IsAlly)
    fun swapSpecificStats(pokemon1Name: String, pokemon2Name: String, statsToSwap: List<BattleStat>, pokemon1IsAlly: Boolean? = null, pokemon2IsAlly: Boolean? = null) = StatTracker.swapSpecificStats(pokemon1Name, pokemon2Name, statsToSwap, pokemon1IsAlly, pokemon2IsAlly)
    fun stealPositiveStats(userPokemonName: String, targetPokemonName: String, userIsAlly: Boolean? = null, targetIsAlly: Boolean? = null) = StatTracker.stealPositiveStats(userPokemonName, targetPokemonName, userIsAlly, targetIsAlly)
    fun getStatChanges(uuid: UUID): Map<BattleStat, Int> = StatTracker.getStatChanges(uuid)
    fun getStatChangesByName(pokemonName: String, preferAlly: Boolean? = null): Map<BattleStat, Int> {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: return emptyMap()
        return StatTracker.getStatChanges(uuid)
    }
    fun getStatFromName(name: String): BattleStat? = StatTracker.getStatFromName(name)

    // ═══════════════════════════════════════════════════════════════════════════
    // Conditions (delegates to ConditionTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    val weather: WeatherState? get() = ConditionTracker.weather
    val terrain: TerrainState? get() = ConditionTracker.terrain

    fun setWeather(type: Weather) = ConditionTracker.setWeather(type, currentTurn)
    fun clearWeather() = ConditionTracker.clearWeather(currentTurn)
    fun getWeatherTurnsRemaining(): String? = ConditionTracker.getWeatherTurnsRemaining(currentTurn)

    fun setTerrain(type: Terrain) = ConditionTracker.setTerrain(type, currentTurn)
    fun clearTerrain() = ConditionTracker.clearTerrain(currentTurn)
    fun getTerrainTurnsRemaining(): String? = ConditionTracker.getTerrainTurnsRemaining(currentTurn)

    fun setFieldCondition(type: FieldCondition) = ConditionTracker.setFieldCondition(type, currentTurn)
    fun clearFieldCondition(type: FieldCondition) = ConditionTracker.clearFieldCondition(type)
    fun getFieldConditions(): Map<FieldCondition, FieldConditionState> = ConditionTracker.getFieldConditions()
    fun getFieldConditionTurnsRemaining(type: FieldCondition): String? = ConditionTracker.getFieldConditionTurnsRemaining(type, currentTurn)

    fun setSideCondition(isPlayerSide: Boolean, type: SideCondition) = ConditionTracker.setSideCondition(isPlayerSide, type, currentTurn)
    fun clearSideCondition(isPlayerSide: Boolean, type: SideCondition) = ConditionTracker.clearSideCondition(isPlayerSide, type)
    fun getPlayerSideConditions(): Map<SideCondition, SideConditionState> = ConditionTracker.getPlayerSideConditions()
    fun getOpponentSideConditions(): Map<SideCondition, SideConditionState> = ConditionTracker.getOpponentSideConditions()
    fun swapSideConditions() = ConditionTracker.swapSideConditions()
    fun getSideConditionTurnsRemaining(isPlayerSide: Boolean, type: SideCondition): String? = ConditionTracker.getSideConditionTurnsRemaining(isPlayerSide, type, currentTurn)

    // ── Terastallization ─────────────────────────────────────────────────────

    fun setTerastallized(pokemonName: String, teraTypeName: String, preferAlly: Boolean? = null) {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: run {
            BattlePanelMod.LOGGER.debug("BattleStateTracker: Unknown Pokemon '$pokemonName' for Terastallization")
            return
        }
        setTerastallized(uuid, teraTypeName)
    }
    fun setTerastallized(uuid: UUID, teraTypeName: String) = ConditionTracker.setTerastallized(uuid, teraTypeName)
    fun isTerastallized(uuid: UUID): Boolean = ConditionTracker.isTerastallized(uuid)
    fun getTeraType(uuid: UUID): String? = ConditionTracker.getTeraType(uuid)

    // ═══════════════════════════════════════════════════════════════════════════
    // Volatile Statuses (delegates to VolatileStatusTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun setVolatileStatus(pokemonName: String, type: VolatileStatus, preferAlly: Boolean? = null) = VolatileStatusTracker.setVolatileStatus(pokemonName, type, currentTurn, preferAlly)
    fun clearVolatileStatus(pokemonName: String, type: VolatileStatus, preferAlly: Boolean? = null) = VolatileStatusTracker.clearVolatileStatus(pokemonName, type, preferAlly)
    fun clearPokemonVolatiles(uuid: UUID) = VolatileStatusTracker.clearPokemonVolatiles(uuid)
    fun clearPokemonVolatilesByName(pokemonName: String, preferAlly: Boolean? = null) = VolatileStatusTracker.clearPokemonVolatilesByName(pokemonName, preferAlly)
    fun getVolatileStatuses(uuid: UUID): Set<VolatileStatusState> = VolatileStatusTracker.getVolatileStatuses(uuid)
    fun getVolatileTurnsRemaining(state: VolatileStatusState): String? = VolatileStatusTracker.getVolatileTurnsRemaining(state, currentTurn)
    fun applyPerishSong(onField: Collection<UUID>) = VolatileStatusTracker.applyPerishSong(onField, currentTurn)

    // ═══════════════════════════════════════════════════════════════════════════
    // Dynamic Types (delegates to TypeTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun initializeDynamicTypes(uuid: UUID, primaryType: String?, secondaryType: String?) = TypeTracker.initializeDynamicTypes(uuid, primaryType, secondaryType)
    fun setTypeReplacement(pokemonName: String, newPrimaryType: String?, newSecondaryType: String?, preferAlly: Boolean?) = TypeTracker.setTypeReplacement(pokemonName, newPrimaryType, newSecondaryType, preferAlly)
    fun loseType(pokemonName: String, typeName: String, preferAlly: Boolean?) = TypeTracker.loseType(pokemonName, typeName, preferAlly)
    fun addType(pokemonName: String, typeName: String, preferAlly: Boolean?) = TypeTracker.addType(pokemonName, typeName, preferAlly)
    fun getDynamicTypes(uuid: UUID): DynamicTypeState? = TypeTracker.getDynamicTypes(uuid)
    fun clearDynamicTypes(uuid: UUID) = TypeTracker.clearDynamicTypes(uuid)
    fun restoreOriginalTypes(pokemonName: String, preferAlly: Boolean? = null) = TypeTracker.restoreOriginalTypes(pokemonName, preferAlly)
    fun restoreOriginalTypes(uuid: UUID) = TypeTracker.restoreOriginalTypes(uuid)

    // ═══════════════════════════════════════════════════════════════════════════
    // Form Changes (delegates to FormTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun registerSpeciesId(uuid: UUID, speciesId: Identifier) = FormTracker.registerSpeciesId(uuid, speciesId)
    fun getSpeciesId(uuid: UUID): Identifier? = FormTracker.getSpeciesId(uuid)
    fun getSpeciesIdByName(pokemonName: String, preferAlly: Boolean? = null): Identifier? = FormTracker.getSpeciesIdByName(pokemonName, preferAlly)

    fun setCurrentForm(pokemonName: String, formName: String, isMega: Boolean = false, isTemporary: Boolean = false, preferAlly: Boolean? = null) = FormTracker.setCurrentForm(pokemonName, formName, isMega, isTemporary, preferAlly)
    fun clearCurrentForm(pokemonName: String, preferAlly: Boolean? = null, keepPermanent: Boolean = false) = FormTracker.clearCurrentForm(pokemonName, preferAlly, keepPermanent)
    fun getCurrentForm(uuid: UUID): FormState? = FormTracker.getCurrentForm(uuid)
    fun getCurrentFormByName(pokemonName: String, preferAlly: Boolean? = null): FormState? = FormTracker.getCurrentFormByName(pokemonName, preferAlly)

    fun formNameToAspects(formName: String): List<String> = FormTracker.formNameToAspects(formName)
    fun formNameToAspect(formName: String): String = FormTracker.formNameToAspect(formName)
    fun updateTypesForFormChange(pokemonName: String, speciesId: Identifier?, formName: String, preferAlly: Boolean? = null): FormData? = FormTracker.updateTypesForFormChange(pokemonName, speciesId, formName, preferAlly)

    // ═══════════════════════════════════════════════════════════════════════════
    // Abilities & Items (delegates to AbilityItemTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun setRevealedAbility(pokemonName: String, abilityName: String, preferAlly: Boolean? = null) = AbilityItemTracker.setRevealedAbility(pokemonName, abilityName, preferAlly)
    fun setRevealedAbility(uuid: UUID, abilityName: String) = AbilityItemTracker.setRevealedAbility(uuid, abilityName)
    fun getRevealedAbility(uuid: UUID): String? = AbilityItemTracker.getRevealedAbility(uuid)
    fun getRevealedAbilityByName(pokemonName: String, preferAlly: Boolean? = null): String? = AbilityItemTracker.getRevealedAbilityByName(pokemonName, preferAlly)
    fun clearRevealedAbility(uuid: UUID) = AbilityItemTracker.clearRevealedAbility(uuid)

    fun setItem(pokemonName: String, itemName: String, status: ItemStatus, preferAlly: Boolean? = null) = AbilityItemTracker.setItem(pokemonName, itemName, status, currentTurn, preferAlly)
    fun getItem(uuid: UUID): TrackedItem? = AbilityItemTracker.getItem(uuid)
    fun getItemByName(pokemonName: String, preferAlly: Boolean? = null): TrackedItem? = AbilityItemTracker.getItemByName(pokemonName, preferAlly)
    fun transferItem(fromPokemon: String, toPokemon: String, itemName: String, fromIsAlly: Boolean? = null, toIsAlly: Boolean? = null) = AbilityItemTracker.transferItem(fromPokemon, toPokemon, itemName, currentTurn, fromIsAlly, toIsAlly)
    fun receiveItemViaTrick(pokemonName: String, newItemName: String, preferAlly: Boolean? = null) = AbilityItemTracker.receiveItemViaTrick(pokemonName, newItemName, currentTurn, preferAlly)
    fun markItemSwapped(pokemonName: String, preferAlly: Boolean? = null) = AbilityItemTracker.markItemSwapped(pokemonName, currentTurn, preferAlly)

    // ═══════════════════════════════════════════════════════════════════════════
    // Moves & PP (delegates to MoveTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    fun initializeMoves(uuid: UUID, moves: List<TrackedMove>) = MoveTracker.initializeMoves(uuid, moves)
    fun decrementPP(uuid: UUID, moveName: String, targetName: String? = null) = MoveTracker.decrementPP(uuid, moveName, targetName)
    fun registerPressure(pokemonName: String) = MoveTracker.registerPressure(pokemonName)
    fun hasPressure(uuid: UUID): Boolean = MoveTracker.hasPressure(uuid)
    fun getTrackedMoves(uuid: UUID): List<TrackedMove>? = MoveTracker.getTrackedMoves(uuid)
    fun addRevealedMove(pokemonName: String, moveName: String, targetName: String? = null, preferAlly: Boolean? = null) = MoveTracker.addRevealedMove(pokemonName, moveName, targetName, preferAlly)
    fun getRevealedMoves(uuid: UUID): Set<String> = MoveTracker.getRevealedMoves(uuid)
    fun getRevealedMovesByName(pokemonName: String, preferAlly: Boolean? = null): Set<String> = MoveTracker.getRevealedMovesByName(pokemonName, preferAlly)
    fun getMoveUsageCount(uuid: UUID, moveName: String): Int = MoveTracker.getMoveUsageCount(uuid, moveName)

    // ═══════════════════════════════════════════════════════════════════════════
    // Baton Pass (coordinates between StatTracker and VolatileStatusTracker)
    // ═══════════════════════════════════════════════════════════════════════════

    private val BATON_PASS_VOLATILES = setOf(
        VolatileStatus.SUBSTITUTE,
        VolatileStatus.FOCUS_ENERGY,
        VolatileStatus.INGRAIN,
        VolatileStatus.AQUA_RING,
        VolatileStatus.MAGNET_RISE,
        VolatileStatus.CONFUSION,
        VolatileStatus.EMBARGO,
        VolatileStatus.HEAL_BLOCK
    )

    private val pendingBatonPass = java.util.concurrent.ConcurrentHashMap<Boolean, BatonPassData>()
    private val batonPassUsers = java.util.concurrent.ConcurrentHashMap.newKeySet<UUID>()

    fun markBatonPassUsed(pokemonName: String, preferAlly: Boolean? = null) {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: return
        batonPassUsers.add(uuid)
        BattlePanelMod.LOGGER.debug("BattleStateTracker: $pokemonName used Baton Pass")
    }

    fun prepareBatonPassIfUsed(uuid: UUID): Boolean {
        if (!batonPassUsers.remove(uuid)) return false

        val isAlly = PokemonRegistry.isPokemonAlly(uuid)
        val stats = StatTracker.getRawStats(uuid) ?: emptyMap()
        val volatiles = VolatileStatusTracker.getRawVolatiles(uuid)
            ?.filter { it.type in BATON_PASS_VOLATILES }
            ?.toSet() ?: emptySet()

        if (stats.isNotEmpty() || volatiles.isNotEmpty()) {
            pendingBatonPass[isAlly] = BatonPassData(stats, volatiles)
            BattlePanelMod.LOGGER.debug(
                "BattleStateTracker: Prepared Baton Pass data for ${if (isAlly) "ally" else "opponent"} side: " +
                "${stats.size} stats, ${volatiles.size} volatiles"
            )
        }

        StatTracker.clearPokemonStats(uuid)
        VolatileStatusTracker.clearPokemonVolatiles(uuid)

        return true
    }

    fun applyBatonPassIfPending(uuid: UUID) {
        val isAlly = PokemonRegistry.isPokemonAlly(uuid)
        val batonData = pendingBatonPass.remove(isAlly) ?: return

        if (batonData.stats.isNotEmpty()) {
            StatTracker.applyBatonPassStats(uuid, batonData.stats)
        }

        if (batonData.volatiles.isNotEmpty()) {
            VolatileStatusTracker.applyBatonPassVolatiles(uuid, batonData.volatiles, currentTurn)
        }

        BattlePanelMod.LOGGER.debug(
            "BattleStateTracker: Applied Baton Pass to UUID $uuid: " +
            "${batonData.stats.size} stats, ${batonData.volatiles.size} volatiles"
        )
    }

    fun hasPendingBatonPass(isAlly: Boolean): Boolean = pendingBatonPass.containsKey(isAlly)
}
