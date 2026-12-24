package net.battlepanel.calc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

private object TableRules : BattleRules {
    private val moves = listOf(
        MoveFacts("leafblade", "grass", MoveFacts.Category.PHYSICAL, 90),
        MoveFacts("energyball", "grass", MoveFacts.Category.SPECIAL, 90),
        MoveFacts("earthquake", "ground", MoveFacts.Category.PHYSICAL, 100),
        MoveFacts("toxic", "poison", MoveFacts.Category.STATUS, 0)
    ).associateBy { it.id }

    override fun move(id: String, displayName: String) = moves[normalizeToken(id)] ?: moves[normalizeToken(displayName)]
    override fun effectiveness(attacking: String, defending: String) = when (attacking to defending) {
        "grass" to "water", "grass" to "ground" -> 2.0
        "ground" to "flying" -> 0.0
        "grass" to "grass" -> 0.5
        else -> 1.0
    }
    override fun itemTypeBoost(itemId: String): Pair<String?, Double>? = null
}

class ManualCalcTest {
    private val base = CalcStats(95, 95, 85, 110, 95, 85)

    private fun pokemon(name: String, types: List<String>, yours: Boolean, seen: List<String> = emptyList(), ability: String? = null) = CalcPokemonSnapshot(
        UUID.nameUUIDFromBytes(name.toByteArray()), name, name.lowercase(), name.lowercase(), name, null, 50, if (yours) 150 else 100, if (yours) 150 else 100, yours,
        null, types, null, null, if (yours) "Leaf Guard" else ability, seen, emptyMap(),
        if (yours) listOf("leafblade", "toxic", "energyball").map { CalcMoveRef(it, it) } else emptyList(),
        base, if (yours) CalcStats(150, 130, 120, 80, 85, 115) else null, false,
        legalAbilities = if (yours) emptyList() else listOf("Pressure", "Levitate")
    )

    private fun battle(foe: CalcPokemonSnapshot, id: Long = 1): CalcBattleSnapshot {
        val you = pokemon("Leafeon", listOf("grass"), true)
        return CalcBattleSnapshot(
            UUID(0, id), 3, null, null, CalcSideState(emptyMap()), CalcSideState(emptyMap()), listOf(you), listOf(foe), you.uuid, foe.uuid, you, foe, null
        )
    }

    private fun ManualCalc.fill(battle: CalcBattleSnapshot, vararg steps: Pair<CalcKey, Int>) = steps.forEach { (key, by) -> step(key, by, battle) }

    @Test
    fun `it answers at once and every entry narrows the range`() {
        val battle = battle(pokemon("Milotic", listOf("water"), false))
        val calc = ManualCalc(TableRules)
        fun range() = calc.sheet(battle).result!!.let { it.minPercent!! to it.maxPercent!! }
        assertEquals(listOf(CalcField.EV, CalcField.NATURE, CalcField.IV, CalcField.ABILITY, CalcField.ITEM), calc.sheet(battle).blank)
        assertNotNull(calc.sheet(battle).knockouts)
        assertEquals(battle.opponentTeam.first().hpPercent(), calc.sheet(battle).targetHp)
        var before = range()
        val widest = before
        listOf(CalcKey(CalcField.EV, "hp") to -4, CalcKey(CalcField.EV, "def") to 4, CalcKey(CalcField.NATURE, "def") to 1, CalcKey(CalcField.IV) to -1).forEach { step ->
            calc.fill(battle, step)
            val now = range()
            assertTrue(now.first >= before.first && now.second <= before.second && now != before, "${step.first} should narrow $before, got $now")
            before = now
        }
        assertEquals(listOf(CalcField.ABILITY, CalcField.ITEM), calc.sheet(battle).blank)

        // Stepping past the end blanks a row again.
        calc.fill(battle, CalcKey(CalcField.EV, "hp") to 4, CalcKey(CalcField.EV, "def") to -4, CalcKey(CalcField.NATURE, "def") to -1, CalcKey(CalcField.IV) to 1)
        assertEquals(widest, range())
    }

    @Test
    fun `the blank range covers every build`() {
        val battle = battle(pokemon("Milotic", listOf("water"), false))
        val widest = ManualCalc(TableRules).sheet(battle).result!!
        for (hp in listOf(1, -1)) for (def in listOf(1, -1)) for (nature in 1..3) for (iv in listOf(1, -1)) {
            val calc = ManualCalc(TableRules)
            calc.fill(battle, CalcKey(CalcField.EV, "hp") to hp, CalcKey(CalcField.EV, "def") to def, CalcKey(CalcField.IV) to iv)
            repeat(nature) { calc.fill(battle, CalcKey(CalcField.NATURE, "def") to 1) }
            val one = calc.sheet(battle).result!!
            assertTrue(one.minPercent!! >= widest.minPercent!! && one.maxPercent!! <= widest.maxPercent!!)
            assertTrue(one.minDamage!! >= widest.minDamage!! && one.maxDamage!! <= widest.maxDamage!!)
        }
    }

