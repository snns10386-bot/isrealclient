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
    public static final String VERSION = "v0.7";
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

    // ---------------- freecam ----------------
    static void resetCam() { camOn = false; cam = null; camOwner = null; camVel = Vec3.ZERO; }

    static void startCam(Minecraft mc, LocalPlayer p) {
        if (camOn) return;
        cam = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Freecam"));
        cam.noPhysics = true;
        camOwner = p;
        camYaw = p.getYRot(); camPitch = p.getXRot();
        bodyYaw = p.getYRot(); bodyPitch = p.getXRot();
        camPos = p.position(); camVel = Vec3.ZERO;
        cam.setPos(camPos.x, camPos.y, camPos.z);
        cam.setYRot(camYaw); cam.setXRot(camPitch);
        cam.setOldPosAndRot();
        mc.setCameraEntity(cam);
        camOn = true;
    }

    static void stopCam(Minecraft mc, LocalPlayer p) {
        if (!camOn) return;
        mc.setCameraEntity(p);
        p.setYRot(cam.getYRot()); p.setXRot(cam.getXRot());     // you look where the camera was looking
        resetCam();
    }

    static boolean keyHeld(int key) { return InputConstants.isKeyDown(key); }

    // START of every tick, before the game sends your rotation to the server.
    // The mouse may have turned the camera OR your body. Everything goes to the camera, the body is put back.
    static void startTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { if (camOn) resetCam(); return; }
        if (!camOn) return;
        if (cam == null || camOwner != p || cam.level() != mc.level) { resetCam(); return; }

        float pdy = Mth.wrapDegrees(p.getYRot() - bodyYaw);
        float pdp = p.getXRot() - bodyPitch;
        if (pdy != 0 || pdp != 0) {
            float newPitch = Mth.clamp(cam.getXRot() + pdp, -90f, 90f);
            cam.xRotO += newPitch - cam.getXRot();
            cam.yRotO += pdy;
            cam.setYRot(cam.getYRot() + pdy);
            cam.setXRot(newPitch);
        }
        camYaw = cam.getYRot(); camPitch = cam.getXRot();
        p.setYRot(bodyYaw); p.setXRot(bodyPitch);

        release(mc);                                  // body stays completely still
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(0, v.y, 0);
    }

    static void moveCam(boolean allowKeys) {
        double f = 0, s = 0, y = 0;
        if (allowKeys) {
            if (keyHeld(InputConstants.KEY_W)) f += 1;
            if (keyHeld(InputConstants.KEY_S)) f -= 1;
            if (keyHeld(InputConstants.KEY_D)) s += 1;
            if (keyHeld(InputConstants.KEY_A)) s -= 1;
            if (keyHeld(InputConstants.KEY_SPACE)) y += 1;
            if (keyHeld(InputConstants.KEY_LSHIFT)) y -= 1;
        }
        double r = Math.toRadians(camYaw), speed = 0.6;
        double fx = -Math.sin(r), fz = Math.cos(r), rx = -Math.cos(r), rz = -Math.sin(r);
        Vec3 target = new Vec3((fx * f + rx * s) * speed, y * speed, (fz * f + rz * s) * speed);
        camVel = camVel.add(target.subtract(camVel).scale(0.4));     // eases in and out
        camPos = camPos.add(camVel);
    }

    // ---------------- main tick ----------------
    static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { mode = Mode.OFF; resetCam(); return; }

        boolean noScreen = mc.gui.screen() == null;
        if (noScreen) {
            if (menuKey.consumeClick()) mc.setScreenAndShow(new ModMenuScreen());
            if (tellyKey.consumeClick()) toggle(mc, p, Mode.TELLY);
            if (godKey.consumeClick()) toggle(mc, p, Mode.GOD);
            if (freecamKey.consumeClick() && mode == Mode.OFF) {      // no freecam while bridging
                if (camOn) stopCam(mc, p); else startCam(mc, p);
            }
        }

        if (mode != Mode.OFF && p.getY() < lineY - 1.5) { mode = Mode.OFF; release(mc); }   // fell: shut off

        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> {}
        }

        if (camOn) {
            moveCam(noScreen);
            cam.setOldPosAndRot();
            cam.setPos(camPos.x, camPos.y, camPos.z);
            camYaw = cam.getYRot(); camPitch = cam.getXRot();
            bodyYaw = p.getYRot(); bodyPitch = p.getXRot();
        }
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) { mode = Mode.OFF; stopMoving(mc, p); return; }   // stop: halt, place nothing extra
        if (camOn) stopCam(mc, p);
        mode = m;
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;               // snap to the nearest 90
        p.setYRot(baseYaw); p.setXRot(30);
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

    // the block you are over, in your lane
    static BlockPos standingPos(LocalPlayer p, Direction d) {
        return d.getStepX() != 0 ? new BlockPos(Mth.floor(p.getX()), lineY, laneZ)
                                 : new BlockPos(laneX, lineY, Mth.floor(p.getZ()));
    }

    // TELLY: needs a block ahead to take off. In the air, turns back, clicks at 35 CPS, lands on a block.
    static void telly(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        hold(p, d);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        if (!hasBlocks(p)) { stopMoving(mc, p); return; }
        mc.options.keySprint.setDown(true);

        if (p.onGround()) {
            BlockPos ahead = standingPos(p, d).relative(d);
            if (open(mc, ahead)) {                         // no floor ahead: stand still, turn, place it first
                release(mc);
                Vec3 v = p.getDeltaMovement();
                p.setDeltaMovement(0, v.y, 0);
                place(mc, p, d, 2);
                return;
            }
            p.setYRot(baseYaw); p.setXRot(30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            mc.options.keyJump.setDown(true);
        } else {
            mc.options.keyJump.setDown(true);
            boolean placed = place(mc, p, d, 4);           // turns back and clicks the landing blocks
            if (placed) {
                mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
            } else {
                p.setYRot(baseYaw); p.setXRot(40);
                mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
            }
        }
    }

    // GOD: walk backward in a straight line, click the next block, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        hold(p, d);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        if (!hasBlocks(p)) { stopMoving(mc, p); return; }
        p.setYRot(baseYaw + 180);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        place(mc, p, d, 1);
        // failsafe: if the next block is STILL missing and you are near the edge, stop before the edge
        if (p.onGround() && open(mc, standingPos(p, d).relative(d)) && along(p, d) > 0.75) stopMoving(mc, p);
    }

    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    static double along(LocalPlayer p, Direction d) {
        double fx = p.getX() - Math.floor(p.getX()), fz = p.getZ() - Math.floor(p.getZ());
        if (d.getStepX() != 0) return d.getStepX() > 0 ? fx : 1 - fx;
        return d.getStepZ() > 0 ? fz : 1 - fz;
    }

    // turn toward the block's side face and right-click it, up to ~35 times a second
    static boolean place(Minecraft mc, LocalPlayer p, Direction d, int reach) {
        if (!hasBlocks(p)) return false;
        clickBank += CPS / 20.0;
        int clicks = Math.min((int) clickBank, 3); clickBank -= (int) clickBank;
        if (clicks <= 0) return false;
        BlockPos standing = standingPos(p, d);
        boolean any = false;
        for (int c = 0; c < clicks; c++) {
            BlockPos support = null;
            for (int k = 0; k <= reach; k++) {
                BlockPos pos = standing.relative(d, k);
                BlockPos sup = pos.relative(d.getOpposite());
                if (open(mc, pos) && !open(mc, sup)) { support = sup; break; }
            }
            if (support == null) break;
            Vec3 loc = Vec3.atCenterOf(support).add(d.getStepX() * 0.5, 0.25, d.getStepZ() * 0.5);
            aim(p, loc, d);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, d, support, false));
            any = true;
        }
        return any;
    }

    // yaw straight back along the bridge, pitch aimed at the block face
    static void aim(LocalPlayer p, Vec3 loc, Direction d) {
        Vec3 eye = p.getEyePosition();
        double dy = loc.y - eye.y;
        double horiz = Math.max(0.3, Math.abs((loc.x - eye.x) * d.getStepX() + (loc.z - eye.z) * d.getStepZ()));
        float pitch = (float) Math.toDegrees(Math.atan2(-dy, horiz));
        p.setYRot(baseYaw + 180);
        p.setXRot(Mth.clamp(pitch, -90f, 90f));
    }
}
