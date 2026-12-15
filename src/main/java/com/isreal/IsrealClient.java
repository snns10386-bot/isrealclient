package com.isreal;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public class IsrealClient implements ClientModInitializer {
    public static final String VERSION = "v0.8";
    public static float crosshairScale = 1.0f;
    public static final double CPS = 35.0;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static KeyMapping menuKey, tellyKey, godKey, freecamKey;

    // kept only so the older mixin files still compile; they never trigger now
    public static boolean freeLook = false;
    public static float camYaw, camPitch;

    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static int lineY, laneX, laneZ; static double clickBank; static Vec3 lastJump = Vec3.ZERO;

    // freecam
    static RemotePlayer cam;
    static LocalPlayer camOwner;
    static boolean camOn;
    static Vec3 camPos = Vec3.ZERO, camVel = Vec3.ZERO;
    static float bodyYaw, bodyPitch;    // your body's rotation, frozen while freecam is on

    public static String status() {
        String s = switch (mode) { case TELLY -> "TELLY ACTIVE"; case GOD -> "GOD BRIDGE ACTIVE"; default -> "IDLE"; };
        if (camOn) s += " + FREECAM";
        return VERSION + " | " + s;
    }

    @Override public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("isrealclient", "main"));
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.menu", InputConstants.KEY_U, cat));
        tellyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.telly", InputConstants.KEY_R, cat));
        godKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.god", InputConstants.KEY_G, cat));
        freecamKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.isreal.freecam", InputConstants.KEY_H, cat));
        ClientTickEvents.START_CLIENT_TICK.register(IsrealClient::startTick);
        ClientTickEvents.END_CLIENT_TICK.register(IsrealClient::tick);
    }

    // ================= FREECAM (only while no bridge is running) =================
    static void resetCam() { camOn = false; cam = null; camOwner = null; camVel = Vec3.ZERO; }

    static void startCam(Minecraft mc, LocalPlayer p) {
        if (camOn) return;
        cam = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Freecam"));
        cam.noPhysics = true;
        camOwner = p;
        bodyYaw = p.getYRot(); bodyPitch = p.getXRot();
        camPos = p.position(); camVel = Vec3.ZERO;
        cam.setPos(camPos.x, camPos.y, camPos.z);
        cam.setYRot(bodyYaw); cam.setXRot(bodyPitch);
        cam.setOldPosAndRot();
        mc.setCameraEntity(cam);
        camOn = true;
    }

    static void stopCam(Minecraft mc, LocalPlayer p) {
        if (!camOn) return;
        mc.setCameraEntity(p);
        look(p, cam.getYRot(), cam.getXRot());          // you look where the camera was looking
        resetCam();
    }

    static boolean keyHeld(int key) { return InputConstants.isKeyDown(key); }

    // START of every tick: before the game reads input or sends your rotation to the server.
    // The mouse turned your BODY since last tick. That turn is handed to the camera and the body is put back.
    // The camera then animates from where it was to where it is now, so it glides instead of stepping.
    static void startTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { if (camOn) resetCam(); return; }
        if (!camOn) return;
        if (cam == null || camOwner != p || cam.level() != mc.level) { resetCam(); return; }

        float pdy = Mth.wrapDegrees(p.getYRot() - bodyYaw);
        float pdp = p.getXRot() - bodyPitch;
        p.setYRot(bodyYaw); p.setXRot(bodyPitch); p.yRotO = bodyYaw; p.xRotO = bodyPitch;

        release(mc);                                    // body stays completely still
        mc.options.keyUse.setDown(false); mc.options.keyAttack.setDown(false);
        while (mc.options.keyUse.consumeClick()) { }
        while (mc.options.keyAttack.consumeClick()) { }
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(0, v.y, 0);

        float yaw = cam.getYRot() + pdy;
        float pitch = Mth.clamp(cam.getXRot() + pdp, -90f, 90f);
        moveCam(yaw, mc.gui.screen() == null);
        cam.setOldPosAndRot();                          // old = where it was, new = where it is now
        cam.setPos(camPos.x, camPos.y, camPos.z);
        cam.setYRot(yaw); cam.setXRot(pitch);
    }

    static void moveCam(float yaw, boolean allowKeys) {
        double f = 0, s = 0, y = 0;
        if (allowKeys) {
            if (keyHeld(InputConstants.KEY_W)) f += 1;
            if (keyHeld(InputConstants.KEY_S)) f -= 1;
            if (keyHeld(InputConstants.KEY_D)) s += 1;
            if (keyHeld(InputConstants.KEY_A)) s -= 1;
            if (keyHeld(InputConstants.KEY_SPACE)) y += 1;
            if (keyHeld(InputConstants.KEY_LSHIFT)) y -= 1;
        }
        double r = Math.toRadians(yaw), speed = 0.6;
        double fx = -Math.sin(r), fz = Math.cos(r), rx = -Math.cos(r), rz = -Math.sin(r);
        Vec3 target = new Vec3((fx * f + rx * s) * speed, y * speed, (fz * f + rz * s) * speed);
        camVel = camVel.add(target.subtract(camVel).scale(0.4));     // eases in and out
        camPos = camPos.add(camVel);
    }

    // ================= MAIN TICK =================
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { mode = Mode.OFF; resetCam(); return; }

        if (mc.gui.screen() == null) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            if (tellyKey.consumeClick()) toggle(mc, p, Mode.TELLY);
            if (godKey.consumeClick()) toggle(mc, p, Mode.GOD);
            if (freecamKey.consumeClick() && mode == Mode.OFF) {      // no freecam while bridging
                if (camOn) stopCam(mc, p); else startCam(mc, p);
            }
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
        if (camOn) stopCam(mc, p);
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

    // set rotation instantly (no interpolation), so the crosshair is exactly where we aim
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

    // ================= BRIDGING =================
    // TELLY: sprint-jump straight. In the air your body turns back to the edge, looks at the side face
    // of the last block and right-clicks it. Facing forward again when there is nothing to place.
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

    // GOD: walk backward along the line, look at the edge, right-click the face, jump every 6 blocks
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

    // The real thing: the next block after the LAST block of the bridge, placed against that block's side face.
    // Only when your eye is past that face (like a real player at the edge). Never ahead of you, never on top.
    static boolean bridge(Minecraft mc, LocalPlayer p, Direction d) {
        clickBank += CPS / 20.0;                              // about 35 clicks per second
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
            if (!open(mc, support.relative(d))) break;        // the spot after it is already filled
            Vec3 eye = p.getEyePosition();
            Vec3 sc = Vec3.atCenterOf(support);
            double beyond = (eye.x - sc.x) * d.getStepX() + (eye.z - sc.z) * d.getStepZ();
            if (beyond < 0.52) break;                         // eye is not past the edge yet: crosshair could not hit the side face
            Vec3 loc = sc.add(d.getStepX() * 0.5, 0.2, d.getStepZ() * 0.5);
            double dx = loc.x - eye.x, dy = loc.y - eye.y, dz = loc.z - eye.z;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            if (Math.sqrt(horiz * horiz + dy * dy) > 4.4) break;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) Math.toDegrees(Math.atan2(-dy, horiz));
            look(p, yaw, Mth.clamp(pitch, -90f, 90f));        // crosshair sits exactly on the face
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, d, support, false));
            any = true;
        }
        return any;
    }
}
