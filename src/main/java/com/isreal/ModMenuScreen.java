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
    static final int PW = 300, PH = 270;
    static final int BG = 0xF00B0B12, CARD = 0xFF171722, EDGE = 0xFF2A2A3A, TEXT = 0xFFFFFFFF, DIM = 0xFF8C8CA0;
    KeyMapping rebinding = null;
    int px, py;

    public ModMenuScreen() { super(Component.literal("Isreal Client")); }

    @Override protected void init() {
        px = width / 2 - PW / 2; py = height / 2 - PH / 2;
        int bx = px + PW - 20 - 110;
        addRenderableWidget(Button.builder(bindLabel(IsrealClient.tellyKey),
            b -> { rebinding = IsrealClient.tellyKey; b.setMessage(Component.literal("Press a key...")); })
            .bounds(bx, py + 78, 110, 20).build());
        addRenderableWidget(Button.builder(bindLabel(IsrealClient.godKey),
            b -> { rebinding = IsrealClient.godKey; b.setMessage(Component.literal("Press a key...")); })
            .bounds(bx, py + 128, 110, 20).build());
        addRenderableWidget(new AbstractSliderButton(px + 20, py + 178, PW - 40, 20,
            Component.literal("Size: " + String.format("%.1f", IsrealClient.crosshairScale)),
            (IsrealClient.crosshairScale - 0.5) / 3.5) {
            @Override protected void updateMessage() { setMessage(Component.literal("Size: " + String.format("%.1f", 0.5 + value * 3.5))); }
            @Override protected void applyValue() { IsrealClient.crosshairScale = (float) (0.5 + value * 3.5); }
        });
        addRenderableWidget(Button.builder(Component.literal("Scaffold: " + (IsrealClient.scaffoldOn ? "ON" : "OFF")),
            b -> { IsrealClient.scaffoldOn = !IsrealClient.scaffoldOn; rebuildWidgets(); })
            .bounds(px + 20, py + PH - 30, 120, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
            .bounds(px + PW - 20 - 100, py + PH - 30, 100, 20).build());
    }

    Component bindLabel(KeyMapping k) {
        return Component.literal("[ " + k.getTranslatedKeyMessage().getString() + " ]");
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (rebinding != null) {
            if (event.key() != InputConstants.KEY_ESCAPE) {
                rebinding.setKey(InputConstants.getKey(event));
                KeyMapping.resetMapping();
                this.minecraft.options.save();
            }
            rebinding = null; rebuildWidgets(); return true;
        }
        return super.keyPressed(event);
    }

    void card(GuiGraphicsExtractor g, int y, int h, String title, String sub) {
        int x = px + 12, w = PW - 24;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, EDGE);
        g.fill(x, y, x + w, y + h, CARD);
        g.fill(x, y, x + 3, y + h, 0xFF4DA3FF);
        g.text(this.font, title, x + 10, y + 8, TEXT, true);
        g.text(this.font, sub, x + 10, y + 20, DIM, false);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(px - 2, py - 2, px + PW + 2, py + PH + 2, 0xFF1E3A5F);
        g.fill(px, py, px + PW, py + PH, BG);
        int a = (int) (170 + 85 * Math.sin(System.currentTimeMillis() / 350.0));
        g.fill(px, py, px + PW, py + 3, (a << 24) | 0x4DA3FF);

        String title = "ISREAL CLIENT";
        g.text(this.font, title, px + PW / 2 - font.width(title) / 2, py + 14, TEXT, true);
        String st = "Status: " + IsrealClient.status();
        g.text(this.font, st, px + PW / 2 - font.width(st) / 2, py + 28, IsrealClient.status().equals("IDLE") ? DIM : 0xFF55FF88, false);
        g.fill(px + 12, py + 42, px + PW - 12, py + 43, EDGE);

        card(g, py + 52, 44, "TELLY BRIDGE", "Jump, flip, place under you");
        card(g, py + 102, 44, "GOD BRIDGE", "Backward, jump every 6 blocks");
        card(g, py + 152, 52, "CROSSHAIR", "Resize your crosshair");

        String hint = rebinding != null ? "Press any key  (ESC to cancel)" : "Click a bind, then press any key";
        g.text(this.font, hint, px + PW / 2 - font.width(hint) / 2, py + PH - 46, DIM, false);

        super.extractRenderState(g, mx, my, delta);
    }
}