    @Test
    fun `the answer matches the damage engine for the same build`() {
        val foe = pokemon("Milotic", listOf("water"), false)
        val battle = battle(foe)
        val calc = ManualCalc(TableRules)
        calc.fill(
            battle, CalcKey(CalcField.EV, "hp") to -4, CalcKey(CalcField.EV, "def") to -4, CalcKey(CalcField.NATURE, "def") to 1,
            CalcKey(CalcField.NATURE, "def") to 1, CalcKey(CalcField.IV) to -1, CalcKey(CalcField.ABILITY) to 1, CalcKey(CalcField.ITEM) to 1
        )
        val spread = InferenceSpread("Bold", CalcStats(252, 0, 252, 0, 0, 0), CalcStats(31, 31, 31, 31, 31, 31), "", InferenceValueState.MANUAL)
        val set = EffectiveBattleSet("milotic", null to InferenceValueState.MANUAL, "Pressure" to InferenceValueState.MANUAL, spread, "", emptyList())
        val you = battle.playerActive!!
        val expected = BattleDamageEngine(TableRules).compute(battle, you, foe, set, you.currentHp, false).yourMoves.first()
        val actual = calc.sheet(battle).result!!
        assertTrue(expected.maxDamage!! > 0)
        assertEquals(expected.damageRolls, actual.damageRolls)
        assertEquals(expected.koLabel, actual.koLabel)
    }

    @Test
    fun `what-if boosts change the answer and match a real boost`() {
        val foe = pokemon("Milotic", listOf("water"), false)
        val battle = battle(foe)
        val calc = ManualCalc(TableRules)
        fun row(field: CalcField) = calc.sheet(battle).rows.first { it.key.field == field }
        val plain = calc.sheet(battle).result!!
        assertFalse(calc.sheet(battle).edited)
        assertEquals("0" to false, row(CalcField.YOUR_BOOST).let { it.value to it.whatIf })
        assertEquals(listOf("Your Atk", "Their Def"), calc.sheet(battle).rows.filter { "BOOST" in it.key.field.name }.map { it.label })

        calc.fill(battle, CalcKey(CalcField.YOUR_BOOST, "atk") to 1, CalcKey(CalcField.YOUR_BOOST, "atk") to 1)
        assertEquals("+2" to true, row(CalcField.YOUR_BOOST).let { it.value to it.whatIf })
        val tried = calc.sheet(battle).result!!
        assertTrue(tried.minDamage!! > plain.maxDamage!! * 0.9 && tried.maxDamage!! > plain.maxDamage!! * 1.8)

        // The same boost really in play gives the same numbers.
        val boosted = battle.playerActive!!.copy(statStages = mapOf("Attack" to 2))
        val real = battle.copy(battleId = UUID(0, 2), playerTeam = listOf(boosted), playerActive = boosted)
        val other = ManualCalc(TableRules).sheet(real)
        assertEquals(other.result!!.minDamage to other.result!!.maxDamage, tried.minDamage to tried.maxDamage)
        assertEquals("+2" to false, other.rows.first { it.key.field == CalcField.YOUR_BOOST }.let { it.value to it.whatIf })

        // Stepping back to the real value follows the battle again; stages stop at six.
        calc.fill(battle, CalcKey(CalcField.YOUR_BOOST, "atk") to -1, CalcKey(CalcField.YOUR_BOOST, "atk") to -1)
        assertFalse(calc.sheet(battle).edited)
        repeat(9) { calc.fill(battle, CalcKey(CalcField.THEIR_BOOST, "def") to -1) }
        assertEquals("-6", row(CalcField.THEIR_BOOST).value)
    }

    @Test
    fun `a what-if replaces the boost in play and does not add to it`() {
        val shown = pokemon("Milotic", listOf("water"), false).copy(statStages = mapOf("Defense" to 1, "Speed" to 2))
        val changed = shown.withStages(mapOf("def" to 3))
        assertEquals(listOf(3, 2, 0), listOf("def", "spe", "atk").map(changed::stageFor))
        assertEquals(2, changed.statStages.size)
    }

    @Test
    fun `reset clears this matchup and nothing else`() {
        val one = pokemon("Milotic", listOf("water"), false); val two = pokemon("Umbreon", listOf("dark"), false)
        val battle = battle(one).copy(opponentTeam = listOf(one, two))
        val calc = ManualCalc(TableRules)
        val blank = calc.sheet(battle).result
        calc.fill(battle, CalcKey(CalcField.EV, "hp") to 4, CalcKey(CalcField.THEIR_BOOST, "def") to 1, CalcKey(CalcField.YOUR_BOOST, "atk") to 1)
        calc.fill(battle, CalcKey(CalcField.THEIRS) to 1, CalcKey(CalcField.EV, "hp") to 4)
        assertTrue(calc.sheet(battle).edited)
        calc.fill(battle, CalcKey(CalcField.THEIRS) to 1)
        calc.reset(battle)
        assertFalse(calc.sheet(battle).edited)
        assertEquals(blank, calc.sheet(battle).result)
        calc.fill(battle, CalcKey(CalcField.THEIRS) to 1)
        assertEquals("0", calc.sheet(battle).rows.first { it.key == CalcKey(CalcField.EV, "hp") }.value)
    }

