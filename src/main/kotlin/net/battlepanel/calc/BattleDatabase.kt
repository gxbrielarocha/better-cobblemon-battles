package net.battlepanel.calc

import com.google.gson.Gson
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

data class BattleDatabaseDataset(
    val sourceMeta: Map<String, String> = emptyMap(),
    val species: List<BattleSpeciesEntry> = emptyList(),
    val commonSets: List<BattleSetEntry> = emptyList()
)

data class BattleSpeciesEntry(
    val speciesKey: String,
    val speciesId: String?,
    val displayName: String,
    val slug: String?,
    val formName: String?,
    val aliases: List<String> = emptyList(),
    val typeNames: List<String> = emptyList(),
    val baseStats: BattleBaseStats? = null,
    val weightKg: Double? = null
)

data class BattleBaseStats(
    val hp: Int,
    val atk: Int,
    val def: Int,
    val spa: Int,
    val spd: Int,
    val spe: Int
)

data class BattleSetEntry(
    val speciesKey: String,
    val speciesId: String?,
    val displayName: String,
    val slug: String?,
    val source: String,
    val usageRank: Int,
    val usagePercent: Double,
    val sampleCount: Int,
    val aliases: List<String> = emptyList(),
    val moves: List<BattleOptionEntry> = emptyList(),
    val items: List<BattleOptionEntry> = emptyList(),
    val abilities: List<BattleOptionEntry> = emptyList(),
    val spreads: List<BattleSpreadEntry> = emptyList()
)

data class BattleOptionEntry(
    val id: String,
    val displayName: String,
    val type: String?,
    val usagePercent: Double
)

data class BattleSpreadEntry(
    val nature: String,
    val evs: Map<String, Int>,
    val usagePercent: Double
)

class BattleDatabase private constructor(
    private val speciesByKey: Map<String, BattleSpeciesEntry>,
    private val setsBySpecies: Map<String, BattleSetEntry>
) {
    fun findSpecies(vararg candidates: String?): BattleSpeciesEntry? {
        val keys = candidates.mapNotNull { it?.takeIf(String::isNotBlank) }.flatMap(::normalizedCandidates)
        return keys.firstNotNullOfOrNull { speciesByKey[it] }
    }

    /**
     * A commonly seen moveset for exactly this species and form. Never borrows one from a
     * related form: Galarian Zapdos plays nothing like the original.
     */
    fun findCommonSet(species: BattleSpeciesEntry?): BattleSetEntry? =
        species?.let { setsBySpecies[normalizeCompact(it.speciesKey)] }

    companion object {
        private const val RESOURCE = "/data/cobblemon_battle_panel/battle-database.json"
        private val gson = Gson()

        fun loadDefault(): BattleDatabase {
            val stream = BattleDatabase::class.java.getResourceAsStream(RESOURCE)
                ?: return fromDataset(BattleDatabaseDataset())
            stream.use {
                return fromDataset(gson.fromJson(InputStreamReader(it, StandardCharsets.UTF_8), BattleDatabaseDataset::class.java))
            }
        }

        private fun fromDataset(dataset: BattleDatabaseDataset): BattleDatabase {
            // Every form lists its base species among its aliases, so a species' own names
            // are indexed first and aliases only fill the gaps that are left.
            val speciesByKey = buildMap {
                dataset.species.forEach { entry -> indexSpeciesPrimary(entry) }
                dataset.species.forEach { entry -> indexSpeciesAliases(entry) }
            }
            val sets = dataset.commonSets
                .sortedBy { NEWEST_FIRST.indexOf(it.source).let { rank -> if (rank < 0) NEWEST_FIRST.size else rank } }
                .distinctBy { normalizeCompact(it.speciesKey) }
                .associateBy { normalizeCompact(it.speciesKey) }
            return BattleDatabase(speciesByKey, sets)
        }

        private val NEWEST_FIRST = listOf("smogon-ou-sv", "smogon-ou-ss", "smogon-ou-sm", "smogon-ou-xy", "smogon-ou-bw")

        private fun MutableMap<String, BattleSpeciesEntry>.indexSpeciesPrimary(entry: BattleSpeciesEntry) {
            normalizedCandidates(entry.speciesKey).forEach { putIfAbsent(it, entry) }
            entry.speciesId?.let(::normalizedCandidates)?.forEach { putIfAbsent(it, entry) }
            entry.slug?.let(::normalizedCandidates)?.forEach { putIfAbsent(it, entry) }
            normalizedCandidates(entry.displayName).forEach { putIfAbsent(it, entry) }
        }

        private fun MutableMap<String, BattleSpeciesEntry>.indexSpeciesAliases(entry: BattleSpeciesEntry) {
            entry.aliases.flatMap(::normalizedCandidates).forEach { putIfAbsent(it, entry) }
        }

        private fun normalizedCandidates(raw: String): List<String> {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) {
                return emptyList()
            }

            val normalized = normalize(trimmed)
            val compact = normalizeCompact(trimmed)
            return linkedSetOf(
                normalized,
                compact,
                normalized.removePrefix("cobblemon-"),
                compact.removePrefix("cobblemon")
            ).filter { it.isNotBlank() }
        }

        private fun normalize(raw: String): String {
            return raw.lowercase(Locale.ROOT)
                .substringAfter(':')
                .replace(" ", "-")
                .replace("_", "-")
        }

        private fun normalizeCompact(raw: String): String {
            return normalize(raw)
                .replace("-", "")
                .replace("'", "")
                .replace(".", "")
        }
    }
}
