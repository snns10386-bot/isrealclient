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
    public static final String VERSION = "v0.9";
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

        if (mode != Mode.OFF && p.getY() < lineY - 0.5) { mode = Mode.OFF; release(mc); }   // fell: shut off

        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> {}
        }
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) { mode = Mode.OFF; stopMoving(mc, p); return; }   // stop: halt, place nothing extra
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
        mc.options.keySprint.setDown(false);
    }

    static void stopMoving(Minecraft mc, LocalPlayer p) {
        release(mc);
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(0, v.y, 0);
    }

    // set rotation instantly so the crosshair is exactly where we aim
    static void look(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw); p.setXRot(pitch);
        p.yRotO = yaw; p.xRotO = pitch;
    }

    // straight line: keep forward speed, remove sideways drift, ease back to the middle of the lane
    static void hold(LocalPlayer p, Direction d) {
        Vec3 v = p.getDeltaMovement();
        double along = v.x * d.getStepX() + v.z * d.getStepZ();
        double lat = d.getStepX() != 0
            ? Mth.clamp((laneZ + 0.5 - p.getZ()) * 0.3, -0.08, 0.08)
            : Mth.clamp((laneX + 0.5 - p.getX()) * 0.3, -0.08, 0.08);
        double vx = d.getStepX() * along + (d.getStepX() == 0 ? lat : 0);
        double vz = d.getStepZ() * along + (d.getStepZ() == 0 ? lat : 0);
        p.setDeltaMovement(vx, v.y, vz);
    }

    static boolean hasBlocks(LocalPlayer p) { return p.getMainHandItem().getItem() instanceof BlockItem; }
    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    // the cell of the bridge line that your centre is over
    static BlockPos standingPos(LocalPlayer p, Direction d) {
        return d.getStepX() != 0 ? new BlockPos(Mth.floor(p.getX()), lineY, laneZ)
                                 : new BlockPos(laneX, lineY, Mth.floor(p.getZ()));
    }

    // arm swing. The swing method changed in 26.3, so it is looked up at runtime (cannot break the build).
    static void swingArm(LocalPlayer p) {
        try {
            for (java.lang.reflect.Method m : p.getClass().getMethods()) {
                if (!m.getName().equals("swing")) continue;
                Class<?>[] t = m.getParameterTypes();
                if (t.length == 1 && t[0] == InteractionHand.class) { m.invoke(p, InteractionHand.MAIN_HAND); return; }
                if (t.length == 3 && t[0] == InteractionHand.class && t[2] == boolean.class) {
                    Object anim = t[1].getField("DEFAULT").get(null);
                    m.invoke(p, InteractionHand.MAIN_HAND, anim, false);
                    return;
                }
            }
        } catch (Throwable ignored) { }
    }

    // ================= BRIDGING =================
    // TELLY: sprint-jump straight. Your body turns back to the edge, aims at the side face of the last
    // block and right-clicks it. Facing forward again whenever there is nothing to place.
    static void telly(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        hold(p, d);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        if (!hasBlocks(p)) { stopMoving(mc, p); return; }
        mc.options.keySprint.setDown(true);
        mc.options.keyJump.setDown(true);
        boolean placed = bridge(mc, p, d);
        if (placed) {
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);   // facing back, momentum carries you
        } else {
            look(p, baseYaw, p.onGround() ? 30 : 45);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
        }
    }

    // GOD: walk backward along the line, aim at the edge, right-click the face, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        hold(p, d);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        if (!hasBlocks(p)) { stopMoving(mc, p); return; }
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        if (!bridge(mc, p, d)) look(p, baseYaw + 180, 75);
    }

    // A real right-click: aim the crosshair at the SIDE FACE of the last block of the bridge, check nothing is in
    // the way, click it, swing the arm. Only the one block that continues the line, only once your centre
    // has crossed the edge. Up to ~35 clicks a second.
    static boolean bridge(Minecraft mc, LocalPlayer p, Direction d) {
        clickBank += CPS / 20.0;
        int clicks = Math.min((int) clickBank, 2); clickBank -= (int) clickBank;
        boolean any = false;
        for (int c = 0; c < clicks; c++) {
            BlockPos cell = standingPos(p, d);
            BlockPos support = null;
            for (int k = 0; k <= 4; k++) {                    // last solid block behind or under you
                BlockPos s = cell.relative(d.getOpposite(), k);
                if (!open(mc, s)) { support = s; break; }
            }
            if (support == null) break;
            BlockPos target = support.relative(d);            // the one block that continues the line
            if (!open(mc, target)) break;
            Vec3 eye = p.getEyePosition();
            Vec3 sc = Vec3.atCenterOf(support);
            double beyond = (eye.x - sc.x) * d.getStepX() + (eye.z - sc.z) * d.getStepZ();
            if (beyond < 0.52) break;                         // not past the edge yet: crosshair could not hit the face
            Vec3 loc = sc.add(d.getStepX() * 0.5, 0.2, d.getStepZ() * 0.5);
            double dx = loc.x - eye.x, dy = loc.y - eye.y, dz = loc.z - eye.z;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            if (Math.sqrt(horiz * horiz + dy * dy) > 4.4) break;
            boolean clear = true;                             // line of sight to the face
            for (int i = 1; i <= 8; i++) {
                double f = i / 9.0;
                if (!open(mc, BlockPos.containing(eye.x + dx * f, eye.y + dy * f, eye.z + dz * f))) { clear = false; break; }
            }
            if (!clear) break;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) Math.toDegrees(Math.atan2(-dy, horiz));
            look(p, yaw, Mth.clamp(pitch, -90f, 90f));        // crosshair sits exactly on the face
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, d, support, false));
            if (!open(mc, target)) { swingArm(p); any = true; } else break;
        }
        return any;
    }
}
