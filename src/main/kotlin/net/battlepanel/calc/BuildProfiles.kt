package net.battlepanel.calc

/** Nature lookups by name, as percentages so stats stay whole numbers. */
object Natures {
    private val raisedAndLowered = mapOf(
        "lonely" to ("atk" to "def"), "brave" to ("atk" to "spe"), "adamant" to ("atk" to "spa"), "naughty" to ("atk" to "spd"),
        "bold" to ("def" to "atk"), "relaxed" to ("def" to "spe"), "impish" to ("def" to "spa"), "lax" to ("def" to "spd"),
        "timid" to ("spe" to "atk"), "hasty" to ("spe" to "def"), "jolly" to ("spe" to "spa"), "naive" to ("spe" to "spd"),
        "modest" to ("spa" to "atk"), "mild" to ("spa" to "def"), "quiet" to ("spa" to "spe"), "rash" to ("spa" to "spd"),
        "calm" to ("spd" to "atk"), "gentle" to ("spd" to "def"), "sassy" to ("spd" to "spe"), "careful" to ("spd" to "spa")
    )

    fun percent(nature: String?, stat: String): Int {
        val (up, down) = raisedAndLowered[normalizeToken(nature)] ?: return 100
        return when (stat) {
            up -> 110
            down -> 90
            else -> 100
        }
    }
}

/**
 * Plain-language guesses at how an opponent was trained, for when nothing has been revealed.
 *
 * These are ordinary builds worked out from base stats; no ranked or server usage data is
 * involved. The player can flip between them in the Scout tab.
 */
object BuildProfiles {
    private val PERFECT = CalcStats(31, 31, 31, 31, 31, 31)
    private val AVERAGE = CalcStats(15, 15, 15, 15, 15, 15)
    private val NONE = CalcStats(0, 0, 0, 0, 0, 0)

    fun untrained(): InferenceSpread = profile("Untrained", "Hardy", NONE, AVERAGE)

    /** All builds worth trying for this species, most plausible first. */
    fun forSpecies(base: CalcStats, wild: Boolean): List<InferenceSpread> {
        val physical = base.atk >= base.spa
        val fast = profile(
            "Fast attacker", if (physical) "Jolly" else "Timid",
            if (physical) CalcStats(4, 252, 0, 0, 0, 252) else CalcStats(4, 0, 0, 252, 0, 252)
        )
        val strong = profile(
            "Strong attacker", if (physical) "Adamant" else "Modest",
            if (physical) CalcStats(4, 252, 0, 0, 0, 252) else CalcStats(4, 0, 0, 252, 0, 252)
        )
        val bulkyAttacker = profile(
            "Bulky attacker", if (physical) "Adamant" else "Modest",
            if (physical) CalcStats(252, 252, 4, 0, 0, 0) else CalcStats(252, 0, 4, 252, 0, 0)
        )
        val physicalWall = profile("Physical wall", if (physical) "Impish" else "Bold", CalcStats(252, 0, 252, 0, 4, 0))
        val specialWall = profile("Special wall", if (physical) "Careful" else "Calm", CalcStats(252, 0, 4, 0, 252, 0))

        val attack = maxOf(base.atk, base.spa)
        val bulk = (base.hp + base.def + base.spd) / 3
        val ordered = when {
            attack < 80 && bulk >= attack -> if (base.def >= base.spd) {
                listOf(physicalWall, specialWall, bulkyAttacker, strong, fast)
            } else {
                listOf(specialWall, physicalWall, bulkyAttacker, strong, fast)
            }
            base.spe >= 95 -> listOf(fast, strong, bulkyAttacker, physicalWall, specialWall)
            base.spe >= 70 -> listOf(strong, fast, bulkyAttacker, physicalWall, specialWall)
            else -> listOf(bulkyAttacker, strong, physicalWall, specialWall, fast)
        }
        return if (wild) listOf(untrained()) + ordered else ordered + untrained()
    }

