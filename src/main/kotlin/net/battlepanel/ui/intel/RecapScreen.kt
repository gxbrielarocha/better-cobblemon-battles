package net.battlepanel.ui.intel

import net.battlepanel.tracking.BattleRecap
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text

/** Frees the mouse while the last recap is looked at; [RecapBox] draws it. */
class RecapScreen : Screen(Text.translatable("cobblemon_battle_panel.panel.last_battle")) {
    // No dimming or blur, which would cover the box.
    override fun renderBackground(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) = Unit
    override fun shouldPause(): Boolean = false
    override fun removed() = BattleRecap.dismiss()
}
