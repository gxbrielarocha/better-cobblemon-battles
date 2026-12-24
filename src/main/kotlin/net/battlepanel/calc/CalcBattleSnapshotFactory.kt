package net.battlepanel.calc

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.pokemon.stats.Stat
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.battle.ClientBattlePokemon
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.pokemon.Pokemon
import net.battlepanel.BattleMoveSupport
import net.battlepanel.BattleStateTracker
import net.battlepanel.battle.state.FormTracker
import net.battlepanel.battle.state.PokemonRegistry
import net.battlepanel.pokemon.stats.StatCalculator
import net.battlepanel.tracking.TrackedBattleTruth
import net.battlepanel.tracking.TrackedPokemonTruth
import net.minecraft.text.Text
import net.minecraft.util.Identifier
import java.util.UUID
import kotlin.math.roundToInt

/** Combines the tracked battle with live Cobblemon data into the calculator's input. */
object CalcBattleSnapshotFactory {

    /** Levels are only sent for Pokémon on the field, so keep them for when they switch out or faint. */
    private val seenLevels = mutableMapOf<UUID, Int>()
    private var levelsFor: UUID? = null

    fun fromTruth(truth: TrackedBattleTruth, database: BattleDatabase): CalcBattleSnapshot {
        if (levelsFor != truth.battleId) {
            levelsFor = truth.battleId
            seenLevels.clear()
        }
        val playerTeam = truth.playerTeam.map { it.toCalc(isPlayerSide = true, database) }
        val opponentTeam = truth.opponentTeam.map { it.toCalc(isPlayerSide = false, database) }
        return CalcBattleSnapshot(
            battleId = truth.battleId,
            turn = truth.turn,
            weather = truth.weather,
            terrain = truth.terrain,
            playerSide = CalcSideState(truth.playerSideConditions),
            opponentSide = CalcSideState(truth.opponentSideConditions),
            playerTeam = playerTeam,
            opponentTeam = opponentTeam,
            playerActiveUuid = truth.playerActiveUuid,
            opponentActiveUuid = truth.opponentActiveUuid,
            playerActive = playerTeam.firstOrNull { it.uuid == truth.playerActiveUuid },
            opponentActive = opponentTeam.firstOrNull { it.uuid == truth.opponentActiveUuid },
            selectedMoveName = truth.selectedMoveName,
            trickRoom = truth.trickRoom,
            gravity = truth.gravity,
            wildBattle = truth.wildBattle,
            playerSlots = truth.playerSlots,
            opponentSlots = truth.opponentSlots,
            playerActiveCount = truth.playerActiveCount,
            opponentActiveCount = truth.opponentActiveCount
        )
    }

