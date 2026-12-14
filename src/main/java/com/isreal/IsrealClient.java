package com.isreal;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public class IsrealClient implements ClientModInitializer {
    public static float crosshairScale = 1.0f;
    public static int tellyKey = GLFW.GLFW_KEY_R, godKey = GLFW.GLFW_KEY_G;   // rebindable in the U menu
    public static final double CPS = 35.0;
    static KeyMapping menuKey;
    enum Mode { OFF, TELLY, GOD, SAFETY }
    static Mode mode = Mode.OFF;
    static float baseYaw; static double clickBank; static int safetyTicks; static Vec3 lastJump = Vec3.ZERO;
    static boolean tellyWas, godWas;

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", GLFW.GLFW_KEY_U, cat));
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }
    static boolean down(Minecraft mc, int key) { return GLFW.glfwGetKey(mc.getWindow().handle(), key) == GLFW.GLFW_PRESS; }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player; if (p == null || mc.level == null) { mode = Mode.OFF; return; }
        if (mc.screen == null) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            boolean t = down(mc, tellyKey), g = down(mc, godKey);
            if (t && !tellyWas) toggle(mc, Mode.TELLY);
            if (g && !godWas) toggle(mc, Mode.GOD);
            tellyWas = t; godWas = g;
        }
        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            case SAFETY -> safety(mc, p);
            default -> {}
        }
    }
    static void toggle(Minecraft mc, Mode m) {
        if (mode == m) { mode = Mode.SAFETY; safetyTicks = 12; release(mc); }
        else { mode = m; baseYaw = mc.player.getYRot(); lastJump = mc.player.position(); }
    }
    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
    }
    // TELLY: sprint-jump forward, flip the camera back in the air, place under your feet
    static void telly(Minecraft mc, LocalPlayer p) {
        mc.options.keySprint.setDown(true);
        if (p.onGround()) {
            p.setYRot(baseYaw); p.setXRot(30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            mc.options.keyJump.setDown(true);
        } else {
            p.setYRot(baseYaw + 180); p.setXRot(80);
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(true); // keeps momentum along baseYaw
            mc.options.keyJump.setDown(false);
            clickPlace(mc, p, 2);
        }
    }
    // GOD (basic): walk backwards, look down-back, place nonstop, jump about every 7 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        p.setYRot(baseYaw + 180); p.setXRot(78);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= 7 && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        clickPlace(mc, p, 2);
    }
    // after stopping: stop moving, sneak, make sure there is a block under your feet
    static void safety(Minecraft mc, LocalPlayer p) {
        release(mc); mc.options.keyShift.setDown(true);
        p.setXRot(80);
        BlockPos under = p.blockPosition().below();
        if (mc.level.getBlockState(under).canBeReplaced()) clickPlace(mc, p, 2);
        if (--safetyTicks <= 0) { mc.options.keyShift.setDown(false); mode = Mode.OFF; }
    }
    // ~35 CPS = 1.75 clicks per tick, banked
    static void clickPlace(Minecraft mc, LocalPlayer p, int max) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return;
        clickBank += CPS / 20.0;
        int n = Math.min((int) clickBank, max); clickBank -= (int) clickBank;
        for (int i = 0; i < n; i++) {
            if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, bhr);
                p.swing(InteractionHand.MAIN_HAND);
            }
        }
    }
}
