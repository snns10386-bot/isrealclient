package com.isreal;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

public class ModMenuScreen extends Screen {
    KeyMapping rebinding = null;
    public ModMenuScreen() { super(Component.literal("Isreal Client")); }

    @Override protected void init() {
        int x = width / 2 - 100, y = height / 2 - 50;
        addRenderableWidget(Button.builder(Component.literal("Telly Bridge bind: " + IsrealClient.tellyKey.getTranslatedKeyMessage().getString()),
            b -> { rebinding = IsrealClient.tellyKey; b.setMessage(Component.literal("Press a key...")); }).bounds(x, y, 200, 20).build());
        addRenderableWidget(Button.builder(Component.literal("God Bridge bind: " + IsrealClient.godKey.getTranslatedKeyMessage().getString()),
            b -> { rebinding = IsrealClient.godKey; b.setMessage(Component.literal("Press a key...")); }).bounds(x, y + 26, 200, 20).build());
        addRenderableWidget(new AbstractSliderButton(x, y + 52, 200, 20,
            Component.literal("Crosshair size: " + String.format("%.1f", IsrealClient.crosshairScale)),
            (IsrealClient.crosshairScale - 0.5) / 3.5) {
            @Override protected void updateMessage() { setMessage(Component.literal("Crosshair size: " + String.format("%.1f", 0.5 + value * 3.5))); }
            @Override protected void applyValue() { IsrealClient.crosshairScale = (float) (0.5 + value * 3.5); }
        });
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(x, y + 84, 200, 20).build());
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if (rebinding != null) {
            if (event.key() != InputConstants.KEY_ESCAPE) {
                rebinding.setKey(InputConstants.Type.KEYSYM.getOrCreate(event.key()));
                KeyMapping.resetMapping();
                this.minecraft.options.save();
            }
            rebinding = null; rebuildWidgets(); return true;
        }
        return super.keyPressed(event);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        String t = "ISREAL CLIENT";
        g.text(this.font, t, width / 2 - font.width(t) / 2, height / 2 - 80, 0xFFFFFFFF, true);
    }
}
