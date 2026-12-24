package net.battlepanel.tracking

import net.battlepanel.ui.FieldAndBoosts
import net.battlepanel.ui.shared.LayoutRect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

class RecapLogTest {
    private val mine = UUID(0, 1)
    private val foe = UUID(0, 2)

    @Test
    fun `hits and knockouts are credited to the move that caused them`() {
        val log = RecapLog()
        log.moveUsed("Leafeon", "Bullet Seed", yours = true)
        log.health(1, foe, "Milotic", yours = false, before = 100f, now = 80f)
        log.health(1, foe, "Milotic", yours = false, before = 100f, now = 55f)
        log.moveUsed("Milotic", "Ice Beam", yours = false)
        log.health(1, mine, "Leafeon", yours = true, before = 100f, now = 40f)
        log.moveUsed("Leafeon", "Leaf Blade", yours = true)
        log.health(2, foe, "Milotic", yours = false, before = 100f, now = 0f)
        log.result(yours = true)
        val recap = log.summary(2)
        assertEquals(true, recap.won)
        assertEquals("Leaf Blade", recap.bestHit?.move)
        assertEquals(55f, recap.bestHit?.percent)
        assertEquals(60f, recap.worstHit?.percent)
        assertEquals(listOf("Leafeon" to 100f), recap.dealt)
        assertEquals(RecapKnockout(2, "Milotic", "Leafeon", "Leaf Blade", theirs = true), recap.knockouts.single())
    }

    @Test
    fun `poison, recoil and healing are not credited to a move`() {
        val log = RecapLog()
        log.moveUsed("Leafeon", "Double-Edge", yours = true)
        log.health(1, mine, "Leafeon", yours = true, before = 100f, now = 70f)
        log.passive()
        log.health(1, foe, "Milotic", yours = false, before = 10f, now = 0f)
        log.seen(mine, 100f)
        log.health(2, mine, "Leafeon", yours = true, before = 70f, now = 100f)
        val recap = log.summary(2)
        assertNull(recap.bestHit)
        assertNull(recap.worstHit)
        assertNull(recap.won, "no winner was announced")
        assertNull(recap.knockouts.single().by)
    }

    @Test
    fun `a forfeit is a loss for whoever gave up`() {
        assertEquals(false, RecapLog().apply { forfeit(yours = true) }.summary(1).won)
        assertEquals(true, RecapLog().apply { forfeit(yours = false) }.summary(1).won)
    }

    @Test
    fun `icons start past a box that covers them`() {
        val log = LayoutRect(100, 100, 200, 80)
        assertEquals(100, FieldAndBoosts.startBeside(log, 18, listOf(LayoutRect(50, 10, 100, 60), LayoutRect(0, 0, 0, 0))))
        assertEquals(153, FieldAndBoosts.startBeside(log, 18, listOf(LayoutRect(50, 10, 100, 85))))
        assertEquals(100, FieldAndBoosts.startBeside(log, 18, listOf(LayoutRect(50, 10, 240, 85))), "no room left beside it")
    }

    @Test
    fun `icons wrap and every hazard has one`() {
        assertEquals(listOf(listOf(0, 1), listOf(2)), FieldAndBoosts.wrap(listOf(30, 30, 30), 70, 3))
        assertEquals(listOf(listOf(0)), FieldAndBoosts.wrap(listOf(90), 70, 3))
        LiveNotes.HAZARDS.forEach { assertNotNull(javaClass.getResource("/assets/cobblemon_battle_panel/textures/gui/field/${it.name.lowercase()}.png"), it.name) }
        assertEquals("Badly poisoned", LiveNotes.statusName("poisonbadly"))
        assertEquals("Paralyzed", LiveNotes.statusName("paralysis"))
        assertNull(LiveNotes.statusName(null))
    }
}