    private fun TrackedPokemonTruth.toCalc(isPlayerSide: Boolean, database: BattleDatabase): CalcPokemonSnapshot {
        val onField = findOnField(uuid)
        // The battle's own copy comes first: servers that set levels for a battle fight with a
        // clone whose stats differ from the one in the party.
        val party = if (isPlayerSide) CobblemonClient.storage.party.findByUUID(uuid) else null
        val own = if (isPlayerSide) findInBattleTeam(uuid) ?: party else null
        val entry = database.findSpecies(speciesKey, speciesId, speciesLabel, displayName)
        val form = resolveForm(onField, own)

        onField?.level?.let { seenLevels[uuid] = it }
        val level = onField?.level ?: own?.level ?: seenLevels[uuid] ?: 100
        val baseStats = formBaseStats?.let { CalcStats(it.hp, it.atk, it.def, it.spa, it.spd, it.spe) }
            ?: form?.baseStats?.toCalcStats()
            ?: entry?.baseStats?.let { CalcStats(it.hp, it.atk, it.def, it.spa, it.spd, it.spe) }

        val nature = own?.effectiveNature?.name?.path
        val ownStats = own?.let {
            CalcStats(it.maxHealth, it.attack, it.defence, it.specialAttack, it.specialDefence, it.speed)
        }
        val estimated = isPlayerSide && ownStats == null
        val actualStats = when {
            // Mega Evolution and stance changes move the base stats without touching the
            // Pokémon object, so carry its real training over to the current form.
            ownStats != null && baseStats != null ->
                MegaResolver.rebase(ownStats, own.form.baseStats.toCalcStats(), baseStats, level, nature)
            ownStats != null -> ownStats
            isPlayerSide && baseStats != null ->
                BuildProfiles.stats(baseStats, level, BuildProfiles.forSpecies(baseStats, wild = false).first())
            else -> null
        }

        val health = health(onField, own, party)
        val tera = BattleStateTracker.getTeraType(uuid)
        val currentTypes = changedTypes(uuid).ifEmpty {
            formTypeNames.ifEmpty { listOfNotNull(form?.primaryType?.name, form?.secondaryType?.name) }
        }.ifEmpty { entry?.typeNames.orEmpty() }

        val trackedItem = BattleStateTracker.getItem(uuid)
        val itemGone = trackedItem != null && trackedItem.status != BattleStateTracker.ItemStatus.HELD
        val item = when {
            itemGone -> null
            own != null && !own.heldItem().isEmpty -> own.heldItem().name.string
            else -> trackedItem?.name ?: revealedItem.takeIf { trackedItem == null }
        }
        val seenMoves = revealedMoves.map(BattleMoveSupport::resolveDisplayName)

        return CalcPokemonSnapshot(
            uuid = uuid,
            displayName = displayName,
            speciesId = speciesId,
            speciesKey = entry?.speciesKey ?: speciesKey,
            speciesLabel = entry?.displayName ?: speciesLabel,
            formName = entry?.formName ?: formName,
            level = level,
            currentHp = health.first,
            maxHp = health.second,
            exactHpValues = health.third,
            status = status,
            typeNames = if (tera == null || normalizeToken(tera) == "stellar") currentTypes else listOf(tera),
            teraType = tera,
            itemName = item,
            abilityName = abilityName(isPlayerSide, own, entry),
            revealedMoves = seenMoves,
            statStages = statStages,
            moveList = when {
                !isPlayerSide -> seenMoves.map(::moveRef)
                own != null -> own.moveSet.getMoves().map {
                    CalcMoveRef(BattleMoveSupport.resolveMoveId(it.template.name), BattleMoveSupport.resolveDisplayName(it.displayName.string))
                }
                else -> moveList.map(::moveRef)
            },
            baseStats = baseStats,
            actualStats = actualStats,
            canEvolve = StatCalculator.canPokemonEvolve(identifier(speciesId)),
            // Cobblemon stores weight in tenths of a kilogram.
            weightKg = form?.weight?.takeIf { it > 0f }?.let { it / 10.0 } ?: entry?.weightKg,
            statsEstimated = estimated,
            originalTypeNames = currentTypes,
            natureName = nature,
            legalAbilities = form?.let(::abilitiesOf).orEmpty(),
            itemGone = itemGone,
            trainer = PokemonRegistry.trainerLabel(uuid)
        )
    }

    private fun moveRef(name: String) =
        CalcMoveRef(BattleMoveSupport.resolveMoveId(name), BattleMoveSupport.resolveDisplayName(name))

    /** Current HP, maximum HP, and whether those are real points and not a percentage. */
    private fun TrackedPokemonTruth.health(onField: ClientBattlePokemon?, own: Pokemon?, party: Pokemon?): Triple<Int, Int, Boolean> = when {
        onField != null && onField.isHpFlat && onField.maxHp > 0f ->
            Triple(onField.hpValue.roundToInt().coerceAtLeast(0), onField.maxHp.roundToInt().coerceAtLeast(1), true)
        onField != null && own != null ->
            Triple((onField.hpValue.coerceIn(0f, 1f) * own.maxHealth).roundToInt(), own.maxHealth, true)
        // Rounded up like the game's own bar, so a sliver of HP never reads as 0%.
        onField != null -> Triple(CalcPokemonSnapshot.shownPercent(onField.hpValue.toDouble().coerceIn(0.0, 1.0)), 100, false)
        // The party copy is kept up to date by the server, but only when it is the one fighting.
        party != null && own != null && party.maxHealth == own.maxHealth -> Triple(party.currentHealth, party.maxHealth, true)
        own != null -> Triple(own.currentHealth, own.maxHealth, true)
        else -> Triple(currentHp, maxHp, false)
    }

