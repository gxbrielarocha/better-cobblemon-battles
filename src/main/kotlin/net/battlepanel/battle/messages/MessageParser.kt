package net.battlepanel.battle.messages

import net.battlepanel.BattleStateTracker.BattleStat
import net.battlepanel.BattlePanelMod
import net.battlepanel.battle.state.PokemonRegistry
import net.minecraft.text.Text
import net.minecraft.text.TranslatableTextContent

/**
 * Argument extraction utilities, move context tracking, and stat resolution
 * for parsing Cobblemon battle messages.
 */
object MessageParser {

    // Track last move user and target for moves that don't specify target in swap messages
    var lastMoveUser: String? = null
        private set
    var lastMoveTarget: String? = null
        private set
    var lastMoveName: String? = null
        private set
    var lastMoveKey: String? = null
        private set

    /**
     * Whether the last tracked move's resolution phase is over (turn ended or attacker fainted).
     * Used by DebugDumper to distinguish move-driven damage from end-of-turn passives
     * (Toxic / Leech Seed / sandstorm) when pairing actual-damage events with calc estimates.
     *
     * - Set to false when a move is tracked (`trackMove`).
     * - Set to true when a turn marker, faint, or send-out arrives (`markMoveResolved`).
     * - Defaults to true so damage before any move (e.g. switch-in hazards) is correctly tagged.
     */
    var lastMoveResolved: Boolean = true
        private set

    fun clearMoveTracking() {
        lastMoveUser = null
        lastMoveTarget = null
        lastMoveName = null
        lastMoveKey = null
        lastMoveResolved = true
    }

    fun trackMove(user: String, moveName: String, moveKey: String?, target: String?) {
        lastMoveUser = user
        lastMoveName = moveName
        lastMoveKey = moveKey
        lastMoveTarget = target
        lastMoveResolved = false
    }

    /**
     * Mark the most recently tracked move as resolved. Called on turn / faint / send-out messages
     * so subsequent damage events (hazards, status ticks) aren't paired against the prior move.
     */
    fun markMoveResolved() {
        lastMoveResolved = true
    }

    /**
     * Check if the last move matches a special move by translation key or English name fallback.
     */
    fun isMove(moveKeys: Set<String>, englishName: String): Boolean {
        if (lastMoveKey != null && moveKeys.any { lastMoveKey!!.equals(it, ignoreCase = true) }) {
            return true
        }
        return lastMoveName?.lowercase() == englishName
    }

    fun argToString(arg: Any): String {
        return when (arg) {
            is Text -> arg.string
            is String -> arg
            is TranslatableTextContent -> {
                Text.translatable(arg.key, *arg.args).string
            }
            else -> arg.toString()
        }
    }

    /**
     * Extract the actual Pokemon name from a message argument.
     * Handles nested TranslatableTextContent like "cobblemon.battle.owned_pokemon" which
     * wraps the Pokemon name inside: "%1$s's %2$s" where args[0]=owner, args[1]=pokemon.
     */
    fun extractPokemonName(arg: Any): String {
        when (arg) {
            is Text -> {
                val content = arg.content
                if (content is TranslatableTextContent) {
                    if (content.key == "cobblemon.battle.owned_pokemon" && content.args.size >= 2) {
                        return argToString(content.args[1])
                    }
                    if (content.key.startsWith("cobblemon.species.") && content.key.endsWith(".name")) {
                        return arg.string
                    }
                }
                return arg.string
            }
            is TranslatableTextContent -> {
                if (arg.key == "cobblemon.battle.owned_pokemon" && arg.args.size >= 2) {
                    return argToString(arg.args[1])
                }
                return Text.translatable(arg.key, *arg.args).string
            }
            is String -> return arg
            else -> return arg.toString()
        }
    }

    /**
     * The Pokemon's name together with its trainer's, so two of the same species are never mixed up.
     * Leaves the trainer out only when the battle doesn't know who that is.
     */
    fun fullPokemonName(arg: Any): String {
        val whole = normalizeBattleName(argToString(arg))
        return if (PokemonRegistry.namesTrainer(whole) || PokemonRegistry.resolvePokemonUuid(whole) != null) whole else normalizeBattleName(extractPokemonName(arg))
    }

    fun normalizeBattleName(name: String): String {
        return name
            .replace(Regex("[!.,:;]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Extract the translation key from an argument if it's a TranslatableTextContent.
     * Returns null if it's not translatable (plain string, etc.)
     */
    fun argToTranslationKey(arg: Any): String? {
        return when (arg) {
            is Text -> {
                val content = arg.content
                if (content is TranslatableTextContent) {
                    content.key
                } else {
                    null
                }
            }
            is TranslatableTextContent -> arg.key
            else -> null
        }
    }

    /**
     * Resolve a BattleStat from a stat argument using a 3-strategy approach:
     * 1. Translation key matching (language-independent)
     * 2. Reverse lookup via Cobblemon's translated stat names (any language)
     * 3. English string fallback
     */
    fun resolveStat(statArg: Any): BattleStat? {
        val statName = argToString(statArg)

        // Strategy 1: Try translation key
        val statKey = argToTranslationKey(statArg)
        var stat = statKey?.let { TranslationKeys.STAT_KEY_MAPPING[it] }

        // Strategy 2: Reverse lookup
        if (stat == null) {
            stat = getStatFromTranslatedName(statName)
            if (stat != null) {
                BattlePanelMod.LOGGER.debug("MessageParser: Stat resolved via reverse lookup - '$statName'")
            }
        } else {
            BattlePanelMod.LOGGER.debug("MessageParser: Stat resolved via key match - '$statKey'")
        }

        // Strategy 3: English fallback
        if (stat == null) {
            stat = TranslationKeys.STAT_NAME_MAPPING[statName.lowercase()]
            if (stat != null) {
                BattlePanelMod.LOGGER.debug("MessageParser: Stat resolved via English fallback - '$statName'")
            }
        }

        if (stat == null) {
            BattlePanelMod.LOGGER.debug("MessageParser: Unknown stat - key='$statKey', name='$statName'")
        }

        return stat
    }

    /**
     * Reverse lookup: Find stat by comparing received string against Cobblemon's translated stat names.
     */
    private fun getStatFromTranslatedName(translatedName: String): BattleStat? {
        val lowerName = translatedName.lowercase()
        for ((key, stat) in TranslationKeys.COBBLEMON_STAT_KEYS) {
            try {
                val translated = Text.translatable(key).string.lowercase()
                if (translated == lowerName) {
                    return stat
                }
            } catch (_: Exception) {
                // Key might not exist, skip
            }
        }
        return null
    }
}
