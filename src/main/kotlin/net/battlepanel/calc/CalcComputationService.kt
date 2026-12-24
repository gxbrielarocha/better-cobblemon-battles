package net.battlepanel.calc

import com.cobblemon.mod.common.api.moves.Moves
import com.cobblemon.mod.common.client.CobblemonClient
import net.battlepanel.BattleMoveSupport
import net.battlepanel.MoveTooltipRenderer
import net.battlepanel.tracking.BattleStateFacade
import net.battlepanel.tracking.MoveHint
import java.util.UUID

enum class ScoutRow { ITEM, ABILITY, BUILD }

/** Reads the battle, runs the calculation when something changed, and holds the player's choices. */
object CalcComputationService {
    /** Reading the battle every frame is wasted work; twenty times a second looks the same. */
    private const val REFRESH_NANOS = 50_000_000L

    private val database by lazy { BattleDatabase.loadDefault() }
    private val engine = BattleDamageEngine()
    private val inference = OpponentInferenceService()
    private val megas by lazy { MegaResolver { database.findSpecies(it) } }
    private val invalidation = CalcInvalidationCoordinator()
    private val selection = CalcPreviewSelectionState()
    private val choices = mutableMapOf<UUID, ScoutChoice>()

    private var model: CalcRenderModel? = null
    private var stale = true
    private var lastSelection = ""
    private var lastRefresh = 0L
    private var lastBattle: UUID? = null

    fun currentModel(): CalcRenderModel? {
        val now = System.nanoTime()
        if (!stale && now - lastRefresh < REFRESH_NANOS) return model
        lastRefresh = now

        val truth = BattleStateFacade.capture()
        if (truth == null) {
            reset()
            return null
        }
        if (truth.battleId != lastBattle) {
            choices.clear()
            lastBattle = truth.battleId
        }
        val snapshot = CalcBattleSnapshotFactory.fromTruth(truth, database)
        val changed = invalidation.update(snapshot)
        val picked = selection.resolve(snapshot)
        val selectionKey = selection.fingerprint()
        if (stale || changed || selectionKey != lastSelection || model == null) {
            invalidation.consumeReasons()
            model = build(snapshot, picked)
            lastSelection = selectionKey
            stale = false
        }
        return model
    }

    private fun reset() {
        model = null
        stale = true
        lastSelection = ""
        lastBattle = null
        choices.clear()
    }

    /** Facts only: no estimates, guesses or previews are worked out, so none can leak onto the screen. */
    private fun factsOnly(snapshot: CalcBattleSnapshot): CalcRenderModel {
        val them = snapshot.opponentActive
        fun seen(value: String?) = value to (if (value == null) InferenceValueState.UNKNOWN else InferenceValueState.REVEALED)
        return CalcRenderModel(
            snapshot = snapshot,
            selectedPlayer = snapshot.playerActive,
            selectedOpponent = them,
            playerTabs = tabs(snapshot.playerTeam, snapshot.playerActiveUuid, snapshot.playerActiveUuid),
            opponentTabs = tabs(snapshot.opponentTeam, snapshot.opponentActiveUuid, snapshot.opponentActiveUuid),
            isPreview = false,
            opponentSet = EffectiveBattleSet(them?.speciesId, seen(them?.itemName), seen(them?.abilityName), null, "Seen in battle", emptyList()),
            yourMoves = emptyList(),
            opponentMoves = emptyList(),
            fairPlay = true
        )
    }

    /** Type matchup of the move under the mouse against every opponent on the field. */
    fun hoveredMove(): MoveHint? {
        val snapshot = model?.snapshot ?: return null
        val name = MoveTooltipRenderer.currentHoveredMoveName() ?: return null
        val you = snapshot.findPlayer(MoveTooltipRenderer.activePokemonUuid) ?: snapshot.playerActive ?: return null
        val shown = Moves.getByName(name)?.displayName?.string ?: BattleMoveSupport.resolveDisplayName(name)
        val battle = CobblemonClient.battle ?: return null
        val onField = sequenceOf(battle.side1, battle.side2).flatMap { it.activeClientBattlePokemon.asSequence() }.mapNotNull { it.battlePokemon?.uuid }.toSet()
        val results = snapshot.opponentTeam.filter { it.uuid in onField && it.currentHp > 0 }
            .mapNotNull { foe -> engine.matchup(name, shown, you, foe, snapshot)?.let { foe to it } }
        return MoveHint(shown, null, results.map { (foe, multiplier) ->
            val alike = results.count { it.first.speciesLabel == foe.speciesLabel } > 1
            (if (alike && foe.trainer != null) "${foe.speciesLabel} (${foe.trainer})" else foe.speciesLabel) to multiplier
        })
    }

