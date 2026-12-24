package net.battlepanel.calc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DamageMathTest {

    @Test
    fun `quadruple damage hit matches a hand calculation`() {
        // Level 75 Glaceon (Atk 123) Ice Fang into Garchomp (Def 163):
        // 32*65*123/163/50+2 = 33, x0.85..1, x1.5 same type, x4.
        val rolls = DamageMath.rolls(DamageMath.Hit(75, 65, 123, 163, stabModifier = 6144, typeMultiplier = 4.0))
        assertEquals(16, rolls.size)
        assertEquals(168, rolls.first())
        assertEquals(196, rolls.last())
        assertEquals(rolls.sorted(), rolls)
    }

    @Test
    fun `halves round down and thirds use the engine's fractions`() {
        assertEquals(49, DamageMath.apply(33, 6144))
        assertEquals(1, DamageMath.apply(3, 2048))
        assertEquals(130, DamageMath.apply(100, 5324))
        assertEquals(DamageMath.ONE, DamageMath.chain(emptyList()))
        assertEquals(9216, DamageMath.chain(listOf(6144, 6144)))
    }

    @Test
    fun `immune hits do nothing and any other hit does at least one`() {
        assertTrue(DamageMath.rolls(DamageMath.Hit(50, 100, 100, 100, typeMultiplier = 0.0)).all { it == 0 })
        assertTrue(DamageMath.rolls(DamageMath.Hit(1, 10, 1, 999, typeMultiplier = 0.25)).all { it == 1 })
    }

    @Test
    fun `stats match the in-game formula`() {
        // Level 100 Garchomp, 31 IVs, 252 Spe, Jolly: 333 Speed; 0 EV HP: 357.
        assertEquals(333, DamageMath.stat(102, 100, 31, 252, 110))
        assertEquals(357, DamageMath.hp(108, 100, 31, 0))
        assertEquals(1, DamageMath.hp(1, 100, 31, 252))
        assertEquals(200, DamageMath.stageStat(100, 2))
        assertEquals(50, DamageMath.stageStat(100, -2))
    }

    @Test
    fun `moving a stat to another form keeps its training`() {
        for (nature in listOf(90, 100, 110)) for ((iv, ev) in listOf(0 to 0, 31 to 252, 17 to 100)) {
            val before = DamageMath.stat(130, 75, iv, ev, nature)
            val expected = DamageMath.stat(170, 75, iv, ev, nature)
            val moved = DamageMath.rebaseStat(before, 130, 170, 75, nature)
            assertTrue(kotlin.math.abs(expected - moved) <= 1, "$expected vs $moved")
        }
        assertEquals(123, DamageMath.rebaseStat(123, 80, 80, 50, 100))
    }
}

class KoOddsTest {
    private fun once(vararg rolls: Int) = StrikePlan(listOf(rolls.toList()))

    @Test
    fun `chance of a knockout is the share of rolls that reach it`() {
        val plan = StrikePlan(listOf((85..100).toList()))
        assertEquals("OHKO", KoOdds.forecast(85, plan).label)
        assertEquals("6% OHKO", KoOdds.forecast(100, plan).label)
        assertEquals("50% OHKO", KoOdds.forecast(93, plan).label)
        assertEquals("2HKO", KoOdds.forecast(101, plan).label)
    }

    @Test
    fun `two hit odds match counting every pair of rolls`() {
        val rolls = (40..55).toList()
        val hp = 97
        val expected = rolls.sumOf { a -> rolls.count { b -> a + b >= hp } } / 256.0
        val forecast = KoOdds.forecast(hp, StrikePlan(listOf(rolls)))
        assertEquals(CalcMoveOutcome.TWO_HKO, forecast.outcome)
        assertEquals(expected, forecast.chance, 1e-9)
    }

    @Test
    fun `a slim chance over two turns is not called a 2HKO`() {
        // Only 55+55 reaches 110: one pair in 256.
        val forecast = KoOdds.forecast(110, StrikePlan(listOf((40..55).toList())))
        assertEquals("3HKO", forecast.label)
    }

    @Test
    fun `hanging on at one HP stops a single hit but not a flurry`() {
        assertEquals("2HKO", KoOdds.forecast(100, once(150), endures = true).label)
        assertEquals("OHKO", KoOdds.forecast(100, StrikePlan(listOf(listOf(150), listOf(150))), endures = true).label)
    }

    @Test
    fun `strike counts are weighted`() {
        val plan = StrikePlan(List(5) { listOf(25) }, mapOf(2 to 0.35, 3 to 0.35, 4 to 0.15, 5 to 0.15))
        assertEquals(0.30, KoOdds.forecast(100, plan).chance, 1e-9)
        assertEquals(50, plan.minDamage)
        assertEquals(125, plan.maxDamage)
    }

    @Test
    fun `a weaker first use is followed by full strength ones`() {
        assertEquals("2HKO", KoOdds.forecast(100, once(34), once(68)).label)
        assertEquals("3HKO", KoOdds.forecast(100, once(34)).label)
        assertEquals("4+ hits", KoOdds.forecast(1000, once(34)).label)
        assertEquals("Fainted", KoOdds.forecast(0, once(34)).label)
    }
}

class SpeedCompareTest {
    private fun verdict(yours: Int, min: Int, max: Int, guess: Int?, scarf: Int = max, room: Boolean = false) =
        SpeedCompare.judge(yours, min, max, guess, scarf, room).verdict

    @Test
    fun `certain only when no build changes it`() {
        assertEquals(SpeedVerdict.YOU_FIRST, verdict(300, 100, 200, 150))
        assertEquals(SpeedVerdict.YOU_LIKELY, verdict(250, 100, 200, 150, scarf = 300))
        assertEquals(SpeedVerdict.THEY_FIRST, verdict(90, 100, 200, 150))
        assertEquals(SpeedVerdict.YOU_LIKELY, verdict(160, 100, 200, 150))
        assertEquals(SpeedVerdict.THEY_LIKELY, verdict(140, 100, 200, 150))
        assertEquals(SpeedVerdict.UNCLEAR, verdict(150, 100, 200, 150))
        assertEquals(SpeedVerdict.UNCLEAR, verdict(150, 100, 200, null))
        assertEquals(SpeedVerdict.UNCLEAR, verdict(100, 100, 100, 100))
    }

    @Test
    fun `trick room turns it around`() {
        assertEquals(SpeedVerdict.THEY_FIRST, verdict(300, 100, 200, 150, room = true))
        assertEquals(SpeedVerdict.YOU_FIRST, verdict(90, 100, 200, 150, room = true))
        assertEquals(SpeedVerdict.THEY_LIKELY, verdict(160, 100, 200, 150, room = true))
    }

    @Test
    fun `says when a choice scarf would change the answer`() {
        assertTrue(SpeedCompare.judge(250, 100, 200, 150, 300).scarfWouldFlip)
        assertEquals(false, SpeedCompare.judge(350, 100, 200, 150, 300).scarfWouldFlip)
    }
}
