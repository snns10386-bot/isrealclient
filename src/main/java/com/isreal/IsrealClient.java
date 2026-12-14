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
    public static boolean scaffoldOn = false;
    public static KeyMapping menuKey, tellyKey, godKey, scaffoldKey;
    enum Mode { OFF, TELLY, GOD, SAFETY }
    static Mode mode = Mode.OFF;
    static float baseYaw; static double clickBank; static int safetyTicks; static Vec3 lastJump = Vec3.ZERO;

    public static String status() {
        return switch (mode) {
            case TELLY -> "TELLY BRIDGE ACTIVE";
            case GOD -> "GOD BRIDGE ACTIVE";
            case SAFETY -> "STOPPING...";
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
            if (scaffoldKey.consumeClick()) {
                scaffoldOn = !scaffoldOn;
                if (scaffoldOn) { baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f; scaffold(mc, p, 3, true); }
            }
        }
        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            case SAFETY -> safety(mc, p);
            default -> { if (scaffoldOn && mc.gui.screen() == null) scaffold(mc, p, 2, false); }
        }
    }

    static void toggle(Minecraft mc, Mode m) {
        if (mode == m) { mode = Mode.SAFETY; safetyTicks = 15; release(mc); return; }
        mode = m;
        // snap the camera to the nearest straight 90 degree direction
        baseYaw = Math.round(mc.player.getYRot() / 90.0f) * 90.0f;
        mc.player.setYRot(baseYaw);
        mc.player.setXRot(80);
        lastJump = mc.player.position();
        // scaffold IMMEDIATELY, before anything starts moving
        scaffold(mc, mc.player, 3, true);
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    static void telly(Minecraft mc, LocalPlayer p) {
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(true);
        if (p.onGround()) {
            p.setYRot(baseYaw); p.setXRot(30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            mc.options.keyJump.setDown(true);
        } else {
            p.setYRot(baseYaw + 180); p.setXRot(80);
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(true);
            mc.options.keyJump.setDown(false);
        }
        scaffold(mc, p, 2, false);
    }

    static void god(Minecraft mc, LocalPlayer p) {
        mc.options.keyShift.setDown(false);
        p.setYRot(baseYaw + 180); p.setXRot(78);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        scaffold(mc, p, 2, false);
    }

    static void safety(Minecraft mc, LocalPlayer p) {
        release(mc);
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(0, v.y, 0);
        p.setXRot(80);
        scaffold(mc, p, 2, true);
        if (--safetyTicks <= 0) mode = Mode.OFF;
    }

    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    static BlockHitResult hitFor(Minecraft mc, BlockPos target) {
        if (!open(mc, target)) return null;
        Direction[] order = { Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP };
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

    // SCAFFOLD: block under you, then the block ahead of you (the way you are heading).
    // immediate = true skips the click-rate limit so it fires right now.
    static void scaffold(Minecraft mc, LocalPlayer p, int maxPlace, boolean immediate) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return;
        int clicks;
        if (immediate) clicks = maxPlace;
        else {
            clickBank += CPS / 20.0;
            clicks = Math.min((int) clickBank, maxPlace); clickBank -= (int) clickBank;
        }
        if (clicks <= 0) return;

        Vec3 v = p.getDeltaMovement();
        BlockPos feet = p.blockPosition().below();
        Direction ahead = Direction.fromYRot(baseYaw);
        BlockPos[] targets = {
            feet,
            feet.relative(ahead),
            BlockPos.containing(p.getX() + v.x * 3, p.getY() - 1, p.getZ() + v.z * 3),
            feet.below()
        };
        int placed = 0;
        for (BlockPos t : targets) {
            if (placed >= clicks) break;
            BlockHitResult hit = hitFor(mc, t);
            if (hit != null) { mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit); placed++; }
        }
    }
}
