package net.battlepanel

import net.fabricmc.api.ClientModInitializer
import net.battlepanel.tracking.BattleRecap
import net.battlepanel.ui.intel.IntelPanel
import net.battlepanel.ui.intel.RecapScreen
import net.battlepanel.ui.shared.tr
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

object BattlePanelClient : ClientModInitializer {

    lateinit var togglePanelKey: KeyBinding
        private set
    /** Unbound by default; players can pick a key in Controls. */
    lateinit var toggleIntelKey: KeyBinding
        private set
    lateinit var increaseFontKey: KeyBinding
        private set
    lateinit var decreaseFontKey: KeyBinding
        private set

    override fun onInitializeClient() {
        BattlePanelMod.LOGGER.info("${BattlePanelMod.DISPLAY_NAME} client initializing...")

        ServerLimits.register()
        BattleInfoPanel.initialize()
        IntelPanel.initialize()
        registerKeybindings()
        registerHudRenderer()
        registerRecap()

        BattlePanelMod.LOGGER.info("${BattlePanelMod.DISPLAY_NAME} client initialized")
    }

    private fun registerRecap() {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(ClientCommandManager.literal("battlesettings").executes { context ->
                if (!FabricLoader.getInstance().isModLoaded("cloth-config")) context.source.sendFeedback(Text.literal(tr("Settings need the Cloth Config mod.")))
                else context.source.client.let { client -> client.send { client.setScreen(SettingsScreen.create(null)) } }
                1
            })
            dispatcher.register(ClientCommandManager.literal("battlerecap").executes { context ->
                val refusal = when {
                    !ServerLimits.allowMod -> Text.translatable("cobblemon_battle_panel.server.mod_off").string
                    BattleRecap.last == null -> tr("No battles against other players since the game started.")
                    else -> null
                }
                // The chat screen closes after the command runs, so open this one just after that.
                if (refusal != null) context.source.sendFeedback(Text.literal(refusal))
                else context.source.client.let { client -> client.send { client.setScreen(RecapScreen()) } }
                1
            })
        }
    }

    private fun registerHudRenderer() {
        ClientTickEvents.END_CLIENT_TICK.register { BattleInfoRenderer.track() }
        HudRenderCallback.EVENT.register { context, _ ->
            BattleInfoRenderer.render(context)
        }
    }

    private fun registerKeybindings() {
        togglePanelKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding(
                "key.cobblemon_battle_panel.toggle_panel",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                "category.cobblemon_battle_panel"
            )
        )

        toggleIntelKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding(
                "key.cobblemon_battle_panel.toggle_intel",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "category.cobblemon_battle_panel"
            )
        )

        increaseFontKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding(
                "key.cobblemon_battle_panel.increase_font",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_BRACKET,
                "category.cobblemon_battle_panel"
            )
        )

        decreaseFontKey = KeyBindingHelper.registerKeyBinding(
            KeyBinding(
                "key.cobblemon_battle_panel.decrease_font",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_LEFT_BRACKET,
                "category.cobblemon_battle_panel"
            )
        )
    }
}
