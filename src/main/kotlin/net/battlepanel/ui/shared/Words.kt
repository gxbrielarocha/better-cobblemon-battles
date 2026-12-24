package net.battlepanel.ui.shared

import net.minecraft.util.Language
import java.util.concurrent.ConcurrentHashMap

/** The panel's own words. English is written where it is used; language files can replace it. */
object Words {
    private const val PREFIX = "cobblemon_battle_panel.panel."
    private val keys = ConcurrentHashMap<String, String>()

    /** "Fair Play" becomes "cobblemon_battle_panel.panel.fair_play". */
    fun key(english: String): String =
        keys.getOrPut(english) { PREFIX + english.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_') }
}

/** [english] in the player's language, or as it is when there is no translation. */
fun tr(english: String, vararg args: Any): String {
    if (english.isEmpty()) return english
    val pattern = try { Language.getInstance().get(Words.key(english), english) } catch (_: Throwable) { english }
    if (args.isEmpty()) return pattern
    return try { pattern.format(*args) } catch (_: java.util.IllegalFormatException) { english.format(*args) }
}
