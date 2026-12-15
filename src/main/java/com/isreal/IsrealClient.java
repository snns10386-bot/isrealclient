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
    public static final String VERSION = "v0.6";
    public static float crosshairScale = 1.0f;
    public static final double CPS = 35.0;
    public static final double GOD_JUMP_EVERY = 6.0;
    public static KeyMapping menuKey, tellyKey, godKey, freecamKey;

    // kept only so the older mixin files still compile; they never trigger now
    public static boolean freeLook = false;
    public static float camYaw, camPitch;

    enum Mode { OFF, TELLY, GOD }
    static Mode mode = Mode.OFF;
    static float baseYaw; static int lineY; static double clickBank; static Vec3 lastJump = Vec3.ZERO;

    // freecam
    static RemotePlayer cam;
    static LocalPlayer camOwner;
    static boolean camOn;
    static Vec3 camPos = Vec3.ZERO, camVel = Vec3.ZERO;
    static float tYaw, tPitch;          // where the mouse wants the camera to look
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

    // ---------------- camera ----------------
    static void resetCam() { camOn = false; cam = null; camOwner = null; camVel = Vec3.ZERO; }

    static void startCam(Minecraft mc, LocalPlayer p) {
        if (camOn) return;
        cam = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Freecam"));
        cam.noPhysics = true;
        camOwner = p;
        camYaw = tYaw = p.getYRot(); camPitch = tPitch = p.getXRot();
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
        p.setYRot(tYaw); p.setXRot(tPitch);          // you look where the camera was looking
        resetCam();
    }

    static boolean keyHeld(int key) { return InputConstants.isKeyDown(key); }

    // START of every tick: runs BEFORE the game sends your body's rotation to the server.
    // Takes the mouse movement for the camera and puts your body back, so it never twitches.
    static void startTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) { if (camOn) resetCam(); return; }
        if (!camOn) return;
        if (cam == null || camOwner != p || cam.level() != mc.level) { resetCam(); return; }
        if (mc.getCameraEntity() != cam) mc.setCameraEntity(cam);
        tYaw += Mth.wrapDegrees(p.getYRot() - bodyYaw);
        tPitch = Mth.clamp(tPitch + (p.getXRot() - bodyPitch), -90f, 90f);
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

        switch (mode) {
            case TELLY -> telly(mc, p);
            case GOD -> god(mc, p);
            default -> {}
        }

        if (camOn) {
            moveCam(noScreen);
            camYaw += Mth.wrapDegrees(tYaw - camYaw) * 0.7f;          // light smoothing
            camPitch += (tPitch - camPitch) * 0.7f;
            cam.setOldPosAndRot();
            cam.setPos(camPos.x, camPos.y, camPos.z);
            cam.setYRot(camYaw); cam.setXRot(camPitch);
            bodyYaw = p.getYRot(); bodyPitch = p.getXRot();
        }
    }

    static void toggle(Minecraft mc, LocalPlayer p, Mode m) {
        if (mode == m) {                       // stop: release keys, halt, place nothing extra
            mode = Mode.OFF; release(mc);
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(0, v.y, 0);
            return;
        }
        if (camOn) stopCam(mc, p);             // freecam off before bridging, normal camera
        mode = m;
        baseYaw = Math.round(p.getYRot() / 90.0f) * 90.0f;     // straight along the nearest 90
        lineY = p.blockPosition().below().getY();
        lastJump = p.position();
        p.setYRot(baseYaw);
    }

    static void release(Minecraft mc) {
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyJump.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(false);
    }

    static void straighten(LocalPlayer p, Direction d) {
        Vec3 v = p.getDeltaMovement();
        double along = v.x * d.getStepX() + v.z * d.getStepZ();
        p.setDeltaMovement(d.getStepX() * along, v.y, d.getStepZ() * along);
    }

    // TELLY: sprint-jump straight. In the air, turn back to the edge and place the landing block.
    static void telly(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        straighten(p, d);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keySprint.setDown(true);
        mc.options.keyJump.setDown(true);
        double speed = Math.hypot(p.getDeltaMovement().x, p.getDeltaMovement().z);
        int reach = Mth.clamp((int) Math.ceil(speed * 5), 1, 2);
        boolean placed = !p.onGround() && place(mc, p, d, reach, false);
        if (placed) {
            mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        } else {
            p.setYRot(baseYaw); p.setXRot(30);
            mc.options.keyUp.setDown(true); mc.options.keyDown.setDown(false);
        }
    }

    // GOD: walk backward along the line, place ONLY the next block, jump every 6 blocks
    static void god(Minecraft mc, LocalPlayer p) {
        Direction d = Direction.fromYRot(baseYaw);
        straighten(p, d);
        p.setYRot(baseYaw + 180);
        mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keyDown.setDown(true); mc.options.keyUp.setDown(false);
        boolean jump = p.position().distanceTo(lastJump) >= GOD_JUMP_EVERY && p.onGround();
        if (jump) lastJump = p.position();
        mc.options.keyJump.setDown(jump);
        place(mc, p, d, 1, true);
    }

    static boolean open(Minecraft mc, BlockPos pos) { return mc.level.getBlockState(pos).canBeReplaced(); }

    static double along(LocalPlayer p, Direction d) {
        double fx = p.getX() - Math.floor(p.getX()), fz = p.getZ() - Math.floor(p.getZ());
        if (d.getStepX() != 0) return d.getStepX() > 0 ? fx : 1 - fx;
        return d.getStepZ() > 0 ? fz : 1 - fz;
    }

    // real bridging: the next block in the line, placed against the side face of the block behind it
    static boolean place(Minecraft mc, LocalPlayer p, Direction d, int reach, boolean needEdge) {
        if (!(p.getMainHandItem().getItem() instanceof BlockItem)) return false;
        clickBank += CPS / 20.0;
        int clicks = Math.min((int) clickBank, 3); clickBank -= (int) clickBank;
        if (clicks <= 0) return false;
        if (needEdge && along(p, d) < 0.3) return false;
        BlockPos standing = new BlockPos(Mth.floor(p.getX()), lineY, Mth.floor(p.getZ()));
        boolean any = false;
        for (int c = 0; c < clicks; c++) {
            BlockPos support = null;
            for (int k = 0; k <= reach; k++) {
                BlockPos pos = standing.relative(d, k);
                BlockPos sup = pos.relative(d.getOpposite());
                if (open(mc, pos) && !open(mc, sup)) { support = sup; break; }
            }
            if (support == null) break;
            aim(p, support, d);
            Vec3 loc = Vec3.atCenterOf(support).add(d.getStepX() * 0.5, 0.25, d.getStepZ() * 0.5);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(loc, d, support, false));
            any = true;
        }
        return any;
    }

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