    private fun build(snapshot: CalcBattleSnapshot, picked: CalcPreviewSelection): CalcRenderModel {
        if (FairPlay.active()) return factsOnly(snapshot)
        val player = snapshot.findPlayer(picked.playerUuid) ?: snapshot.playerActive
        val opponent = snapshot.findOpponent(picked.opponentUuid) ?: snapshot.opponentActive
        val notes = mutableListOf<String>()

        val commonSet = opponent?.let { database.findCommonSet(database.findSpecies(it.speciesKey, it.speciesId)) }
        val choice = opponent?.let { choices[it.uuid] } ?: ScoutChoice()
        var set = inference.infer(opponent, commonSet, snapshot.wildBattle, choice)

        val yourMega = megas.evolve(player, player?.itemName, snapshot.playerTeam)
        val theirMega = if (set.item.second.isCertain) megas.evolve(opponent, set.item.first, snapshot.opponentTeam) else null
        val you = yourMega?.pokemon ?: player
        val them = theirMega?.pokemon ?: opponent
        if (yourMega != null) notes += "Assumes you Mega Evolve"
        if (theirMega != null) {
            notes += "Assumes they Mega Evolve"
            set = set.copy(ability = theirMega.ability to InferenceValueState.REVEALED)
        }

        val onField = you?.uuid == snapshot.playerActiveUuid
        val entry = if (you == null || onField) null else entryHazards(you, snapshot.playerSide)
        val hpOnEntry = entry?.first ?: you?.currentHp ?: 0

        val result = engine.compute(snapshot, you, them, set, hpOnEntry, highlightSelectedMove = onField)
        notes += notesFor(snapshot, you, them, set)
        notes += result.warnings.filterNot { it in ROW_REASONS }

        val built = CalcRenderModel(
            snapshot = snapshot,
            selectedPlayer = you,
            selectedOpponent = them,
            playerTabs = tabs(snapshot.playerTeam, you?.uuid, snapshot.playerActiveUuid),
            opponentTabs = tabs(snapshot.opponentTeam, them?.uuid, snapshot.opponentActiveUuid),
            isPreview = !onField || them?.uuid != snapshot.opponentActiveUuid,
            opponentSet = set,
            yourMoves = result.yourMoves,
            opponentMoves = result.opponentMoves,
            speed = SpeedOutlookService.outlook(snapshot, you, them, set),
            threats = engine.typeThreats(them, you),
            yourHpOnEntry = hpOnEntry,
            hazardNote = entry?.second,
            notes = notes.distinct()
        )
        DebugDumper.onComputation(built, result)
        return built
    }

    private fun notesFor(
        snapshot: CalcBattleSnapshot, you: CalcPokemonSnapshot?, them: CalcPokemonSnapshot?, set: EffectiveBattleSet
    ): List<String> = buildList {
        if (you?.statsEstimated == true) add("Your stats are estimated here")
        set.spread?.let {
            add(
                if (it.state == InferenceValueState.MANUAL) "Their stats use your pick: ${it.label}"
                else "Their stats are a guess: ${it.label}"
            )
        }
        if (set.ability.second == InferenceValueState.UNKNOWN && them != null) {
            val matters = them.legalAbilities.filter { normalizeToken(it) in WORTH_WARNING }
            if (matters.isNotEmpty()) add("Watch for ${matters.joinToString(" or ")}")
        }
        if (snapshot.trickRoom) add("Trick Room: slower Pokémon move first")
    }

    // ------------------------------------------------------- choices and preview

    fun selectPlayerPreview(uuid: UUID?) {
        selection.selectPlayer(uuid)
        stale = true
    }

    fun selectOpponentPreview(uuid: UUID?) {
        selection.selectOpponent(uuid)
        stale = true
    }

    fun backToField() {
        val snapshot = model?.snapshot ?: return
        selection.selectPlayer(snapshot.playerActiveUuid)
        selection.selectOpponent(snapshot.opponentActiveUuid)
        stale = true
    }

