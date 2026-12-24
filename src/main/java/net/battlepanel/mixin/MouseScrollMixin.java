package net.battlepanel.mixin;

import net.battlepanel.BattleInfoPanel;
import net.battlepanel.BattleLogWidget;
import net.battlepanel.MoveTooltipRenderer;
import net.battlepanel.PanelConfig;
import net.battlepanel.ServerLimits;
import net.battlepanel.TeamIndicatorUI;
import net.battlepanel.UIUtils;
import net.battlepanel.ui.intel.IntelPanel;
import com.cobblemon.mod.common.client.CobblemonClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin to intercept mouse scroll events for panel scaling.
 */
@Mixin(Mouse.class)
public abstract class MouseScrollMixin {

    @Shadow
    private double x;

    @Shadow
    private double y;

    /** A click on one of this mod's boxes must not also press the battle button underneath. */
    @Inject(method = "onMouseButton", at = @At("HEAD"), cancellable = true)
    private void battlepanel$keepClick(long window, int button, int action, int mods, CallbackInfo ci) {
        if (action == 1 && button == 0 && IntelPanel.INSTANCE.ownsClick(this.x, this.y)) {
            ci.cancel();
        }
    }

    @Inject(
        method = "onMouseScroll",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        // Only intercept during battle
        if (CobblemonClient.INSTANCE.getBattle() != null && ServerLimits.INSTANCE.getAllowMod() && UIUtils.INSTANCE.mouseIsFree(MinecraftClient.getInstance())) {
            // Let the move tooltip try to handle the scroll first (highest priority when in Fight menu)
            if (PanelConfig.INSTANCE.getEnableMoveTooltips() &&
                MoveTooltipRenderer.INSTANCE.handleScroll(vertical)) {
                ci.cancel();
                return;
            }
            // Then let the team indicator tooltip try
            if (PanelConfig.INSTANCE.getEnableTeamIndicators() &&
                TeamIndicatorUI.INSTANCE.handleScroll(vertical)) {
                ci.cancel();
                return;
            }
            // Then let the battle log widget try
            if (PanelConfig.INSTANCE.getEnableBattleLog() &&
                BattleLogWidget.INSTANCE.onScroll(this.x, this.y, vertical)) {
                ci.cancel();
                return;
            }
            if (IntelPanel.INSTANCE.onScroll(this.x, this.y, vertical)) {
                ci.cancel();
                return;
            }
            // Finally try the info panel
            if (PanelConfig.INSTANCE.getEnableBattleInfoPanel() &&
                BattleInfoPanel.INSTANCE.onScroll(this.x, this.y, vertical)) {
                ci.cancel();
            }
        }
    }
}
