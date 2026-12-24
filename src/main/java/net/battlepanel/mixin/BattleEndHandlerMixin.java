package net.battlepanel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.cobblemon.mod.common.client.net.battle.BattleEndHandler;
import com.cobblemon.mod.common.net.messages.client.battle.BattleEndPacket;
import net.battlepanel.BattleInfoPanel;
import net.battlepanel.BattleLog;
import net.battlepanel.BattleLogWidget;
import net.battlepanel.BattleStateTracker;
import net.battlepanel.DamageTracker;
import net.battlepanel.MoveTooltipRenderer;
import net.battlepanel.TeamIndicatorUI;
import net.battlepanel.tracking.BattleRecap;
import net.minecraft.client.MinecraftClient;

/**
 * Mixin to clear tracking when battle ends.
 */
@Mixin(value = BattleEndHandler.class, remap = false)
public class BattleEndHandlerMixin {

    /**
     * Inject at the start of handle() to clear our trackers.
     */
    @Inject(method = "handle", at = @At("HEAD"))
    private void onHandle(BattleEndPacket packet, MinecraftClient client, CallbackInfo ci) {
        // First, while the battle can still be read.
        BattleRecap.INSTANCE.finish();
        BattleStateTracker.INSTANCE.clear();
        TeamIndicatorUI.INSTANCE.clear();
        BattleInfoPanel.INSTANCE.clearBattleState();
        BattleLog.INSTANCE.clear();
        BattleLogWidget.INSTANCE.clear();
        DamageTracker.INSTANCE.clear();
        MoveTooltipRenderer.INSTANCE.clear();
    }
}
