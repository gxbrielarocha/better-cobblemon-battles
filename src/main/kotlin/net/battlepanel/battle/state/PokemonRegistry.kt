package net.battlepanel.battle.state

import net.battlepanel.BattlePanelMod
import net.minecraft.text.Text
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks UUID-to-name mappings, ally/opponent designation, KO status,
 * and transform status for all Pokemon in battle.
 *
 * Provides [resolvePokemonUuid] — the core name-to-UUID resolution used
 * by every other sub-tracker.
 */
object PokemonRegistry {

    // Maps lowercase name -> list of (UUID, isAlly) pairs to handle mirror matches
    private val nameToUuids = ConcurrentHashMap<String, MutableList<Pair<UUID, Boolean>>>()
    private val uuidIsAlly = ConcurrentHashMap<UUID, Boolean>()

    // Everyone in the battle. Team battles have more than one trainer on a side.
    private class Trainer(val name: String, val isAlly: Boolean)
    @Volatile private var trainers: List<Trainer> = emptyList()
    @Volatile private var you: String? = null

    // Which trainer each Pokemon belongs to, and every name it goes by
    private val owners = ConcurrentHashMap<UUID, String>()
    private val names = ConcurrentHashMap<UUID, MutableSet<String>>()
    private val ownedNames = ConcurrentHashMap<Pair<String, String>, String>()

    // When each Pokemon was last on the field, so a trainer's two alike Pokemon are told apart
    private val lastSeen = ConcurrentHashMap<UUID, Long>()
    private val clock = AtomicLong()

    // KO tracking — persists after faint, only cleared on battle end
    private val knockedOutPokemon = ConcurrentHashMap.newKeySet<UUID>()

    // Transform tracking (Ditto via Transform/Impostor)
    private val transformedPokemon = ConcurrentHashMap.newKeySet<UUID>()

    fun clear() {
        nameToUuids.clear()
        uuidIsAlly.clear()
        trainers = emptyList()
        you = null
        owners.clear()
        names.clear()
        ownedNames.clear()
        lastSeen.clear()
        knockedOutPokemon.clear()
        transformedPokemon.clear()
    }

    /** Names of the trainers on each side; [yourName] is null when watching. */
    fun setTrainers(yourSide: List<String>, theirSide: List<String>, yourName: String?) {
        trainers = yourSide.map { Trainer(it, true) } + theirSide.map { Trainer(it, false) }
        you = yourName
    }

    fun setTrainer(uuid: UUID, trainer: String) {
        if (trainer.isNotBlank()) owners[uuid] = trainer
    }

    /** Whose Pokemon this is, when that needs saying: somebody else's, on a side with more than one trainer. */
    fun trainerLabel(uuid: UUID): String? {
        val owner = owners[uuid] ?: return null
        val side = trainers.firstOrNull { same(it.name, owner) }?.isAlly ?: return null
        return owner.takeIf { trainers.count { it.isAlly == side } > 1 && you?.let { same(it, owner) } != true }
    }

    fun sameTrainer(one: UUID, other: UUID): Boolean {
        return same(owners[one] ?: return true, owners[other] ?: return true)
    }

    /** Whether a name from a battle message says who owns the Pokemon. */
    fun namesTrainer(pokemonName: String): Boolean = trainers.any { pokemonName.contains(it.name, ignoreCase = true) }

    private fun same(one: String, other: String) = one.trim().equals(other.trim(), ignoreCase = true)

    /** The whole name as battle messages write it, in the game's language: "Ann's Garchomp". */
    private fun ownedName(owner: String, pokemon: String): String = ownedNames.getOrPut(owner to pokemon) {
        val shown = runCatching { Text.translatable("cobblemon.battle.owned_pokemon", owner, pokemon).string }.getOrNull()
        plain(if (shown != null && owner in shown && pokemon in shown) shown else "$owner's $pokemon")
    }

    private fun plain(name: String) = name.lowercase().replace(Regex("[!.,:;]+$"), "").replace(Regex("\\s+"), " ").trim()

