package net.battlepanel

import io.netty.buffer.Unpooled
import net.minecraft.network.RegistryByteBuf
import net.minecraft.registry.DynamicRegistryManager
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ServerRulesTest {
    @Test
    fun `everything is allowed unless the file says otherwise`() {
        assertEquals(ServerRules(true, true), ServerRules.fromJson("{}"))
        assertEquals(ServerRules(true, false), ServerRules.fromJson("""{"allowCalculatorInPlayerBattles": false}"""))
        assertEquals(ServerRules(false, true), ServerRules.fromJson("""{"allowMod": false}"""))
        for (rules in all) assertEquals(rules, ServerRules.fromJson(rules.toJson()))
    }

    @Test
    fun `a broken file is reported instead of quietly read as something else`() {
        for (text in listOf("", "{allowMod: fal", "[]")) assertThrows(Exception::class.java) { ServerRules.fromJson(text) }
    }

    @Test
    fun `the calculator switch only touches player battles`() {
        val noCalc = ServerRules(allowCalculatorInPlayerBattles = false)
        assertFalse(noCalc.calculatorAllowed(playerBattle = true))
        assertTrue(noCalc.calculatorAllowed(playerBattle = false))
        assertFalse(ServerRules(allowMod = false).calculatorAllowed(playerBattle = false))
        assertTrue(ServerRules().calculatorAllowed(playerBattle = true))
    }

    @Test
    fun `rules arrive as they were sent`() {
        for (rules in all) {
            val buffer = RegistryByteBuf(Unpooled.buffer(), DynamicRegistryManager.EMPTY)
            ServerRules.CODEC.encode(buffer, rules)
            assertEquals(2, buffer.readableBytes())
            assertEquals(rules, ServerRules.CODEC.decode(buffer))
        }
    }

    /** A dedicated server has no client classes, so one mention here would stop it from starting. */
    @Test
    fun `the server half never touches client code`() {
        for (name in listOf("BattlePanelMod", "ServerRules", "ServerRules\$Companion", "ServerRulesHost")) {
            val bytes = ServerRules::class.java.getResourceAsStream("/net/battlepanel/$name.class")!!.readBytes().toString(Charsets.ISO_8859_1)
            for (banned in listOf("net/minecraft/client", "fabric/api/client", "cobblemon/mod/common/client", "ServerLimits", "BattlePanelClient", "battlepanel/ui"))
                assertFalse(banned in bytes, "$name mentions $banned")
        }
    }

    private val all = listOf(true, false).flatMap { a -> listOf(true, false).map { b -> ServerRules(a, b) } }
}
