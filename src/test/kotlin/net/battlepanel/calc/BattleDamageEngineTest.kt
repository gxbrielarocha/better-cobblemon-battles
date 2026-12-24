package net.battlepanel.calc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

/** A small move list and type chart, so these tests don't need a running game. */
private object TestRules : BattleRules {
    private fun physical(id: String, type: String, power: Int, vararg flags: String, reach: MoveFacts.Reach = MoveFacts.Reach.ONE, hits: IntRange = 1..1, priority: Int = 0) =
        id to MoveFacts(id, type, MoveFacts.Category.PHYSICAL, power, priority, reach, entry(id, type, flags.toList(), hits))
    private fun special(id: String, type: String, power: Int, vararg flags: String) =
        id to MoveFacts(id, type, MoveFacts.Category.SPECIAL, power, flags = entry(id, type, flags.toList(), 1..1))
    private fun entry(id: String, type: String, flags: List<String>, hits: IntRange) = MoveFlagEntry(
        id = id, displayName = id, type = type, category = "", basePower = 0, priority = 0, flags = flags,
        multihitMin = hits.first, multihitMax = hits.last
    )

    private val moves = mapOf(
        physical("tackle", "normal", 40, "contact"),
        physical("earthquake", "ground", 100, reach = MoveFacts.Reach.EVERYONE_NEARBY),
        physical("rockslide", "rock", 75, reach = MoveFacts.Reach.ALL_FOES),
        physical("bulletseed", "grass", 25, "bullet", hits = 2..5),
        physical("tripleaxel", "ice", 20, "contact", hits = 3..3),
        physical("quickattack", "normal", 40, "contact", priority = 1),
        physical("seismictoss", "fighting", 1),
        physical("fissure", "ground", 0),
        special("psychic", "psychic", 80), special("psyshock", "psychic", 80),
        special("flamethrower", "fire", 90), special("shadowball", "ghost", 80, "bullet"),
        "toxic" to MoveFacts("toxic", "poison", MoveFacts.Category.STATUS, 0)
    )
    private val chart = mapOf(
        ("fire" to "grass") to 2.0, ("ice" to "grass") to 2.0, ("rock" to "flying") to 2.0, ("ground" to "flying") to 0.0,
        ("normal" to "ghost") to 0.0, ("fighting" to "ghost") to 0.0, ("ground" to "steel") to 2.0, ("ghost" to "normal") to 0.0
    )
    override fun move(id: String, displayName: String) = moves[normalizeToken(id)]
    override fun effectiveness(attacking: String, defending: String) = chart[attacking to defending] ?: 1.0
    override fun itemTypeBoost(itemId: String): Pair<String?, Double>? = null
}

internal fun testPokemon(
    name: String = "Testmon",
    types: List<String> = listOf("normal"),
    stats: CalcStats? = CalcStats(300, 150, 100, 150, 200, 100),
    base: CalcStats? = CalcStats(100, 100, 100, 100, 100, 100),
    ability: String? = null,
    item: String? = null,
    hp: Int = 300,
    level: Int = 100,
    tera: String? = null,
    originalTypes: List<String> = emptyList(),
    stages: Map<String, Int> = emptyMap(),
    revealed: List<String> = emptyList(),
    legalAbilities: List<String> = emptyList(),
    form: String? = null,
    exactHp: Boolean = true,
    maxHp: Int = stats?.hp ?: 100,
    moves: List<CalcMoveRef> = emptyList(),
    nature: String? = null
) = CalcPokemonSnapshot(
    uuid = UUID.nameUUIDFromBytes(name.toByteArray()), displayName = name, speciesId = name.lowercase(), speciesKey = name.lowercase(),
    speciesLabel = name, formName = form, level = level, currentHp = hp, maxHp = maxHp, exactHpValues = exactHp, status = null,
    typeNames = types, teraType = tera, itemName = item, abilityName = ability, revealedMoves = revealed, statStages = stages,
    moveList = moves, baseStats = base, actualStats = stats, canEvolve = false, weightKg = 50.0,
    originalTypeNames = originalTypes, legalAbilities = legalAbilities, natureName = nature
)

class BattleDamageEngineTest {
    private val engine = BattleDamageEngine(TestRules)
    private fun fighter(p: CalcPokemonSnapshot) = BattleDamageEngine.Fighter.known(p)
    private fun hit(
        move: String, attacker: CalcPokemonSnapshot = testPokemon("A"), defender: CalcPokemonSnapshot = testPokemon("B", listOf("water")),
        field: BattleDamageEngine.Field = BattleDamageEngine.Field()
    ) = engine.estimate(move, move, fighter(attacker), fighter(defender), field)

    @Test
    fun `psyshock hits defense and psychic hits special defense`() {
        assertTrue(hit("psyshock").maxDamage!! > hit("psychic").maxDamage!! * 1.8)
    }