    @Test
    fun `boost rows follow the stats a move really uses`() {
        fun stats(id: String, category: MoveFacts.Category) = ManualCalc.boostStats(MoveFacts(id, "normal", category, 80))
        assertEquals(listOf("spa") to listOf("spd"), stats("shadowball", MoveFacts.Category.SPECIAL))
        assertEquals(listOf("spa") to listOf("def"), stats("psyshock", MoveFacts.Category.SPECIAL))
        assertEquals(listOf("def") to listOf("def"), stats("bodypress", MoveFacts.Category.PHYSICAL))
        assertEquals(emptyList<String>() to listOf("atk", "def"), stats("foulplay", MoveFacts.Category.PHYSICAL))
        assertEquals(emptyList<String>() to emptyList<String>(), stats("seismictoss", MoveFacts.Category.PHYSICAL))
    }

    @Test
    fun `their attacks only offer moves they have used`() {
        val quiet = ManualCalc(TableRules).apply { swap() }
        // The first look at a new battle resets everything, including the direction.
        val hidden = battle(pokemon("Milotic", listOf("water"), false))
        quiet.sheet(hidden); quiet.swap()
        assertNotNull(quiet.sheet(hidden).message)
        assertFalse(quiet.sheet(hidden).rows.any { it.key.field == CalcField.MOVE })

        val shown = battle(pokemon("Milotic", listOf("water"), false, listOf("Toxic", "Earthquake")), 2)
        quiet.sheet(shown); quiet.swap()
        val sheet = quiet.sheet(shown)
        assertEquals("earthquake", normalizeToken(sheet.rows.first { it.key.field == CalcField.MOVE }.value))
        assertEquals(listOf("Atk EVs", "Atk nature", "IVs", "Ability", "Item"), sheet.rows.filter { it.value == null }.map { it.label })
        assertNotNull(sheet.result)
    }

    @Test
    fun `seen facts are used and can't be overwritten`() {
        val battle = battle(pokemon("Milotic", listOf("water"), false, ability = "Pressure"))
        val calc = ManualCalc(TableRules)
        calc.fill(battle, CalcKey(CalcField.ABILITY) to 1)
        val row = calc.sheet(battle).rows.first { it.key.field == CalcField.ABILITY }
        assertEquals("Pressure", row.value)
        assertTrue(row.seen)
    }

    @Test
    fun `past either end a row is blank again`() {
        assertEquals(0, ManualCalc.stepNumber(null, 4, 252))
        assertEquals(252, ManualCalc.stepNumber(null, -4, 252))
        assertNull(ManualCalc.stepNumber(252, 4, 252))
        assertNull(ManualCalc.stepNumber(0, -32, 252))
        assertEquals("a", ManualCalc.cycleOrBlank(listOf("a", "b"), null, 1))
        assertNull(ManualCalc.cycleOrBlank(listOf("a", "b"), "b", 1))
        assertEquals(252, ManualCalc.stepNumber(248, 32, 252))
        assertEquals("b", ManualCalc.cycle(listOf("a", "b"), "a", 1))
        assertEquals("a", ManualCalc.cycle(listOf("a", "b"), "b", 1))
    }

    @Test
    fun `type matchups use only what has been seen`() {
        val engine = BattleDamageEngine(TableRules)
        fun matchup(move: String, foe: CalcPokemonSnapshot) = battle(foe).let { engine.matchup(move, move, it.playerActive!!, foe, it) }
        assertEquals(2.0, matchup("leafblade", pokemon("Milotic", listOf("water"), false)))
        assertEquals(1.0, matchup("earthquake", pokemon("Milotic", listOf("water"), false)))
        assertEquals(0.0, matchup("earthquake", pokemon("Milotic", listOf("water"), false, ability = "Levitate")))
        assertNull(matchup("toxic", pokemon("Milotic", listOf("water"), false)))
    }

    @Test
    fun `fair play is on exactly when a player is on the other side`() {
        val you = UUID(1, 1); val friend = UUID(1, 2); val rival = UUID(1, 3); val wild = UUID(1, 4)
        assertTrue(FairPlay.applies(listOf(listOf(you to true), listOf(rival to true)), you))
        assertTrue(FairPlay.applies(listOf(listOf(wild to false, rival to true), listOf(you to true)), you))
        assertFalse(FairPlay.applies(listOf(listOf(you to true), listOf(wild to false)), you))
        assertFalse(FairPlay.applies(listOf(listOf(you to true, friend to true), listOf(wild to false)), you))
        assertTrue(FairPlay.applies(listOf(listOf(friend to true), listOf(rival to true)), you))
    }
}
