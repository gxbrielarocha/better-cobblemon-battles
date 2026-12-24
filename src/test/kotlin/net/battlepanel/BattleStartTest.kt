package net.battlepanel

import net.battlepanel.BattleStateTracker.FieldCondition
import net.battlepanel.BattleStateTracker.SideCondition
import net.battlepanel.BattleStateTracker.VolatileStatus
import net.battlepanel.battle.messages.TranslationKeys
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

class BattleStartTest {
    @BeforeEach @AfterEach
    fun clean() = BattleStateTracker.clear()

    @Test
    fun `what happens before the first frame is kept`() {
        val battle = UUID.randomUUID()
        BattleInfoRenderer.newBattle(battle)
        BattleStateTracker.setWeather(BattleStateTracker.Weather.RAIN)
        BattleStateTracker.checkBattleChanged(battle)
        assertNotNull(BattleStateTracker.weather)
        BattleInfoRenderer.newBattle(UUID.randomUUID())
        assertNull(BattleStateTracker.weather, "the next battle starts clean")
    }

    @Test
    fun `only Pokemon on the field hear Perish Song`() {
        val out = UUID.randomUUID(); val benched = UUID.randomUUID()
        BattleStateTracker.registerPokemon(benched, "Lapras", false)
        BattleStateTracker.registerPokemon(out, "Gengar", false)
        BattleStateTracker.applyPerishSong(listOf(out))
        assertEquals(listOf(VolatileStatus.PERISH_SONG), BattleStateTracker.getVolatileStatuses(out).map { it.type })
        assertTrue(BattleStateTracker.getVolatileStatuses(benched).isEmpty())
    }

    @Test
    fun `sports and pledges start and end`() {
        for (keys in listOf(TranslationKeys.FIELD_START_KEYS, TranslationKeys.FIELD_END_KEYS)) assertEquals(FieldCondition.entries.toSet(), keys.values.toSet())
        for (keys in listOf(TranslationKeys.SIDE_START_KEYS, TranslationKeys.SIDE_END_KEYS))
            assertEquals(SideCondition.entries.flatMap { listOf(it to true, it to false) }.toSet(), keys.values.toSet())
        assertEquals(FieldCondition.MUD_SPORT, TranslationKeys.FIELD_START_KEYS["cobblemon.battle.fieldstart.mudsport"])
        assertEquals(SideCondition.GRASS_PLEDGE to false, TranslationKeys.SIDE_START_KEYS["cobblemon.battle.sidestart.opponent.grasspledge"])
        assertEquals(listOf(4, 4, 4), listOf(SideCondition.FIRE_PLEDGE, SideCondition.GRASS_PLEDGE, SideCondition.WATER_PLEDGE).map { it.baseDuration })
    }
}