    private fun trainerNamed(owner: String): Trainer? =
        trainers.firstOrNull { same(it.name, owner) }
            // Servers can add a rank or a clan tag around the name.
            ?: normalizeName(owner).let { wanted ->
                trainers.filter { normalizeName(it.name).let { name -> name.isNotEmpty() && (name in wanted || wanted in name) } }
                    .maxByOrNull { normalizeName(it.name).length }
            }

    private fun latestFirst(uuids: List<UUID>): List<UUID> = uuids.sortedByDescending { lastSeen[it] ?: 0L }

    fun registerPokemon(uuid: UUID, name: String, isAlly: Boolean, trainer: String? = null) {
        trainer?.let { setTrainer(uuid, it) }
        names.computeIfAbsent(uuid) { ConcurrentHashMap.newKeySet() }.add(name)
        lastSeen[uuid] = clock.incrementAndGet()
        normalizedCandidates(name).forEach { alias ->
            val uuidList = nameToUuids.computeIfAbsent(alias) { mutableListOf() }
            val existingEntry = uuidList.find { it.first == uuid }
            if (existingEntry == null) {
                uuidList.add(Pair(uuid, isAlly))
            } else if (existingEntry.second != isAlly) {
                uuidList.remove(existingEntry)
                uuidList.add(Pair(uuid, isAlly))
            }
        }

        uuidIsAlly[uuid] = isAlly
        BattlePanelMod.LOGGER.debug("PokemonRegistry: Registered '$name' (${if (isAlly) "ally" else "opponent"}) with UUID $uuid")
    }

    fun isPokemonAlly(uuid: UUID): Boolean = uuidIsAlly[uuid] ?: false

    fun getPokemonUuid(pokemonName: String, preferAlly: Boolean? = null): UUID? =
        resolvePokemonUuid(pokemonName, preferAlly)

    fun getPokemonUuids(pokemonName: String, preferAlly: Boolean? = null): List<UUID> =
        resolvePokemonUuids(pokemonName, preferAlly)

    // ── KO Tracking ──────────────────────────────────────────────────────────

    fun markAsKO(pokemonName: String, preferAlly: Boolean? = null) {
        val uuid = resolvePokemonUuid(pokemonName, preferAlly) ?: run {
            BattlePanelMod.LOGGER.debug("PokemonRegistry: Unknown Pokemon '$pokemonName' for KO tracking")
            return
        }
        markAsKO(uuid)
    }

    fun markAsKO(uuid: UUID) {
        knockedOutPokemon.add(uuid)
        BattlePanelMod.LOGGER.debug("PokemonRegistry: Marked UUID $uuid as KO'd")
    }

    fun isKO(uuid: UUID): Boolean = knockedOutPokemon.contains(uuid)

    // ── Transform Tracking ───────────────────────────────────────────────────

    fun markAsTransformed(pokemonName: String, preferAlly: Boolean? = null) {
        val uuid = resolvePokemonUuid(pokemonName, preferAlly) ?: run {
            BattlePanelMod.LOGGER.debug("PokemonRegistry: Unknown Pokemon '$pokemonName' for transform tracking")
            return
        }
        markAsTransformed(uuid)
    }

    fun markAsTransformed(uuid: UUID) {
        transformedPokemon.add(uuid)
        BattlePanelMod.LOGGER.debug("PokemonRegistry: Marked UUID $uuid as transformed")
    }

    fun isTransformed(uuid: UUID): Boolean = transformedPokemon.contains(uuid)

    fun clearTransformStatus(uuid: UUID) {
        if (transformedPokemon.remove(uuid)) {
            BattlePanelMod.LOGGER.debug("PokemonRegistry: Cleared transform status for UUID $uuid")
        }
    }

    fun clearTransformStatusByName(pokemonName: String, preferAlly: Boolean? = null) {
        val uuid = resolvePokemonUuid(pokemonName, preferAlly) ?: return
        clearTransformStatus(uuid)
    }

    // ── Name → UUID Resolution ───────────────────────────────────────────────

