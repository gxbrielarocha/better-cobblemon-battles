package net.battlepanel.battle.state

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

class PokemonRegistryTest {
    private val registry = PokemonRegistry
    private fun id(n: Long) = UUID(0, n)
    private val mine = id(1); private val anns = id(2); private val bobs = id(3); private val cats = id(4)

    @BeforeEach
    fun fourTrainersWithTheSamePokemon() {
        registry.clear()
        registry.setTrainers(listOf("Me", "Ann"), listOf("Bob", "Cat"), "Me")
        listOf(Triple(mine, true, "Me"), Triple(anns, true, "Ann"), Triple(bobs, false, "Bob"), Triple(cats, false, "Cat")).forEach { (uuid, ally, who) ->
            registry.registerPokemon(uuid, "Garchomp", ally, who)
        }
    }

    @Test
    fun `every trainer's Pokemon is found by its owner`() {
        assertEquals(listOf(mine, anns, bobs, cats), listOf("Me", "Ann", "Bob", "Cat").map { registry.resolvePokemonUuid("$it's Garchomp") })
        assertEquals(cats, registry.resolvePokemonUuid("cat's garchomp!"))
        assertEquals(listOf(cats), registry.resolvePokemonUuids("Cat's Garchomp", preferAlly = true))
    }

    @Test
    fun `an unseen Pokemon is not swapped for someone else's`() {
        registry.registerPokemon(id(9), "Milotic", false, "Bob")
        assertNull(registry.resolvePokemonUuid("Cat's Milotic"))
        assertEquals(id(9), registry.resolvePokemonUuid("Bob's Milotic"))
    }

    @Test
    fun `names inside names, ranks and underscores`() {
        registry.clear()
        registry.setTrainers(listOf("Me"), listOf("Ann", "Anna", "Ann_"), "Me")
        listOf("Ann", "Anna", "Ann_").forEachIndexed { at, who -> registry.registerPokemon(id(at + 10L), "Garchomp", false, who) }
        assertEquals(listOf(id(10), id(11), id(12)), listOf("Ann", "Anna", "Ann_").map { registry.resolvePokemonUuid("$it's Garchomp") })
        assertEquals(id(11), registry.resolvePokemonUuid("[VIP] Anna's Garchomp"))
    }

    @Test
    fun `the same Pokemon on both sides of a single battle`() {
        registry.clear()
        registry.setTrainers(listOf("Me"), listOf("Bob"), "Me")
        registry.registerPokemon(mine, "Garchomp", true, "Me")
        registry.registerPokemon(bobs, "Garchomp", false, "Bob")
        assertEquals(bobs, registry.resolvePokemonUuid("Bob's Garchomp"))
        assertEquals(mine, registry.resolvePokemonUuid("Me's Garchomp"))
        assertNull(registry.trainerLabel(bobs), "one trainer a side needs no label")
    }

    @Test
    fun `labels only where they help`() {
        assertEquals(listOf(null, "Ann", "Bob", "Cat"), listOf(mine, anns, bobs, cats).map(registry::trainerLabel))
        assertTrue(registry.sameTrainer(mine, id(99)))
        assertFalse(registry.sameTrainer(mine, anns))
    }

    @Test
    fun `a trainer with two alike means the one sent out last`() {
        val second = id(5)
        registry.registerPokemon(second, "Garchomp", false, "Bob")
        assertEquals(second, registry.resolvePokemonUuid("Bob's Garchomp"))
        registry.registerPokemon(bobs, "Garchomp", false, "Bob")
        assertEquals(bobs, registry.resolvePokemonUuid("Bob's Garchomp"))
    }

    @Test
    fun `moves go to the right one`() {
        MoveTracker.clear()
        MoveTracker.addRevealedMove("Cat's Garchomp", "Earthquake")
        assertEquals(listOf(emptySet(), emptySet(), emptySet(), setOf("Earthquake")), listOf(mine, anns, bobs, cats).map(MoveTracker::getRevealedMoves))
    }
}