    @Test
    fun `spread moves are weaker only while two targets stand`() {
        val single = hit("earthquake").maxDamage!!
        val double = hit("earthquake", field = BattleDamageEngine.Field(slotsPerSide = 2, foesStanding = 2, alliesStanding = 1)).maxDamage!!
        val lastTwo = hit("earthquake", field = BattleDamageEngine.Field(slotsPerSide = 2, foesStanding = 1, alliesStanding = 0)).maxDamage!!
        assertEquals(0.75, double.toDouble() / single, 0.02)
        assertEquals(single, lastTwo)
    }

    @Test
    fun `screens are weaker in doubles and infiltrator ignores them`() {
        val wall = CalcSideState(mapOf("Reflect" to 1))
        val open = hit("tackle").maxDamage!!.toDouble()
        assertEquals(0.5, hit("tackle", field = BattleDamageEngine.Field(defenderSide = wall)).maxDamage!! / open, 0.02)
        assertEquals(0.667, hit("tackle", field = BattleDamageEngine.Field(defenderSide = wall, slotsPerSide = 2)).maxDamage!! / open, 0.02)
        assertEquals(open.toInt(), hit("tackle", testPokemon("A", ability = "Infiltrator"), field = BattleDamageEngine.Field(defenderSide = wall)).maxDamage)
    }

    @Test
    fun `immunities cover abilities, items and fixed damage`() {
        fun immune(move: String, defender: CalcPokemonSnapshot) = hit(move, defender = defender).outcome == CalcMoveOutcome.IMMUNE
        assertTrue(immune("earthquake", testPokemon("B", listOf("steel"), ability = "Levitate")))
        assertTrue(immune("earthquake", testPokemon("B", listOf("steel"), item = "Air Balloon")))
        assertTrue(immune("shadowball", testPokemon("B", listOf("water"), ability = "Bulletproof")))
        assertTrue(immune("seismictoss", testPokemon("B", listOf("ghost"))))
        assertFalse(immune("seismictoss", testPokemon("B", listOf("water"))))
        val moldBreaker = hit("earthquake", testPokemon("A", ability = "Mold Breaker"), testPokemon("B", listOf("steel"), ability = "Levitate"))
        assertTrue(moldBreaker.maxDamage!! > 0)
    }

    @Test
    fun `gravity grounds flying types`() {
        val bird = testPokemon("B", listOf("flying"))
        assertEquals(CalcMoveOutcome.IMMUNE, hit("earthquake", defender = bird).outcome)
        assertTrue(hit("earthquake", defender = bird, field = BattleDamageEngine.Field(gravity = true)).maxDamage!! > 0)
    }

    @Test
    fun `tera keeps the original type bonus and doubles a matching one`() {
        val plain = hit("flamethrower").maxDamage!!.toDouble()
        val fire = testPokemon("A", listOf("fire"))
        assertEquals(1.5, hit("flamethrower", fire).maxDamage!! / plain, 0.02)
        assertEquals(2.0, hit("flamethrower", testPokemon("A", listOf("fire"), tera = "fire", originalTypes = listOf("fire"))).maxDamage!! / plain, 0.02)
        assertEquals(1.5, hit("flamethrower", testPokemon("A", listOf("water"), tera = "water", originalTypes = listOf("fire"))).maxDamage!! / plain, 0.02)
    }

    @Test
    fun `focus sash and sturdy stop one hit but not many`() {
        val frail = CalcStats(20, 100, 50, 100, 50, 100)
        val sash = testPokemon("B", listOf("grass"), frail, item = "Focus Sash", hp = 20)
        assertEquals("2HKO", hit("flamethrower", defender = sash).koLabel)
        assertEquals("OHKO", hit("bulletseed", defender = sash).koLabel)
        assertEquals("OHKO", hit("flamethrower", defender = sash.copy(currentHp = 19)).koLabel)
    }

    @Test
    fun `multi hit counts follow skill link and loaded dice`() {
        assertEquals(2 to 5, hit("bulletseed").let { it.minHits to it.maxHits })
        assertEquals(5 to 5, hit("bulletseed", testPokemon("A", ability = "Skill Link")).let { it.minHits to it.maxHits })
        assertEquals(4 to 5, hit("bulletseed", testPokemon("A", item = "Loaded Dice")).let { it.minHits to it.maxHits })
    }

    @Test
    fun `triple axel gets stronger each strike`() {
        val total = hit("tripleaxel").maxDamage!!
        val first = hit("tripleaxel").damageRolls.max()
        assertTrue(total > first * 5, "$total from $first")
    }

    @Test
    fun `parental bond adds a quarter strength strike`() {
        val once = hit("tackle").maxDamage!!.toDouble()
        assertEquals(1.25, hit("tackle", testPokemon("A", ability = "Parental Bond")).maxDamage!! / once, 0.03)
    }

