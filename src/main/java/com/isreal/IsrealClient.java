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
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.Vec3;

public class IsrealClient implements ClientModInitializer {
    public static final String VERSION = "v1.1";
    public static float crosshairScale = 1.0f;
    public static final double CPS = 35.0;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static KeyMapping menuKey, tellyKey, godKey;

    // unused leftovers so the old mixin files still compile; they never trigger
    public static boolean freeLook = false;
    public static float camYaw, camPitch;

    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static int lineY, laneX, laneZ; static double clickBank; static Vec3 lastJump = Vec3.ZERO;

    public static String status() {
        String s = switch (mode) { case TELLY -> "TELLY ACTIVE"; case GOD -> "GOD BRIDGE ACTIVE"; default -> "IDLE"; };
        return VERSION + " | " + s;
    }

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", InputConstants.KEY_U, cat));
        tellyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.telly", InputConstants.KEY_R, cat));
        godKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.god", InputConstants.KEY_G, cat));
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }

    // ================= MAIN TICK =================
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { mode = Mode.OFF; return; }

        if (mc.gui.screen() == null) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            if (tellyKey.consumeClick()) toggle(mc, p, Mode.TELLY);
            if (godKey.consumeClick()) toggle(mc, p, Mode.GOD);
        }

        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> {}
        }
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) { mode = Mode.OFF; release(mc); return; }          // stop: just let go of the keys
        mode = m;
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;               // snap to the nearest 90
        look(p, baseYaw, 30);
        lineY = p.blockPosition().below().getY();
        laneX = p.blockPosition().getX(); laneZ = p.blockPosition().getZ();
        lastJump = p.position();
        clickBank = 0;
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false); mc.options.keyUse.setDown(false);
    }

    static void look(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw); p.setXRot(pitch);
        p.yRotO = yaw; p.xRotO = pitch;
    }

    // turn toward an angle at a limited speed (no instant snap)
    static void turn(LocalPlayer p, float yaw, float pitch, float maxStep) {
        float dy = Mth.wrapDegrees(yaw - p.getYRot());
        float dp = pitch - p.getXRot();
        look(p, p.getYRot() + Mth.clamp(dy, -maxStep, maxStep), p.getXRot() + Mth.clamp(dp, -maxStep, maxStep));
    }

    static boolean hasBlocks(LocalPlayer p) { return p.getMainHandItem().getItem() instanceof BlockItem; }
    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    // the cell of the bridge line that your centre is over
    static BlockPos standingPos(LocalPlayer p, Direction d) {
        return d.getStepX() != 0 ? new BlockPos(Mth.floor(p.getX()), lineY, laneZ)
                                 : new BlockPos(laneX, lineY, Mth.floor(p.getZ()));
    }

    // One real right-click, exactly like pressing your mouse button. The game places the block at whatever the
    // crosshair is on and swings the arm. The click function is looked up at runtime (26.3 names unchecked).
    static boolean rmbClick(Minecraft mc) {
        try {
            Object key = null;
            for (java.lang.reflect.Field f : KeyMapping.class.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                if (!f.getType().getSimpleName().equals("Key")) continue;
                if (f.getName().toLowerCase().contains("default")) continue;
                f.setAccessible(true);
                key = f.get(mc.options.keyUse);
                break;
            }
            if (key == null) return false;
            for (java.lang.reflect.Method m : KeyMapping.class.getDeclaredMethods()) {
                if (m.getName().equals("click") && java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    m.invoke(null, key);
                    return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    // ================= TELLY =================
    // ground: face forward, sprint-jump. air: turn back to the edge and click when your centre is over a gap.
    // on the way down, turn forward again (unless a block still has to go down).
    static void telly(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.options.keySprint.setDown(true);
        mc.options.keyJump.setDown(true);
        if (p.onGround()) {
            turn(p, baseYaw, 30, 90);
            boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - baseYaw)) < 4;   // only walk once facing the line
            mc.options.keyUp.setDown(lined); mc.options.keyDown.setDown(false);
            return;
        }
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);        // momentum carries you straight
        boolean overGap = open(mc, standingPos(p, d));
        boolean descending = p.getDeltaMovement().y < -0.15;
        if (descending && !overGap) turn(p, baseYaw, 40, 90);
        else bridge(mc, p, d, 90);
    }

    // ================= GOD BRIDGE =================
    // walk backward along the line, aim at the edge, right-click, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.options.keyUp.setDown(false);
        boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - (baseYaw + 180))) < 4;   // only walk once facing back
        mc.options.keyDown.setDown(lined);
        boolean jump = lined && p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        bridge(mc, p, d, 90);
    }

    // ================= AIM + REAL RMB =================
    // Turns toward the side face of the last block of the bridge. When the crosshair, at your current angle,
    // really is on that face, it presses right mouse button. The game does the placing.
    static void bridge(Minecraft mc, LocalPlayer p, Direction d, float maxStep) {
        BlockPos cell = standingPos(p, d);
        BlockPos support = null;
        for (int k = 0; k <= 4; k++) {                          // last solid block behind or under you
            BlockPos s = cell.relative(d.getOpposite(), k);
            if (!open(mc, s)) { support = s; break; }
        }
        Vec3 eye = p.getEyePosition();
        float wantPitch = 70;
        Vec3 sc = null;
        if (support != null) {
            sc = Vec3.atCenterOf(support);
            double over = (eye.x - sc.x) * d.getStepX() + (eye.z - sc.z) * d.getStepZ() - 0.5;   // how far past the face your eye is
            double dy = (sc.y + 0.1) - eye.y;
            wantPitch = (float) Mth.clamp(Math.toDegrees(Math.atan2(-dy, Math.max(over, 0.015))), 20.0, 89.5);
        }
        turn(p, baseYaw + 180, wantPitch, maxStep);
        if (support == null || sc == null || !hasBlocks(p)) return;
        BlockPos target = support.relative(d);
        if (!open(mc, target)) return;

        // where is the crosshair really pointing, right now?
        eye = p.getEyePosition();
        double yawR = Math.toRadians(p.getYRot()), pitR = Math.toRadians(p.getXRot());
        double lx = -Math.sin(yawR) * Math.cos(pitR), ly = -Math.sin(pitR), lz = Math.cos(yawR) * Math.cos(pitR);
        double plane, eyeC, dirC;
        if (d.getStepX() != 0) { plane = sc.x + d.getStepX() * 0.5; eyeC = eye.x; dirC = lx; }
        else { plane = sc.z + d.getStepZ() * 0.5; eyeC = eye.z; dirC = lz; }
        if ((eyeC - plane) * (d.getStepX() + d.getStepZ()) <= 0) return;          // eye is not on the open side of the face
        if (Math.abs(dirC) < 1e-6) return;
        double t = (plane - eyeC) / dirC;
        if (t <= 0 || t > 4.5) return;
        double hx = eye.x + lx * t, hy = eye.y + ly * t, hz = eye.z + lz * t;
        double lat = d.getStepX() != 0 ? Math.abs(hz - sc.z) : Math.abs(hx - sc.x);
        if (lat > 0.4 || hy < sc.y - 0.4 || hy > sc.y + 0.4) return;               // crosshair is not on the side face
        for (int i = 1; i <= 8; i++) {                                              // nothing in the way
            double f = t * i / 9.0;
            if (!open(mc, BlockPos.containing(eye.x + lx * f, eye.y + ly * f, eye.z + lz * f))) return;
        }

        clickBank = Math.min(clickBank + CPS / 20.0, 2.0);                          // up to ~35 clicks per second
        if (clickBank < 1.0) return;
        clickBank -= 1.0;
        if (!rmbClick(mc)) mc.options.keyUse.setDown(true);                         // fallback: hold RMB
    }
}
