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
    public static final String VERSION = "v1.2";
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

    // god bridge layer state: 0 walk, 1 stand still, 2 jump, 3 in the air
    static int gPhase, gTicks; static boolean layerPlaced, layerWanted; static BlockPos pillarCell = BlockPos.ZERO;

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
        clickBank = 0; gPhase = 0; gTicks = 0; layerPlaced = false; layerWanted = false;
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

    static void turn(LocalPlayer p, float yaw, float pitch, float maxStep) {
        float dy = Mth.wrapDegrees(yaw - p.getYRot());
        float dp = pitch - p.getXRot();
        look(p, p.getYRot() + Mth.clamp(dy, -maxStep, maxStep), p.getXRot() + Mth.clamp(dp, -maxStep, maxStep));
    }

    static boolean hasBlocks(LocalPlayer p) { return p.getMainHandItem().getItem() instanceof BlockItem; }
    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    static BlockPos standingPos(LocalPlayer p, Direction d) {
        return d.getStepX() != 0 ? new BlockPos(Mth.floor(p.getX()), lineY, laneZ)
                                 : new BlockPos(laneX, lineY, Mth.floor(p.getZ()));
    }

    // ================= REAL RIGHT MOUSE BUTTON =================
    // Sends a genuine right-button press + release into the game's own mouse input (the same path your
    // physical mouse uses), so the game places the block and swings the arm, and CPS/keystroke displays see it.
    // Looked up at runtime so the 26.3 names cannot break the build.
    static boolean rmbClick(Minecraft mc) {
        try {   // 1) real mouse-button events
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Class<?> cbI = Class.forName("org.lwjgl.glfw.GLFWMouseButtonCallbackI");
            java.lang.reflect.Method set = glfw.getMethod("glfwSetMouseButtonCallback", long.class, cbI);
            long win = mc.getWindow().handle();
            Object prev = set.invoke(null, win, (Object) null);
            if (prev != null) {
                set.invoke(null, win, prev);
                java.lang.reflect.Method inv = cbI.getMethod("invoke", long.class, int.class, int.class, int.class);
                inv.invoke(prev, win, 1, 1, 0);     // right button, press
                inv.invoke(prev, win, 1, 0, 0);     // right button, release
                return true;
            }
        } catch (Throwable ignored) { }
        try {   // 2) the game's own click counter for the use key
            Object key = null;
            for (java.lang.reflect.Field f : KeyMapping.class.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                if (!f.getType().getSimpleName().equals("Key")) continue;
                if (f.getName().toLowerCase().contains("default")) continue;
                f.setAccessible(true);
                key = f.get(mc.options.keyUse);
                break;
            }
            if (key != null) {
                for (java.lang.reflect.Method m : KeyMapping.class.getDeclaredMethods()) {
                    if (m.getName().equals("click") && java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1) {
                        m.setAccessible(true);
                        m.invoke(null, key);
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    // up to ~35 right clicks a second
    static void spamClicks(Minecraft mc) {
        clickBank = Math.min(clickBank + CPS / 20.0, 2.0);
        int n = (int) clickBank;
        if (n <= 0) return;
        clickBank -= n;
        boolean ok = false;
        for (int i = 0; i < n; i++) ok = rmbClick(mc) || ok;
        if (!ok) mc.options.keyUse.setDown(true);        // last fallback: hold RMB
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
            boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - baseYaw)) < 4;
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
    // walk backward along the line, aim at the edge and right-click.
    // every 6 blocks: stand still, jump straight up, right-click a block under your feet = next layer, carry on one higher.
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keyUp.setDown(false);
        mc.options.keyUse.setDown(false);
        boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - (baseYaw + 180))) < 4;
        Vec3 v = p.getDeltaMovement();
        double hspeed = Math.hypot(v.x, v.z);

        switch (gPhase) {
            case 0 -> {                                                   // walking
                mc.options.keyDown.setDown(lined); mc.options.keyJump.setDown(false);
                if (lined && p.onGround() && p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY) gPhase = 1;
            }
            case 1 -> {                                                   // let go of S, wait until standing still
                mc.options.keyDown.setDown(false); mc.options.keyJump.setDown(false);
                if (p.onGround() && hspeed < 0.03) gPhase = 2;
            }
            case 2 -> {                                                   // jump straight up
                mc.options.keyDown.setDown(false); mc.options.keyJump.setDown(true);
                pillarCell = standingPos(p, d);
                layerWanted = !open(mc, pillarCell) && open(mc, pillarCell.above());
                layerPlaced = false;
                gPhase = 3; gTicks = 0;
            }
            default -> {                                                  // in the air
                mc.options.keyDown.setDown(false); mc.options.keyJump.setDown(false);
                gTicks++;
                if (gTicks > 4 && p.onGround()) {
                    gPhase = 0; lastJump = p.position();
                    if (layerPlaced) { /* now one layer higher */ }
                }
            }
        }

        if (gPhase == 3 && layerWanted && !layerPlaced) {
            if (!open(mc, pillarCell.above())) { layerPlaced = true; lineY++; }   // block went down: next layer
            else { pillarAim(mc, p, d); return; }
        }
        bridge(mc, p, d, 90);
    }

    // aim at the TOP face of the block under your feet and right-click it, once you are high enough
    static void pillarAim(Minecraft mc, LocalPlayer p, Direction d) {
        if (!hasBlocks(p)) return;
        Vec3 sc = Vec3.atCenterOf(pillarCell);
        Vec3 eye = p.getEyePosition();
        double top = sc.y + 0.5;
        double along = (sc.x - eye.x) * -d.getStepX() + (sc.z - eye.z) * -d.getStepZ();
        float wantPitch = (float) Mth.clamp(Math.toDegrees(Math.atan2(-(top - eye.y), Math.max(along, 0.02))), 20.0, 89.5);
        turn(p, baseYaw + 180, wantPitch, 90);
        if (p.getY() < lineY + 2.0 - 0.01) return;                 // not high enough to place under your feet yet
        eye = p.getEyePosition();
        double yawR = Math.toRadians(p.getYRot()), pitR = Math.toRadians(p.getXRot());
        double lx = -Math.sin(yawR) * Math.cos(pitR), ly = -Math.sin(pitR), lz = Math.cos(yawR) * Math.cos(pitR);
        if (ly > -1e-4) return;
        double t = (top - eye.y) / ly;
        if (t <= 0 || t > 4.5) return;
        double hx = eye.x + lx * t, hz = eye.z + lz * t;
        if (Math.abs(hx - sc.x) > 0.4 || Math.abs(hz - sc.z) > 0.4) return;     // crosshair not on the top face
        spamClicks(mc);
    }

    // ================= AIM + REAL RMB (side face) =================
    // Turns toward the side face of the last block of the bridge. When the crosshair, at your current angle,
    // really is on that face, it presses the right mouse button. The game does the placing.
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
            double over = (eye.x - sc.x) * d.getStepX() + (eye.z - sc.z) * d.getStepZ() - 0.5;
            double dy = (sc.y + 0.1) - eye.y;
            wantPitch = (float) Mth.clamp(Math.toDegrees(Math.atan2(-dy, Math.max(over, 0.015))), 20.0, 89.5);
        }
        turn(p, baseYaw + 180, wantPitch, maxStep);
        if (support == null || sc == null || !hasBlocks(p)) return;
        BlockPos target = support.relative(d);
        if (!open(mc, target)) return;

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
        spamClicks(mc);
    }
}