    private fun TrackedPokemonTruth.abilityName(isPlayerSide: Boolean, own: Pokemon?, entry: BattleSpeciesEntry?): String? {
        val formKey = entry?.speciesKey ?: speciesKey
        // A Mega's ability is fixed, and the Pokémon object still lists the one it had before.
        MegaForms.abilityOf(formKey)?.let { mega -> if (revealedAbility == null || isPlayerSide) return mega }
        BattleStateTracker.getRevealedAbility(uuid)?.let { return it }
        return if (isPlayerSide) own?.ability?.let { Text.translatable(it.displayName).string } ?: revealedAbility else revealedAbility
    }

    private fun abilitiesOf(form: FormData): List<String> = runCatching {
        form.abilities.map { Text.translatable(it.template.displayName).string }.distinct()
    }.getOrDefault(emptyList())

    private fun changedTypes(uuid: UUID): List<String> {
        val changed = BattleStateTracker.getDynamicTypes(uuid) ?: return emptyList()
        return listOfNotNull(changed.primaryType, changed.secondaryType) + changed.addedTypes
    }

    private fun findOnField(uuid: UUID): ClientBattlePokemon? {
        val battle = CobblemonClient.battle ?: return null
        return sequenceOf(battle.side1, battle.side2)
            .flatMap { it.activeClientBattlePokemon.asSequence() }
            .mapNotNull { it.battlePokemon }
            .firstOrNull { it.uuid == uuid }
    }

    private fun findInBattleTeam(uuid: UUID): Pokemon? {
        val battle = CobblemonClient.battle ?: return null
        return sequenceOf(battle.side1, battle.side2)
            .flatMap { it.actors.asSequence() }
            .flatMap { it.pokemon.asSequence() }
            .firstOrNull { it.uuid == uuid }
    }

    private fun TrackedPokemonTruth.resolveForm(onField: ClientBattlePokemon?, own: Pokemon?): FormData? {
        val species = identifier(speciesId)?.let(PokemonSpecies::getByIdentifier)
            ?: runCatching { onField?.species }.getOrNull()
            ?: return own?.form
        val standard = species.standardForm
        for (name in listOfNotNull(formName, onField?.properties?.form).filter { it.isNotBlank() }) {
            val aspects = LinkedHashSet(FormTracker.formNameToAspects(name)).apply {
                add(name.lowercase().replace(" ", "-"))
                add(name.lowercase())
            }
            aspects.forEach { aspect ->
                val form = runCatching { species.getForm(setOf(aspect)) }.getOrNull()
                if (form != null && form != standard) return form
            }
        }
        val live = onField?.let { runCatching { species.getForm(it.state.currentAspects) }.getOrNull() }
        return live?.takeIf { it != standard } ?: own?.form?.takeIf { it.species == species } ?: standard
    }

    private fun identifier(speciesId: String?): Identifier? {
        if (speciesId.isNullOrBlank()) return null
        return if (':' in speciesId) Identifier.tryParse(speciesId) else Identifier.tryParse("cobblemon", speciesId)
    }

    private fun Map<Stat, Int>.toCalcStats() = CalcStats(
        hp = this[Stats.HP] ?: 0,
        atk = this[Stats.ATTACK] ?: 0,
        def = this[Stats.DEFENCE] ?: 0,
        spa = this[Stats.SPECIAL_ATTACK] ?: 0,
        spd = this[Stats.SPECIAL_DEFENCE] ?: 0,
        spe = this[Stats.SPEED] ?: 0
    )
}
