package com.isreal.mixin;

import com.isreal.IsrealClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// 26.2+ moved the HUD into its own class (Hud). If your build says the target is missing,
// try net.minecraft.client.gui.Gui instead.
@Mixin(targets = "net.minecraft.client.gui.Hud")
public class HudMixin {
    @Inject(method = "extractCrosshair", at = @At("HEAD"), require = 0)
    private void isreal$pre(GuiGraphicsExtractor g, DeltaTracker t, CallbackInfo ci) {
        float s = IsrealClient.crosshairScale;
        float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(s, s);
        g.pose().translate(-cx, -cy);
    }
    @Inject(method = "extractCrosshair", at = @At("RETURN"), require = 0)
    private void isreal$post(GuiGraphicsExtractor g, DeltaTracker t, CallbackInfo ci) {
        g.pose().popMatrix();
    }
}
