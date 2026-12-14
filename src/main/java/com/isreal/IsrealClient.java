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
    public static final double CPS = 35.0;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static KeyMapping menuKey, tellyKey, godKey, freecamKey;
    public static boolean freeLook = false;
    public static float camYaw, camPitch;
    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static int lineY; static double clickBank; static Vec3 lastJump = Vec3.ZERO;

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
        else if (mode == Mode.OFF) { p.setYRot(camYaw); p.setXRot(camPitch); }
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
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;     // straight along the nearest 90
        lineY = p.blockPosition().below().getY();              // bridge stays on this level
        lastJump = p.position();
        setFreeLook(p, true);
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    // remove any sideways motion so you travel in a perfectly straight line
    static void straighten(LocalPlayer p, Direction d) {
        Vec3 v = p.getDeltaMovement();
        double along = v.x * d.getStepX() + v.z * d.getStepZ();
        p.setDeltaMovement(d.getStepX() * along, v.y, d.getStepZ() * along);
    }

    // TELLY: ground = sprint-jump forward. Air = face back at the edge and place.
    static void telly(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        straighten(p, d);
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(true);
        mc.options.keyJump.setDown(true);
        if (p.onGround()) {
            p.setYRot(baseYaw); p.setXRot(30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
        } else {
            p.setYRot(baseYaw + 180);
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);   // momentum carries you
        }
        place(mc, p, d, 3);
    }

    // GOD: walk backward in a straight line, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        straighten(p, d);
        p.setYRot(baseYaw + 180);
        mc.options.keyShift.setDown(false);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        place(mc, p, d, 3);
    }

    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    // REAL bridging: place the next block in the line against the side face of the block behind it.
    static void place(Minecraft mc, LocalPlayer p, Direction d, int max) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return;
        clickBank += CPS / 20.0;
        int clicks = Math.min((int) clickBank, max); clickBank -= (int) clickBank;
        BlockPos standing = new BlockPos(Mth.floor(p.getX()), lineY, Mth.floor(p.getZ()));
        for (int c = 0; c < clicks; c++) {
            BlockPos support = null;
            for (int k = -1; k <= 2; k++) {              // fills gaps behind you first, then the next ones ahead
                BlockPos pos = standing.relative(d, k);
                BlockPos sup = pos.relative(d.getOpposite());
                if (open(mc, pos) && !open(mc, sup)) { support = sup; break; }
            }
            if (support == null) return;
            aim(p, support, d);
            Vec3 loc = Vec3.atCenterOf(support).add(d.getStepX() * 0.5, 0.25, d.getStepZ() * 0.5);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, d, support, false));
        }
    }

    // camera angle: yaw straight back along the bridge, pitch worked out from your eye to the edge
    static void aim(LocalPlayer p, BlockPos support, Direction d) {
        Vec3 face = Vec3.atCenterOf(support).add(d.getStepX() * 0.5, 0.25, d.getStepZ() * 0.5);
        Vec3 eye = p.getEyePosition();
        double dy = face.y - eye.y;
        double horiz = Math.max(0.35, Math.abs((face.x - eye.x) * d.getStepX() + (face.z - eye.z) * d.getStepZ()));
        float pitch = (float) Math.toDegrees(Math.atan2(-dy, horiz));
        p.setYRot(baseYaw + 180);
        p.setXRot(Mth.clamp(pitch, 55f, 85f));
    }
}