    @Test
    fun `unaware and critical hits ignore the right stages`() {
        val raised = testPokemon("A", stages = mapOf("Attack" to 6))
        val normal = hit("tackle").maxDamage!!
        // A little under 4x, because the formula adds a flat 2 that isn't multiplied.
        assertEquals(3.9, hit("tackle", raised).maxDamage!!.toDouble() / normal, 0.05)
        assertEquals(normal, hit("tackle", raised, testPokemon("B", listOf("water"), ability = "Unaware")).maxDamage)
        val lowered = testPokemon("A", stages = mapOf("Attack" to -6))
        assertEquals(hit("tackle").critMaxDamage, hit("tackle", lowered).critMaxDamage)
    }

    @Test
    fun `an opponent's HP percentage becomes points using the guessed build`() {
        val opponent = testPokemon("B", listOf("water"), stats = null, hp = 50, maxHp = 100, exactHp = false)
        val set = OpponentInferenceService({ it }, { it }).infer(opponent, null, wild = false)
        val target = BattleDamageEngine.Fighter.guessed(opponent, set)
        assertEquals(BuildProfiles.stats(opponent.baseStats!!, 100, set.spread!!).hp, target.maxHp)
        assertEquals((target.maxHp + 1) / 2, target.currentHp)
        val estimate = engine.estimate("tackle", "tackle", fighter(testPokemon("A")), target, BattleDamageEngine.Field())
        assertEquals(DamageConfidence.MEDIUM, estimate.confidence)
    }

    @Test
    fun `moves without a number say why`() {
        assertEquals(CalcMoveOutcome.STATUS, hit("toxic").outcome)
        assertEquals(CalcMoveOutcome.UNSUPPORTED, hit("fissure").outcome)
        assertEquals("Move not recognised", hit("madeupmove").warnings.single())
    }

    @Test
    fun `psychic terrain blocks priority against grounded targets`() {
        val field = BattleDamageEngine.Field(terrain = "psychicterrain")
        assertEquals(CalcMoveOutcome.IMMUNE, hit("quickattack", field = field).outcome)
        assertTrue(hit("tackle", field = field).maxDamage!! > 0)
    }
}

class OpponentInferenceTest {
    private val service = OpponentInferenceService({ it }, { it })
    private fun option(name: String) = BattleOptionEntry(normalizeToken(name), name, null, 50.0)
    private val common = BattleSetEntry(
        "charizard", null, "Charizard", null, "smogon-ou-xy", 1, 0.0, 0,
        moves = listOf("Fire Blast", "Roost", "Earthquake", "Dragon Claw").map(::option),
        items = listOf(option("Charizardite X"), option("Leftovers")), abilities = listOf(option("Blaze")),
        spreads = listOf(BattleSpreadEntry("Jolly", mapOf("atk" to 252, "spe" to 252), 0.0))
    )
    private val opponent = testPokemon("Charizard", listOf("fire", "flying"), stats = null, legalAbilities = listOf("Blaze", "Solar Power"))

    @Test
    fun `wild pokemon are untrained and never given a moveset`() {
        val set = service.infer(opponent.copy(revealedMoves = listOf("Ember")), common, wild = true)
        assertEquals(listOf("Ember"), set.moves.map { it.moveName })
        assertEquals("Untrained", set.spread!!.label)
        assertNull(set.item.first)
        assertEquals("Wild Pokémon", set.sourceLabel)
    }

    @Test
    fun `seen moves come first and guesses are marked`() {
        val set = service.infer(opponent.copy(revealedMoves = listOf("Air Slash", "Roost")), common, wild = false)
        assertEquals(listOf("Air Slash", "Roost", "Fire Blast", "Earthquake"), set.moves.map { it.moveName })
        assertEquals(2, set.moves.count { it.state == InferenceValueState.GUESSED })
    }

    @Test
    fun `a mega stone is offered but never assumed`() {
        val set = service.infer(opponent, common, wild = false)
        assertNull(set.item.first)
        assertTrue("Charizardite X" in set.itemOptions && "Charizardite Y" in set.itemOptions)
    }

    @Test
    fun `picks last until the real thing is seen`() {
        val choice = ScoutChoice(item = "Choice Scarf", ability = "Solar Power", spreadLabel = "Physical wall")
        val picked = service.infer(opponent, common, wild = false, choice)
        assertEquals("Choice Scarf" to InferenceValueState.MANUAL, picked.item)
        assertEquals(InferenceValueState.MANUAL, picked.spread!!.state)
        val seen = service.infer(opponent.copy(itemName = "Leftovers", abilityName = "Blaze"), common, wild = false, choice)
        assertEquals("Leftovers" to InferenceValueState.REVEALED, seen.item)
        assertEquals("Blaze" to InferenceValueState.REVEALED, seen.ability)
        assertEquals(null to InferenceValueState.REVEALED, service.infer(opponent.copy(itemGone = true), common, wild = false, choice).item)
    }