    fun stats(base: CalcStats, level: Int, spread: InferenceSpread): CalcStats {
        val iv = spread.ivs
        val ev = spread.evs
        return CalcStats(
            hp = DamageMath.hp(base.hp, level, iv.hp, ev.hp),
            atk = DamageMath.stat(base.atk, level, iv.atk, ev.atk, Natures.percent(spread.nature, "atk")),
            def = DamageMath.stat(base.def, level, iv.def, ev.def, Natures.percent(spread.nature, "def")),
            spa = DamageMath.stat(base.spa, level, iv.spa, ev.spa, Natures.percent(spread.nature, "spa")),
            spd = DamageMath.stat(base.spd, level, iv.spd, ev.spd, Natures.percent(spread.nature, "spd")),
            spe = DamageMath.stat(base.spe, level, iv.spe, ev.spe, Natures.percent(spread.nature, "spe"))
        )
    }

    private fun profile(label: String, nature: String, evs: CalcStats, ivs: CalcStats = PERFECT) =
        InferenceSpread(nature = nature, evs = evs, ivs = ivs, label = label, state = InferenceValueState.GUESSED)
}

/** Which stone turns which species into which form, and the ability that form always has. */
object MegaForms {
    data class Entry(val species: String, val stone: String, val formKey: String, val ability: String)

    private val entries: List<Entry> = """
        abomasnow|Abomasite|Snow Warning
        absol|Absolite|Magic Bounce
        aerodactyl|Aerodactylite|Tough Claws
        aggron|Aggronite|Filter
        alakazam|Alakazite|Trace
        altaria|Altarianite|Pixilate
        ampharos|Ampharosite|Mold Breaker
        audino|Audinite|Healer
        banette|Banettite|Prankster
        beedrill|Beedrillite|Adaptability
        blastoise|Blastoisinite|Mega Launcher
        blaziken|Blazikenite|Speed Boost
        camerupt|Cameruptite|Sheer Force
        charizard|Charizardite X|Tough Claws
        charizard|Charizardite Y|Drought
        diancie|Diancite|Magic Bounce
        gallade|Galladite|Inner Focus
        garchomp|Garchompite|Sand Force
        gardevoir|Gardevoirite|Pixilate
        gengar|Gengarite|Shadow Tag
        glalie|Glalitite|Refrigerate
        gyarados|Gyaradosite|Mold Breaker
        heracross|Heracronite|Skill Link
        houndoom|Houndoominite|Solar Power
        kangaskhan|Kangaskhanite|Parental Bond
        latias|Latiasite|Levitate
        latios|Latiosite|Levitate
        lopunny|Lopunnite|Scrappy
        lucario|Lucarionite|Adaptability
        manectric|Manectite|Intimidate
        mawile|Mawilite|Huge Power
        medicham|Medichamite|Pure Power
        metagross|Metagrossite|Tough Claws
        mewtwo|Mewtwonite X|Steadfast
        mewtwo|Mewtwonite Y|Insomnia
        pidgeot|Pidgeotite|No Guard
        pinsir|Pinsirite|Aerilate
        sableye|Sablenite|Magic Bounce
        salamence|Salamencite|Aerilate
        sceptile|Sceptilite|Lightning Rod
        scizor|Scizorite|Technician
        sharpedo|Sharpedonite|Strong Jaw
        slowbro|Slowbronite|Shell Armor
        steelix|Steelixite|Sand Force
        swampert|Swampertite|Swift Swim
        tyranitar|Tyranitarite|Sand Stream
        venusaur|Venusaurite|Thick Fat
    """.trimIndent().lines().map { line ->
        val (species, stone, ability) = line.split('|')
        val variant = when {
            stone.endsWith(" X") -> "-x"
            stone.endsWith(" Y") -> "-y"
            else -> ""
        }
        Entry(species, stone, "$species-mega$variant", ability)
    }

    private fun speciesKey(speciesId: String?) = speciesId.orEmpty().substringAfter(':').lowercase().trim()

    fun stonesFor(speciesId: String?): List<String> =
        speciesKey(speciesId).let { key -> entries.filter { it.species == key }.map { it.stone } }

    /** Null unless this exact species uses this exact stone. */
    fun match(speciesId: String?, itemName: String?): Entry? {
        val item = normalizeToken(itemName)
        if (item.isBlank()) return null
        val key = speciesKey(speciesId)
        return entries.firstOrNull { it.species == key && normalizeToken(it.stone) == item }
    }

    /** The fixed ability of a form key such as `charizard-mega-x`. */
    fun abilityOf(formKey: String?): String? = entries.firstOrNull { it.formKey == formKey }?.ability

    fun isStone(itemName: String?): Boolean {
        val item = normalizeToken(itemName)
        return entries.any { normalizeToken(it.stone) == item }
    }
}
