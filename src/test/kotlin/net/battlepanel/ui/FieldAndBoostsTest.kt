package net.battlepanel.ui

import net.battlepanel.BattleStateTracker
import net.battlepanel.BattleStateTracker.BattleStat
import net.battlepanel.ui.shared.LayoutRect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class FieldAndBoostsTest {
    @Test
    fun `stages become the multipliers the game uses`() {
        assertEquals(listOf("1", "1.5", "2", "2.5", "3", "3.5", "4"), (0..6).map { FieldAndBoosts.multiplier(it, 2) })
        assertEquals(listOf("0.67", "0.5", "0.4", "0.33", "0.29", "0.25"), (-1 downTo -6).map { FieldAndBoosts.multiplier(it, 2) })
        assertEquals("1.33", FieldAndBoosts.multiplier(1, 3))
        assertEquals("3", FieldAndBoosts.multiplier(6, 3))
    }

    @Test
    fun `labels skip unchanged stats and put the biggest change first`() {
        val labels = FieldAndBoosts.labels(mapOf(BattleStat.ATTACK to 1, BattleStat.DEFENSE to 0, BattleStat.SPEED to -2, BattleStat.EVASION to 1)) { it.name }
        assertEquals(listOf("x0.5 SPEED", "x1.5 ATTACK", "x1.33 EVASION"), labels.map { it.text })
        assertEquals(listOf(false, true, true), labels.map { it.raised })
    }

    @Test
    fun `plates are found where the game draws them`() {
        assertEquals(LayoutRect(12, 10, 140, 40), FieldAndBoosts.tile(true, 0, 1, false, 533))
        assertEquals(LayoutRect(381, 10, 140, 40), FieldAndBoosts.tile(false, 0, 1, false, 533))
        assertEquals(LayoutRect(16, 10, 128, 28), FieldAndBoosts.tile(true, 0, 2, true, 533))
        assertEquals(LayoutRect(393, 40, 128, 28), FieldAndBoosts.tile(false, 1, 2, true, 533))
    }

    @Test
    fun `every weather and terrain has an icon`() {
        val names = BattleStateTracker.Weather.entries.map { it.name.lowercase() } + BattleStateTracker.Terrain.entries.map { "${it.name.lowercase()}_terrain" }
        names.forEach { assertNotNull(javaClass.getResource("/assets/cobblemon_battle_panel/textures/gui/field/$it.png"), it) }
    }
}