    /**
     * Resolve Pokemon name to UUID. When several share a name, disambiguates via:
     * 1. The trainer in the name (e.g., "Player123's Togekiss")
     * 2. "opposing" or "the opposing" prefix (indicates opponent's Pokemon)
     * 3. preferAlly hint
     * 4. The one on the field most recently (fallback)
     */
    fun resolvePokemonUuid(pokemonName: String, preferAlly: Boolean? = null): UUID? {
        return resolvePokemonUuids(pokemonName, preferAlly).firstOrNull()
    }

    fun resolvePokemonUuids(pokemonName: String, preferAlly: Boolean? = null): List<UUID> {
        val whole = plain(pokemonName)
        val exact = names.filter { (uuid, all) -> owners[uuid]?.let { owner -> all.any { ownedName(owner, it) == whole } } == true }.keys
        if (exact.isNotEmpty()) return latestFirst(exact.toList())

        var lookupName = pokemonName
        var ownerDeterminedSide: Boolean? = null
        var trainer: Trainer? = null

        val opposingPrefixes = listOf("the opposing ", "opposing ")
        for (prefix in opposingPrefixes) {
            if (lookupName.lowercase().startsWith(prefix)) {
                lookupName = lookupName.removePrefix(prefix)
                ownerDeterminedSide = false
                BattlePanelMod.LOGGER.debug(
                    "PokemonRegistry: Detected opponent prefix in '$pokemonName', using name '$lookupName'"
                )
                break
            }
        }

        if (pokemonName.contains("'s ")) {
            val ownerName = pokemonName.substringBefore("'s ")
            val strippedName = pokemonName.substringAfter("'s ")

            trainer = trainerNamed(ownerName)
            trainer?.let { ownerDeterminedSide = it.isAlly }

            if (findRegisteredEntries(lookupName).isEmpty()) {
                lookupName = strippedName
            }
        }

        // Another trainer's Pokemon of the same name is never the one meant.
        val uuidList = findRegisteredEntries(lookupName).filter { (uuid, _) ->
            val owner = owners[uuid]
            trainer == null || owner == null || same(owner, trainer.name)
        }
        if (uuidList.isEmpty()) {
            BattlePanelMod.LOGGER.debug(
                "PokemonRegistry: Could not find Pokemon '$lookupName' (original: '$pokemonName') in registry. Tried aliases=${normalizedCandidates(lookupName)}"
            )
            return emptyList()
        }

        if (uuidList.size == 1) {
            return listOf(uuidList[0].first)
        }

        if (uuidList.size > 1) {
            val targetIsAlly = ownerDeterminedSide ?: preferAlly

            if (targetIsAlly != null) {
                val matches = uuidList.filter { it.second == targetIsAlly }
                if (matches.isNotEmpty()) {
                    val method = if (ownerDeterminedSide != null) "owner name" else "preferAlly hint"
                    BattlePanelMod.LOGGER.debug(
                        "PokemonRegistry: Resolved '$pokemonName' to ${matches.size} ${if (targetIsAlly) "ally" else "opponent"} match(es) via $method"
                    )
                    return latestFirst(matches.map { it.first })
                }
            }

            BattlePanelMod.LOGGER.debug(
                "PokemonRegistry: Ambiguous Pokemon '$pokemonName' in mirror match, returning all registered matches"
            )
            return latestFirst(uuidList.map { it.first })
        }

        return emptyList()
    }


    private fun findRegisteredEntries(pokemonName: String): List<Pair<UUID, Boolean>> {
        return normalizedCandidates(pokemonName)
            .asSequence()
            .mapNotNull { nameToUuids[it] }
            .flatten()
            .distinct()
            .toList()
    }

    private fun normalizedCandidates(name: String): List<String> {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return emptyList()

        val lower = trimmed.lowercase()
        val dashed = lower.replace("_", "-").replace(" ", "-")
        val spaced = lower.replace("-", " ").replace("_", " ")
        val compact = normalizeName(lower)

        return linkedSetOf(
            lower,
            dashed,
            spaced,
            compact
        ).filter { it.isNotBlank() }
    }

    private fun normalizeName(name: String): String {
        return name.lowercase()
            .replace("the opposing ", "")
            .replace("opposing ", "")
            .replace(" ", "")
            .replace("-", "")
            .replace("_", "")
            .replace("'", "")
            .replace(".", "")
            .replace(":", "")
    }
}
