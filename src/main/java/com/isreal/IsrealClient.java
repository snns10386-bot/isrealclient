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
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class IsrealClient implements ClientModInitializer {
    public static float crosshairScale = 1.0f;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static boolean scaffoldOn = false;
    public static KeyMapping menuKey, tellyKey, godKey, scaffoldKey;
    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static Vec3 lastJump = Vec3.ZERO;

    public static String status() {
        return switch (mode) {
            case TELLY -> "TELLY BRIDGE ACTIVE";
            case GOD -> "GOD BRIDGE ACTIVE";
            default -> scaffoldOn ? "SCAFFOLD ACTIVE" : "IDLE";
        };
    }

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", InputConstants.KEY_U, cat));
        tellyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.telly", InputConstants.KEY_R, cat));
        godKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.god", InputConstants.KEY_G, cat));
        scaffoldKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.scaffold", InputConstants.KEY_Z, cat));
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }

    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player; if (p == null || mc.level == null) { mode = Mode.OFF; return; }
        if (mc.gui.screen() == null) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            if (tellyKey.consumeClick()) toggle(mc, Mode.TELLY);
            if (godKey.consumeClick()) toggle(mc, Mode.GOD);
            if (scaffoldKey.consumeClick()) scaffoldOn = !scaffoldOn;
        }
        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> { if (scaffoldOn && mc.gui.screen() == null) placeUnderFeet(mc, p); }
        }
    }

    static void toggle(Minecraft mc, Mode m) {
        if (mode == m) {            // stop: release keys, halt, place nothing extra
            mode = Mode.OFF; release(mc);
            Vec3 v = mc.player.getDeltaMovement();
            mc.player.setDeltaMovement(0, v.y, 0);
            return;
        }
        mode = m;
        baseYaw = Math.round(mc.player.getYRot() / 90.0f) * 90.0f;   // straighten to nearest 90
        mc.player.setYRot(baseYaw);
        lastJump = mc.player.position();
        placeUnderFeet(mc, mc.player);
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    // smooth camera: move a fraction of the way toward the target each tick
    static void look(LocalPlayer p, float yaw, float pitch, float rate) {
        p.setYRot(p.getYRot() + Mth.wrapDegrees(yaw - p.getYRot()) * rate);
        p.setXRot(p.getXRot() + (pitch - p.getXRot()) * rate);
    }

    // TELLY: jump forward, ease the camera back while airborne, ease forward on landing
    static void telly(Minecraft mc, LocalPlayer p) {
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(true);
        if (p.onGround()) {
            look(p, baseYaw, 30, 0.45f);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            mc.options.keyJump.setDown(true);
        } else {
            look(p, baseYaw + 180, 80, 0.45f);
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false); // momentum carries the jump
            mc.options.keyJump.setDown(false);
        }
        placeUnderFeet(mc, p);
    }

    // GOD: walk backward, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        mc.options.keyShift.setDown(false);
        look(p, baseYaw + 180, 78, 0.45f);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        placeUnderFeet(mc, p);
    }

    // places ONLY the single block under your feet, only when it is empty. No extras.
    static void placeUnderFeet(Minecraft mc, LocalPlayer p) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return;
        BlockPos target = p.blockPosition().below();
        if (!mc.level.getBlockState(target).canBeReplaced()) return;
        Direction[] order = { Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };
        for (Direction d : order) {
            BlockPos n = target.relative(d);
            if (!mc.level.getBlockState(n).canBeReplaced()) {
                Direction face = d.getOpposite();
                Vec3 loc = new Vec3(n.getX() + 0.5 + face.getStepX() * 0.5,
                                    n.getY() + 0.5 + face.getStepY() * 0.5,
                                    n.getZ() + 0.5 + face.getStepZ() * 0.5);
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, face, n, false));
                return;
            }
        }
    }
}
