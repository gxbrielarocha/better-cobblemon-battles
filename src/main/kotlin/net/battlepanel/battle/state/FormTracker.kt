package net.battlepanel.battle.state

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.FormData
import net.battlepanel.BattleStateTracker.FormState
import net.battlepanel.BattlePanelMod
import net.minecraft.util.Identifier
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks form changes (Mega Evolution, Castform, Darmanitan, etc.)
 * and species ID registration for form lookups.
 */
object FormTracker {

    private val pokemonForms = ConcurrentHashMap<UUID, FormState>()
    private val pokemonSpeciesIds = ConcurrentHashMap<UUID, Identifier>()

    fun clear() {
        pokemonForms.clear()
        pokemonSpeciesIds.clear()
    }

    // ── Species ID Registration ──────────────────────────────────────────────

    fun registerSpeciesId(uuid: UUID, speciesId: Identifier) {
        if (!pokemonSpeciesIds.containsKey(uuid)) {
            pokemonSpeciesIds[uuid] = speciesId
            BattlePanelMod.LOGGER.debug("FormTracker: Registered species ID $speciesId for $uuid")
        }
    }

    fun getSpeciesId(uuid: UUID): Identifier? = pokemonSpeciesIds[uuid]

    fun getSpeciesIdByName(pokemonName: String, preferAlly: Boolean? = null): Identifier? {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: return null
        return pokemonSpeciesIds[uuid]
    }

    // ── Form CRUD ────────────────────────────────────────────────────────────

    fun setCurrentForm(pokemonName: String, formName: String, isMega: Boolean = false, isTemporary: Boolean = false, preferAlly: Boolean? = null) {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: run {
            BattlePanelMod.LOGGER.debug("FormTracker: Unknown Pokemon '$pokemonName' for form change")
            return
        }

        val existing = pokemonForms[uuid]
        pokemonForms[uuid] = FormState(
            currentForm = formName,
            originalForm = existing?.originalForm,
            isMega = isMega,
            isTemporary = isTemporary
        )
        BattlePanelMod.LOGGER.debug(
            "FormTracker: $pokemonName form changed to '$formName' (mega=$isMega, temporary=$isTemporary)"
        )
    }

    fun clearCurrentForm(pokemonName: String, preferAlly: Boolean? = null, keepPermanent: Boolean = false) {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: return
        val existing = pokemonForms[uuid] ?: return
        // Mega evolution is permanent for the duration of the battle — it does NOT
        // revert on switch-out. Cobblemon has a known visual glitch where a mega
        // shows its base form sprite after a switch-in even though the species
        // is still mega; if we cleared the tracker on switch the calc would drop
        // the mega stats too. `keepPermanent=true` (used by switch/drag cleanup)
        // preserves mega entries; explicit form-ended events still clear normally.
        if (keepPermanent && existing.isMega) {
            BattlePanelMod.LOGGER.debug(
                "FormTracker: preserving mega form '${existing.currentForm}' for $pokemonName across switch"
            )
            return
        }
        if (pokemonForms.remove(uuid) != null) {
            BattlePanelMod.LOGGER.debug("FormTracker: $pokemonName reverted to base form")
        }
    }

    fun getCurrentForm(uuid: UUID): FormState? = pokemonForms[uuid]

    fun getCurrentFormByName(pokemonName: String, preferAlly: Boolean? = null): FormState? {
        val uuid = PokemonRegistry.resolvePokemonUuid(pokemonName, preferAlly) ?: return null
        return pokemonForms[uuid]
    }

    // ── Aspect Conversion ────────────────────────────────────────────────────

    fun formNameToAspects(formName: String): List<String> {
        val baseName = formName
            .lowercase()
            .replace(" ", "")
            .replace("form", "")
            .replace("mode", "")
            .trim()

        return listOf(
            "$baseName-mode",
            "$baseName-form",
            baseName,
            formName.lowercase().replace(" ", "-"),
            formName.lowercase().replace(" ", "")
        )
    }

    fun formNameToAspect(formName: String): String {
        return formNameToAspects(formName).first()
    }

    // ── Form Change Type Updates ─────────────────────────────────────────────

    fun updateTypesForFormChange(
        pokemonName: String,
        speciesId: Identifier?,
        formName: String,
        preferAlly: Boolean? = null
    ): FormData? {
        if (speciesId == null) return null

        val species = PokemonSpecies.getByIdentifier(speciesId) ?: return null
        val standardForm = species.standardForm

        val aspectsToTry = formNameToAspects(formName)
        var form: FormData = standardForm
        var foundForm = false

        for (aspect in aspectsToTry) {
            val candidateForm = species.getForm(setOf(aspect))
            if (candidateForm != standardForm || aspect == standardForm.aspects.firstOrNull()) {
                form = candidateForm
                foundForm = true
                BattlePanelMod.LOGGER.debug("FormTracker: Found form using aspect '$aspect'")
                break
            }
        }

        if (!foundForm) {
            BattlePanelMod.LOGGER.debug("FormTracker: Could not find form for '$formName', tried aspects: $aspectsToTry")
        }

        val primaryType = form.primaryType?.name
        val secondaryType = form.secondaryType?.name

        TypeTracker.setTypeReplacement(pokemonName, primaryType, secondaryType, preferAlly)

        BattlePanelMod.LOGGER.debug("FormTracker: Form change type update for $pokemonName to $formName - types: $primaryType/$secondaryType")

        return form
    }
}
