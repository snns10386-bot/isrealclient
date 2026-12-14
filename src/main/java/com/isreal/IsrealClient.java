package com.isreal;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class IsrealClient implements ClientModInitializer {
    public static float crosshairScale = 1.0f;
    public static final double CPS = 35.0;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static KeyMapping menuKey, tellyKey, godKey, freecamKey;
    public static boolean freeLook = false;
    public static float camYaw, camPitch;
    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static double clickBank; static Vec3 lastJump = Vec3.ZERO;

    public static String status() {
        String s = switch (mode) { case TELLY -> "TELLY BRIDGE ACTIVE"; case GOD -> "GOD BRIDGE ACTIVE"; default -> "IDLE"; };
        return freeLook ? s + " + FREECAM" : s;
    }

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", InputConstants.KEY_U, cat));
        tellyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.telly", InputConstants.KEY_R, cat));
        godKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.god", InputConstants.KEY_G, cat));
        freecamKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.freecam", InputConstants.KEY_H, cat));
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }

    static void setFreeLook(LocalPlayer p, boolean on) {
        if (on == freeLook) return;
        if (on) { camYaw = p.getYRot(); camPitch = p.getXRot(); }
        else if (mode == Mode.OFF) { p.setYRot(camYaw); p.setXRot(camPitch); }   // body follows the camera again
        freeLook = on;
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { mode = Mode.OFF; freeLook = false; return; }
        if (mc.gui.screen() == null) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            if (tellyKey.consumeClick()) toggle(mc, p, Mode.TELLY);
            if (godKey.consumeClick()) toggle(mc, p, Mode.GOD);
            if (freecamKey.consumeClick()) setFreeLook(p, !freeLook);
        }
        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> {}
        }
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) {                       // stop: release keys, halt, place nothing extra
            mode = Mode.OFF; release(mc);
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(0, v.y, 0);
            setFreeLook(p, false);
            return;
        }
        mode = m;
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;     // straight line along the nearest 90
        setFreeLook(p, true);                                  // you can look around while it bridges
        lastJump = p.position();
        place(mc, p, 3);
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    // TELLY: body locked straight forward, sprint-jump nonstop, blocks placed under you
    static void telly(Minecraft mc, LocalPlayer p) {
        p.setYRot(baseYaw); p.setXRot(80);
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(true);
        mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(true);
        place(mc, p, 3);
    }

    // GOD: walk backward in a straight line, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        p.setYRot(baseYaw + 180); p.setXRot(78);
        mc.options.keyShift.setDown(false);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        place(mc, p, 3);
    }

    // ~35 CPS right-click placing: under your feet, then under where you are about to be
    static void place(Minecraft mc, LocalPlayer p, int max) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return;
        clickBank += CPS / 20.0;
        int clicks = Math.min((int) clickBank, max); clickBank -= (int) clickBank;
        if (clicks <= 0) return;
        Vec3 v = p.getDeltaMovement();
        BlockPos[] targets = {
            p.blockPosition().below(),
            BlockPos.containing(p.getX() + v.x * 2, p.getY() - 1, p.getZ() + v.z * 2)
        };
        int placed = 0;
        for (BlockPos t : targets) {
            if (placed >= clicks) break;
            BlockHitResult hit = hitFor(mc, t);
            if (hit != null) { mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit); placed++; }
        }
    }

    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    static BlockHitResult hitFor(Minecraft mc, BlockPos target) {
        if (!open(mc, target)) return null;
        Direction[] order = { Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };
        for (Direction d : order) {
            BlockPos n = target.relative(d);
            if (!open(mc, n)) {
                Direction face = d.getOpposite();
                Vec3 loc = new Vec3(n.getX() + 0.5 + face.getStepX() * 0.5,
                                    n.getY() + 0.5 + face.getStepY() * 0.5,
                                    n.getZ() + 0.5 + face.getStepZ() * 0.5);
                return new BlockHitResult(loc, face, n, false);
            }
        }
        return null;
    }
}
