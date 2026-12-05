package com.aimmod;

import java.util.Random;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

public class AimMod implements ClientModInitializer {
    private static final double RANGE = 3.0;
    private static final double MISS_CHANCE = 0.25;
    private static final float MAX_TURN = 35.0f;
    private static final float AIM_TOLERANCE = 12.0f;

    private static final Random RANDOM = new Random();
    private static boolean enabled = false;
    private static boolean wasDown = false;
    private static int missDelay = 0;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(AimMod::tick);
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        boolean down = client.currentScreen == null
                && GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
        if (down && !wasDown) {
            enabled = !enabled;
            player.sendMessage(Text.literal(enabled ? "Aim: ВКЛЮЧЕН" : "Aim: ВЫКЛЮЧЕН"), true);
        }
        wasDown = down;

        if (!enabled || client.currentScreen != null || !player.isAlive()) {
            return;
        }

        PlayerEntity target = null;
        double best = RANGE * RANGE;
        for (PlayerEntity other : client.world.getPlayers()) {
            if (other == player || !other.isAlive() || other.isSpectator()) {
                continue;
            }
            double dist = player.squaredDistanceTo(other);
            if (dist > best) {
                continue;
            }
            if (isBehind(player, other)) {
                continue;
            }
            best = dist;
            target = other;
        }
        if (target == null) {
            return;
        }

        Vec3d eyes = player.getEyePos();
        Vec3d aim = new Vec3d(target.getX(), target.getY() + target.getHeight() / 2.0, target.getZ());
        double dx = aim.x - eyes.x;
        double dy = aim.y - eyes.y;
        double dz = aim.z - eyes.z;
        float wantYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));

        float yawDiff = MathHelper.wrapDegrees(wantYaw - player.getYaw());
        float pitchDiff = wantPitch - player.getPitch();
        player.setYaw(player.getYaw() + MathHelper.clamp(yawDiff, -MAX_TURN, MAX_TURN));
        player.setPitch(MathHelper.clamp(player.getPitch() + MathHelper.clamp(pitchDiff, -MAX_TURN, MAX_TURN), -90.0f, 90.0f));

        float yawLeft = Math.abs(MathHelper.wrapDegrees(wantYaw - player.getYaw()));
        float pitchLeft = Math.abs(wantPitch - player.getPitch());
        if (yawLeft > AIM_TOLERANCE || pitchLeft > AIM_TOLERANCE) {
            return;
        }

        if (missDelay > 0) {
            missDelay--;
            return;
        }
        if (player.getAttackCooldownProgress(0.5f) < 1.0f) {
            return;
        }

        if (RANDOM.nextDouble() < MISS_CHANCE) {
            player.swingHand(Hand.MAIN_HAND);
            missDelay = 12;
        } else {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
        }
    }

    private static boolean isBehind(PlayerEntity me, PlayerEntity other) {
        double yaw = Math.toRadians(other.getYaw());
        double lookX = -Math.sin(yaw);
        double lookZ = Math.cos(yaw);
        double toMeX = me.getX() - other.getX();
        double toMeZ = me.getZ() - other.getZ();
        return (lookX * toMeX + lookZ * toMeZ) < 0;
    }
}
