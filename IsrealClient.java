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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public class IsrealClient implements ClientModInitializer {
    public static final String VERSION = "v2.0";
    public static float crosshairScale = 1.0f;
    public static final double CPS = 35.0;
    public static final double LAYER_EVERY = 6.0;           // god bridge: rise one layer every 6 blocks
    public static final int TELLY_UP_HOPS = 1;              // telly: climb on this many hops in a row...
    public static final int TELLY_FLAT_HOPS = 0;            // ...then stay level for this many, repeat (0 = climb every hop)
    public static final int CLIMB_W_TICKS = 1;              // climbing hop: hold W this many ticks after take-off (short hop, no sprint)
    public static final int FLAT_W_TICKS = 5;               // flat hop: fly forward this many ticks (sprinting)
    public static KeyMapping menuKey, tellyKey, godKey;

    // unused leftovers so the old mixin files still compile; they never trigger
    public static boolean freeLook = false;
    public static float camYaw, camPitch;

    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static int lineY, laneX, laneZ; static double clickBank;
    static float yawStep = 90, pitchStep = 35;              // how fast the view turns per tick

    // layer rising state (shared)
    static boolean riseWanted, wasGround = true;
    static int hops, airTicks, tellyHop;
    static Vec3 lastLayer = Vec3.ZERO;
    static BlockPos stepCell = null, takeoffCell = BlockPos.ZERO;

    // right-click diagnostics (shown in the U menu status line)
    static long clicksSent = 0; static String route = "-";

    public static String status() {
        String s = switch (mode) { case TELLY -> "TELLY"; case GOD -> "GOD"; default -> "IDLE"; };
        return VERSION + " | " + s + " | RMB " + clicksSent + " " + route;
    }

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", InputConstants.KEY_U, cat));
        tellyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.telly", InputConstants.KEY_R, cat));
        godKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.god", InputConstants.KEY_G, cat));
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }

    static boolean climbThisHop() {
        int cycle = Math.max(1, TELLY_UP_HOPS + TELLY_FLAT_HOPS);
        return (tellyHop % cycle) < TELLY_UP_HOPS;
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
        if (mode == Mode.OFF) return;

        mc.options.keyAttack.setDown(false);                    // never break blocks while bridging
        while (mc.options.keyAttack.consumeClick()) { }

        Direction d = Direction.fromYRot(baseYaw);
        boolean onG = p.onGround();
        if (onG) {                                              // always know which layer you are really on
            int ly = Mth.floor(p.getY() - 1.0E-3);              // the block you are standing on
            if (Math.abs(ly - lineY) <= 2) lineY = ly;
        }
        if (stepCell != null && !open(mc, stepCell)) {          // the step block is down
            riseWanted = false; hops = 0; lastLayer = p.position(); stepCell = null;
        }
        if (wasGround && !onG) {                                // took off
            hops++;
            takeoffCell = standingPos(p, d);
            if (mode == Mode.TELLY) { riseWanted = climbThisHop(); tellyHop++; }
        }
        if (!wasGround && onG && riseWanted) {                  // landed without rising: try again
            riseWanted = false; stepCell = null; hops = 0;
            lastLayer = p.position().add(-d.getStepX() * 3.0, 0, -d.getStepZ() * 3.0);
        }
        wasGround = onG;

        if (mode == Mode.TELLY) telly(mc, p, d); else god(mc, p, d);
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) { mode = Mode.OFF; release(mc); return; }          // stop: just let go of the keys
        mode = m;
        if (m == Mode.TELLY) { yawStep = 90; pitchStep = 35; }            // telly turns over about two ticks
        else { yawStep = 60; pitchStep = 30; }                            // god bridge: gentle, yaw never changes after setup
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;               // snap to the nearest 90
        look(p, baseYaw, 30);
        lineY = p.blockPosition().below().getY();
        laneX = p.blockPosition().getX(); laneZ = p.blockPosition().getZ();
        lastLayer = p.position(); clickBank = 0;
        riseWanted = false; hops = 0; airTicks = 0; tellyHop = 0; stepCell = null; wasGround = p.onGround();
        takeoffCell = standingPos(p, Direction.fromYRot(baseYaw));
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false); mc.options.keyUse.setDown(false);
        mc.options.keyAttack.setDown(false);
    }

    static void look(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw); p.setXRot(pitch);
        p.yRotO = yaw; p.xRotO = pitch;
    }

    // turn toward an angle at a limited speed per tick
    static void aimTo(LocalPlayer p, float yaw, float pitch) {
        float dy = Mth.wrapDegrees(yaw - p.getYRot());
        float dp = pitch - p.getXRot();
        look(p, p.getYRot() + Mth.clamp(dy, -yawStep, yawStep), p.getXRot() + Mth.clamp(dp, -pitchStep, pitchStep));
    }

    static boolean hasBlocks(LocalPlayer p) { return p.getMainHandItem().getItem() instanceof BlockItem; }
    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    // the cell of the bridge line that your centre is over
    static BlockPos standingPos(LocalPlayer p, Direction d) {
        return d.getStepX() != 0 ? new BlockPos(Mth.floor(p.getX()), lineY, laneZ)
                                 : new BlockPos(laneX, lineY, Mth.floor(p.getZ()));
    }

    // ================= RIGHT CLICK (right button ONLY) =================
    static boolean rmbClick(Minecraft mc) {
        try {
            Object key = null;
            for (Field f : KeyMapping.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (!f.getType().getSimpleName().equals("Key")) continue;
                if (f.getName().toLowerCase().contains("default")) continue;
                f.setAccessible(true); key = f.get(mc.options.keyUse); break;
            }
            if (key != null) {
                for (Method m : KeyMapping.class.getDeclaredMethods()) {
                    if (m.getName().equals("click") && Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1) {
                        m.setAccessible(true); m.invoke(null, key); route = "KM"; return true;
                    }
                }
            }
        } catch (Throwable ignored) { }
        try {
            long win = mc.getWindow().handle();
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            Class<?> cbI = Class.forName("org.lwjgl.glfw.GLFWMouseButtonCallbackI");
            Method set = glfw.getMethod("glfwSetMouseButtonCallback", long.class, cbI);
            Object prev = set.invoke(null, win, (Object) null);
            if (prev != null) {
                set.invoke(null, win, prev);
                Method inv = cbI.getMethod("invoke", long.class, int.class, int.class, int.class);
                inv.invoke(prev, win, 1, 1, 0); inv.invoke(prev, win, 1, 0, 0);     // button 1 = RIGHT
                route = "GL"; return true;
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
        for (int i = 0; i < n; i++) if (rmbClick(mc)) { clicksSent++; ok = true; }
        if (!ok) { mc.options.keyUse.setDown(true); route = "HOLD"; }
    }

    // ================= TELLY =================
    // CLIMBING hop (default, every hop): short hop, no sprint. Hold W for CLIMB_W_TICKS, turn back, fill the gap
    //   under you with side clicks, then click a STEP onto the top of that block while you are still above it,
    //   turn forward and land on the step = one block higher. Repeat.
    // FLAT hop: sprint forward FLAT_W_TICKS, turn back, fill the gap to under you, turn forward before landing.
    static void telly(Minecraft mc, LocalPlayer p, Direction d) {
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false); mc.options.keyUse.setDown(false);

        if (p.onGround()) {
            airTicks = 0;
            boolean willClimb = climbThisHop();
            if (willClimb) { mc.options.keySprint.setDown(false); p.setSprinting(false); }   // short hop: no sprint boost
            else mc.options.keySprint.setDown(true);
            aimTo(p, baseYaw, 30);
            boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - baseYaw)) < 20;
            mc.options.keyUp.setDown(lined); mc.options.keyDown.setDown(false);
            mc.options.keyJump.setDown(lined);
            return;
        }
        airTicks++;
        boolean climb = riseWanted;
        mc.options.keyJump.setDown(false);
        if (climb) { mc.options.keySprint.setDown(false); p.setSprinting(false); }
        else mc.options.keySprint.setDown(true);

        int wTicks = climb ? CLIMB_W_TICKS : FLAT_W_TICKS;
        if (airTicks <= wTicks) {                               // out phase: face forward, keep W
            aimTo(p, baseYaw, 30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            return;
        }
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);        // back phase: coast
        boolean gap = open(mc, standingPos(p, d));
        boolean descending = p.getDeltaMovement().y < -0.1;
        if (gap) { bridge(mc, p, d); return; }                  // fill the gap to under you first
        if (climb && riseWanted && tryStep(mc, p, d, 0.0, true)) return;           // then the step on top
        if (descending) aimTo(p, baseYaw, 30);                  // everything is down: face forward before landing
        else aimTo(p, baseYaw + 180, 75);                       // otherwise stay turned back until it is time
    }

    // ================= GOD BRIDGE =================
    // walk backward (S is NEVER released), yaw stays locked straight back. Every LAYER_EVERY blocks: jump while
    // still holding S, put a step under your landing, land one layer higher and carry on.
    static void god(Minecraft mc, LocalPlayer p, Direction d) {
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false); mc.options.keyUp.setDown(false);
        mc.options.keyUse.setDown(false); mc.options.keySprint.setDown(false);
        boolean onG = p.onGround();
        boolean lined = Math.abs(Mth.wrapDegrees(p.getYRot() - (baseYaw + 180))) < 4;
        if (!riseWanted && p.position().distanceTo(lastLayer) >= LAYER_EVERY) riseWanted = true;

        mc.options.keyDown.setDown(lined);                      // S stays held, on the ground AND in the air
        boolean jump = onG && lined && (riseWanted || stepAhead(mc, p, d));
        mc.options.keyJump.setDown(jump);

        boolean gap = open(mc, standingPos(p, d));
        if (!onG && riseWanted && !gap && tryStep(mc, p, d, lined ? 0.0196 : 0.0, false)) return;
        bridge(mc, p, d);
    }

    // a step (one block higher) directly ahead: hop up onto it like a normal jump
    static boolean stepAhead(Minecraft mc, LocalPlayer p, Direction d) {
        if (!p.onGround()) return false;
        BlockPos ahead = p.blockPosition().relative(d);
        if (open(mc, ahead) || !open(mc, ahead.above())) return false;
        double dist = (ahead.getX() + 0.5 - p.getX()) * d.getStepX() + (ahead.getZ() + 0.5 - p.getZ()) * d.getStepZ() - 0.5;
        return dist <= 0.9;
    }

    // ================= LAYER STEP =================
    // where will you come down? (the game's own air physics, plus the push from a held movement key)
    static double[] predictLanding(LocalPlayer p, double standY, Direction d, double accel) {
        Vec3 m = p.getDeltaMovement();
        double x = p.getX(), y = p.getY(), z = p.getZ(), mx = m.x, my = m.y, mz = m.z;
        for (int i = 0; i < 30; i++) {
            mx += d.getStepX() * accel; mz += d.getStepZ() * accel;
            x += mx; y += my; z += mz;
            if (my < 0 && y <= standY + 1e-3) return new double[] { x, z };
            mx *= 0.91; mz *= 0.91; my = (my - 0.08) * 0.98;
        }
        return null;
    }

    // Put a block on TOP of the bridge block under you, while you are still above it, so you land one layer higher.
    // telly = true: the block under you must be a NEW one ahead of where you took off (not the block you jumped
    // from), and the landing prediction is skipped (the hop is short).
    static boolean tryStep(Minecraft mc, LocalPlayer p, Direction d, double accel, boolean telly) {
        if (!hasBlocks(p)) return false;
        if (p.getY() < lineY + 2.0 + (telly ? 0.0 : 0.02)) return false;         // too low: you would be inside the step
        BlockPos base = standingPos(p, d);                        // the bridge block under you right now
        if (open(mc, base)) return false;
        if (telly) {
            int ahead = (base.getX() - takeoffCell.getX()) * d.getStepX() + (base.getZ() - takeoffCell.getZ()) * d.getStepZ();
            if (ahead < 1) return false;                          // still over the block you jumped from
        }
        BlockPos step = base.above();
        if (!open(mc, step)) return false;
        if (!telly) {
            double[] land = predictLanding(p, lineY + 2.0, d, accel);
            if (land == null) return false;
            double off = (land[0] - (base.getX() + 0.5)) * d.getStepX() + (land[1] - (base.getZ() + 0.5)) * d.getStepZ();
            if (off > 0.7 || off < -0.7) return false;            // you would not come down on it yet
        }
        stepCell = step;

        Vec3 eye = p.getEyePosition();
        double tx = base.getX() + 0.5, ty = base.getY() + 1.0, tz = base.getZ() + 0.5;
        double e = (eye.x - tx) * d.getStepX() + (eye.z - tz) * d.getStepZ();       // your eye along the bridge, from block centre
        double a = Mth.clamp(e - 0.2, -0.4, 0.4);                                   // aim at the rear part of the top face
        double h = Math.max(e - a, 0.03);
        float pitch = (float) Mth.clamp(Math.toDegrees(Math.atan2(eye.y - ty, h)), 20.0, 89.5);
        aimTo(p, baseYaw + 180, pitch);

        AABB cell = new AABB(step.getX(), step.getY(), step.getZ(), step.getX() + 1.0, step.getY() + 1.0, step.getZ() + 1.0);
        if (p.getBoundingBox().intersects(cell)) return true;     // still inside the spot: keep aiming, wait

        eye = p.getEyePosition();
        double yawR = Math.toRadians(p.getYRot()), pitR = Math.toRadians(p.getXRot());
        double lx = -Math.sin(yawR) * Math.cos(pitR), ly = -Math.sin(pitR), lz = Math.cos(yawR) * Math.cos(pitR);
        if (ly > -1e-4) return true;
        double t = (ty - eye.y) / ly;
        if (t <= 0 || t > 4.5) return true;
        double hx = eye.x + lx * t, hz = eye.z + lz * t;
        if (Math.abs(hx - tx) > 0.42 || Math.abs(hz - tz) > 0.42) return true;     // crosshair not on the top face
        for (int i = 1; i <= 8; i++) {                                              // nothing in the way
            double f = t * i / 9.0;
            if (!open(mc, BlockPos.containing(eye.x + lx * f, eye.y + ly * f, eye.z + lz * f))) return true;
        }
        spamClicks(mc);
        return true;
    }

    // ================= SIDE-FACE BRIDGING =================
    static BlockPos sideSupport(Minecraft mc, LocalPlayer p, Direction d) {
        BlockPos cell = standingPos(p, d);
        for (int k = 0; k <= 6; k++) {                          // last solid block behind or under you
            BlockPos s = cell.relative(d.getOpposite(), k);
            if (!open(mc, s)) return s;
        }
        return null;
    }

    static void bridge(Minecraft mc, LocalPlayer p, Direction d) {
        BlockPos support = sideSupport(mc, p, d);
        Vec3 eye = p.getEyePosition();
        float wantPitch = 70;
        Vec3 sc = null;
        if (support != null) {
            sc = Vec3.atCenterOf(support);
            double over = (eye.x - sc.x) * d.getStepX() + (eye.z - sc.z) * d.getStepZ() - 0.5;
            double dy = (sc.y + 0.1) - eye.y;
            wantPitch = (float) Mth.clamp(Math.toDegrees(Math.atan2(-dy, Math.max(over, 0.015))), 20.0, 89.5);
        }
        aimTo(p, baseYaw + 180, wantPitch);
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
        if (lat > 0.45 || hy < sc.y - 0.45 || hy > sc.y + 0.45) return;            // crosshair is not on the side face
        for (int i = 1; i <= 8; i++) {                                              // nothing in the way
            double f = t * i / 9.0;
            if (!open(mc, BlockPos.containing(eye.x + lx * f, eye.y + ly * f, eye.z + lz * f))) return;
        }
        spamClicks(mc);
    }
}