    @Test
    fun `stepping through options wraps back to the default`() {
        val options = listOf("Default", "B", "C")
        assertEquals("B", CalcComputationService.next(options, null, 1))
        assertEquals("C", CalcComputationService.next(options, null, -1))
        assertNull(CalcComputationService.next(options, "C", 1))
        assertNull(CalcComputationService.next(listOf("Only"), null, 1))
        val set = service.infer(opponent, common, wild = false)
        assertEquals(set.spreadOptions.size, set.spreadOptions.map { it.label }.distinct().size)
    }
}

class BundledDataTest {
    private val database = BattleDatabase.loadDefault()

    @Test
    fun `sets are never borrowed between forms`() {
        val kanto = database.findSpecies("zapdos")!!
        val galar = database.findSpecies("zapdos-galar")!!
        assertEquals("zapdos", kanto.speciesKey)
        assertTrue("galar" in galar.speciesKey)
        val galarSet = database.findCommonSet(galar)
        assertTrue(galarSet == null || galarSet.speciesKey == galar.speciesKey)
    }

    @Test
    fun `every mega stone leads to a real form`() {
        val resolver = MegaResolver { database.findSpecies(it) }
        val failures = database.run {
            listOf("charizard" to "Charizardite X", "charizard" to "Charizardite Y", "gengar" to "Gengarite", "steelix" to "Steelixite",
                "latios" to "Latiosite", "mewtwo" to "Mewtwonite Y", "garchomp" to "Garchompite")
        }.filter { (species, stone) ->
            val base = findBase(species)
            val mega = resolver.evolve(testPokemon(species, base = base, nature = "jolly"), stone, emptyList())
            mega == null || mega.pokemon.baseStats == base || !MegaResolver.isMega(mega.pokemon)
        }
        assertEquals(emptyList<Any>(), failures)
    }

    @Test
    fun `mega evolution keeps real training and checks the stone`() {
        val resolver = MegaResolver { database.findSpecies(it) }
        val base = findBase("garchomp")
        val stats = BuildProfiles.stats(base, 100, BuildProfiles.forSpecies(base, false).first { it.label == "Fast attacker" })
        val garchomp = testPokemon("garchomp", listOf("dragon", "ground"), stats, base, nature = "jolly")
        val mega = resolver.evolve(garchomp, "Garchompite", emptyList())!!
        // 170 base Attack, 252 EVs, neutral nature = 439; 92 base Speed, Jolly = 311.
        assertEquals(439.0, mega.pokemon.actualStats!!.atk.toDouble(), 1.0)
        assertEquals(311.0, mega.pokemon.actualStats!!.spe.toDouble(), 1.0)
        assertEquals(stats.hp, mega.pokemon.actualStats!!.hp)
        assertEquals("Sand Force", mega.ability)
        assertNull(resolver.evolve(garchomp, "Gengarite", emptyList()))
        assertNull(resolver.evolve(garchomp, "Garchompite", listOf(testPokemon("gengar", form = "Mega"))))
        assertNotNull(resolver.evolve(garchomp, "Garchompite", listOf(testPokemon("gengar"))))
    }

    private fun findBase(species: String) = database.findSpecies(species)!!.baseStats!!.let { CalcStats(it.hp, it.atk, it.def, it.spa, it.spd, it.spe) }
}

class EntryHazardsTest {
    @Test
    fun `hp percentages round up like the game's bar`() {
        assertEquals(84, CalcPokemonSnapshot.shownPercent(370.0 / 445))
        assertEquals(50, CalcPokemonSnapshot.shownPercent(0.5))
        assertEquals(7, CalcPokemonSnapshot.shownPercent(0.07f.toDouble()))
        assertEquals(1, testPokemon("A", hp = 1).hpPercent())
        assertEquals(0, testPokemon("A", hp = 0).hpPercent())
        assertEquals(100, testPokemon("A").hpPercent())
    }

    @Test
    fun `hazards take the right share and respect boots and flight`() {
        val side = CalcSideState(mapOf("Stealth Rock" to 1, "Spikes" to 3))
        val grounded = testPokemon("A", listOf("fire"), hp = 300)
        assertEquals(300 - 75 - 75, EntryHazards.apply(grounded, side, 2.0)!!.first)
        assertEquals(300 - 150, EntryHazards.apply(testPokemon("A", listOf("fire", "flying"), hp = 300), side, 4.0)!!.first)
        assertNull(EntryHazards.apply(grounded.copy(itemName = "Heavy-Duty Boots"), side, 2.0))
        assertNull(EntryHazards.apply(grounded, CalcSideState(emptyMap()), 2.0))
    }
}
