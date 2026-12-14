package com.isreal;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public class ModMenuScreen extends Screen {
    int rebinding = 0; // 1 telly, 2 god
    public ModMenuScreen() { super(Component.literal("Isreal Client")); }
    static String name(int k) { String n = GLFW.glfwGetKeyName(k, 0); return n != null ? n.toUpperCase() : "KEY " + k; }

    @Override protected void init() {
        int x = width / 2 - 100, y = height / 2 - 50;
        addRenderableWidget(Button.builder(Component.literal("Telly Bridge bind: " + name(IsrealClient.tellyKey)),
            b -> { rebinding = 1; b.setMessage(Component.literal("Press a key...")); }).bounds(x, y, 200, 20).build());
        addRenderableWidget(Button.builder(Component.literal("God Bridge bind: " + name(IsrealClient.godKey)),
            b -> { rebinding = 2; b.setMessage(Component.literal("Press a key...")); }).bounds(x, y + 26, 200, 20).build());
        addRenderableWidget(new AbstractSliderButton(x, y + 52, 200, 20,
            Component.literal("Crosshair size: " + String.format("%.1f", IsrealClient.crosshairScale)),
            (IsrealClient.crosshairScale - 0.5) / 3.5) {
            @Override protected void updateMessage() { setMessage(Component.literal("Crosshair size: " + String.format("%.1f", 0.5 + value * 3.5))); }
            @Override protected void applyValue() { IsrealClient.crosshairScale = (float) (0.5 + value * 3.5); }
        });
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(x, y + 84, 200, 20).build());
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if (rebinding != 0) {
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) {
                if (rebinding == 1) IsrealClient.tellyKey = event.key(); else IsrealClient.godKey = event.key();
            }
            rebinding = 0; rebuildWidgets(); return true;
        }
        return super.keyPressed(event);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        String t = "ISREAL CLIENT";
        g.text(this.font, t, width / 2 - font.width(t) / 2, height / 2 - 80, 0xFFFFFFFF, true);
    }
}
