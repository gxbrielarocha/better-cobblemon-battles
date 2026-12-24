package net.battlepanel.mixin;

import com.cobblemon.mod.common.client.gui.battle.BattleGUI;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.battlepanel.ui.intel.IntelPanel;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.MutableText;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The battle screen draws its "press a key to move around" hint above the whole HUD.
 * Skips it while the intel panel is underneath, where neither would be readable.
 */
@Mixin(value = BattleGUI.class, remap = false)
public class BattleHintMixin {

    // Cosmetic only, so a Cobblemon update that moves this call must not stop the game from loading.
    @WrapWithCondition(
        method = {"render", "method_25394"},
        at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledText$default"),
        remap = false,
        require = 0
    )
    private boolean battlepanel$showHint(
        DrawContext context, Identifier font, MutableText text, Number x, Number y, float scale, Number opacity,
        int maxCharacterWidth, int colour, boolean centered, boolean shadow, Integer mouseX, Integer mouseY, int mask, Object marker
    ) {
        return !IntelPanel.INSTANCE.covers(x.intValue(), y.intValue());
    }
}
