package net.battlepanel

import com.cobblemon.mod.common.client.CobblemonClient
import net.battlepanel.ui.FieldAndBoosts
import net.battlepanel.ui.intel.CalcBox
import net.battlepanel.ui.intel.IntelPanel
import net.battlepanel.ui.intel.RecapBox
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import java.util.UUID

/**
 * Renders battle information overlays.
 */
object BattleInfoRenderer {

    /** Called as a battle starts, before anything about it is noted. */
    fun newBattle(battleId: UUID) {
        BattleStateTracker.checkBattleChanged(battleId)
        IntelPanel.retry()
        FieldAndBoosts.retry()
        listOf(CalcBox, RecapBox).forEach { it.retry() }
    }

    /** Every tick, because nothing below runs while the HUD is hidden with F1. */
    fun track() {
        BattleInfoPanel.track()
        if (CobblemonClient.battle != null) TeamIndicatorUI.track()
    }

    fun render(context: DrawContext) {
        // Clear stale move tooltip state when BattleMoveSelection stops rendering.
        // Must run before panels check shouldHandleFontInput() and before the
        // F1 early return (otherwise staleness is never detected while HUD is hidden).
        MoveTooltipRenderer.resetIfStale()

        // Respect F1 to hide HUD
        if (MinecraftClient.getInstance().options.hudHidden) return

        // Critical: Check for battle changes FIRST when any feature needs state tracking
        // This ensures state is cleared when a new battle starts, regardless of which features are enabled
        if (PanelConfig.needsBattleStateTracking()) {
            CobblemonClient.battle?.let { battle ->
                BattleStateTracker.checkBattleChanged(battle.battleId)
            }
        }

        if (!ServerLimits.allowMod) {
            // Nothing left behind that could still catch a click.
            IntelPanel.hide()
            CalcBox.hide()
            RecapBox.hide()
            return
        }

        if (PanelConfig.enableTeamIndicators) {
            TeamIndicatorUI.render(context)
        }
        // Always runs: it also keeps the tracked battle up to date, and decides itself whether to draw.
        BattleInfoPanel.render(context)
        if (PanelConfig.enableBattleLog) {
            BattleLogWidget.render(context)
        }
        FieldAndBoosts.render(context)
        // Raised a little, so text from the HUD or another panel can't show through it.
        raised(context, 50f) { IntelPanel.render(context) }
        raised(context, 75f) {
            CalcBox.render(context)
            RecapBox.render(context)
        }

        // Tooltip renders LAST to appear on top of everything
        if (PanelConfig.enableTeamIndicators) {
            raised(context, 100f) { TeamIndicatorUI.renderHoverTooltip(context) }
        }
    }

    /** Draws above everything already on the HUD, whatever order the text ends up flushed in. */
    fun raised(context: DrawContext, by: Float, draw: () -> Unit) {
        context.draw()
        context.matrices.push()
        context.matrices.translate(0f, 0f, by)
        try {
            draw()
            context.draw()
        } finally {
            context.matrices.pop()
        }
    }
}