    /** Steps the opponent's item, ability or build to the next option in [direction]. */
    fun step(row: ScoutRow, direction: Int) {
        val current = model ?: return
        val uuid = current.selectedOpponent?.uuid ?: return
        val set = current.opponentSet
        val choice = choices[uuid] ?: ScoutChoice()
        val updated = when (row) {
            ScoutRow.ITEM -> choice.copy(item = next(set.itemOptions, choice.item, direction))
            ScoutRow.ABILITY -> choice.copy(ability = next(set.abilityOptions, choice.ability, direction))
            ScoutRow.BUILD -> choice.copy(spreadLabel = next(set.spreadOptions.map { it.label }, choice.spreadLabel, direction))
        }
        store(uuid, updated)
    }

    fun clearChoice(row: ScoutRow) {
        val uuid = model?.selectedOpponent?.uuid ?: return
        val choice = choices[uuid] ?: return
        store(
            uuid,
            when (row) {
                ScoutRow.ITEM -> choice.copy(item = null)
                ScoutRow.ABILITY -> choice.copy(ability = null)
                ScoutRow.BUILD -> choice.copy(spreadLabel = null)
            }
        )
    }

    private fun store(uuid: UUID, choice: ScoutChoice) {
        if (choice.isEmpty) choices.remove(uuid) else choices[uuid] = choice
        stale = true
    }

    /** Position 0 is the default and is stored as "no choice". */
    internal fun next(options: List<String?>, current: String?, direction: Int): String? {
        if (options.size <= 1) return null
        val at = if (current == null) 0 else options.indexOf(current).coerceAtLeast(0)
        val to = Math.floorMod(at + direction, options.size)
        return if (to == 0) null else options[to]
    }

    // ------------------------------------------------------------------ pieces

    private fun tabs(team: List<CalcPokemonSnapshot>, selected: UUID?, active: UUID?) = team.map {
        CalcPreviewTab(
            uuid = it.uuid,
            label = it.speciesLabel.ifBlank { it.displayName },
            hpPercent = it.hpPercent(),
            isSelected = it.uuid == selected,
            isActive = it.uuid == active,
            isDisabled = it.currentHp <= 0,
            trainer = it.trainer
        )
    }

    /** HP left after switching into hazards on [side], with a short explanation, or null if there are none. */
    private fun entryHazards(pokemon: CalcPokemonSnapshot, side: CalcSideState): Pair<Int, String>? =
        EntryHazards.apply(pokemon, side, engine.rockEffectiveness(pokemon))

    /** Reasons already printed on the move's own row. */
    private val ROW_REASONS = setOf(
        "Move not recognised", "All-or-nothing knockout move", "Power can't be known ahead", "Species data missing"
    )

    private val WORTH_WARNING = setOf(
        "levitate", "flashfire", "waterabsorb", "voltabsorb", "lightningrod", "stormdrain", "sapsipper", "motordrive",
        "dryskin", "eartheater", "wellbakedbody", "thickfat", "multiscale", "sturdy", "unaware", "furcoat", "bulletproof",
        "soundproof", "wonderguard", "purifyingsalt", "icescales", "hugepower", "purepower"
    )
}

/** Damage taken on switching in. */
object EntryHazards {
    fun apply(pokemon: CalcPokemonSnapshot, side: CalcSideState, rockEffectiveness: Double): Pair<Int, String>? {
        val item = normalizeToken(pokemon.itemName)
        if (item == "heavydutyboots") return null
        val maxHp = pokemon.maxHp.coerceAtLeast(1)
        val grounded = !pokemon.hasType("flying") && normalizeToken(pokemon.abilityName) != "levitate" && item != "airballoon"
        val takesDamage = normalizeToken(pokemon.abilityName) != "magicguard"
        val notes = mutableListOf<String>()
        var hp = pokemon.currentHp

        fun lose(amount: Int, label: String) {
            val damage = amount.coerceAtLeast(1)
            hp = (hp - damage).coerceAtLeast(0)
            notes += "$label -${damage * 100 / maxHp}%"
        }
        if (takesDamage && side.hasCondition("Stealth Rock")) lose((maxHp * rockEffectiveness / 8).toInt(), "Stealth Rock")
        val layers = side.layersFor("Spikes").coerceIn(0, 3)
        if (takesDamage && grounded && layers > 0) lose(maxHp / listOf(8, 6, 4)[layers - 1], "Spikes")
        if (grounded && side.hasCondition("Toxic Spikes") && !pokemon.hasType("poison") && !pokemon.hasType("steel")) notes += "Toxic Spikes"
        if (grounded && side.hasCondition("Sticky Web")) notes += "Sticky Web"
        return if (notes.isEmpty()) null else hp to notes.joinToString(", ")
    }
}
