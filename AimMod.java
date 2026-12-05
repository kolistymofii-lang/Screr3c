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
    private static final double RANGE = 3.0;          // дальность удара, блоков
    private static final double MISS_CHANCE = 0.25;   // шанс промаха 25%
    private static final float MAX_TURN = 35.0f;      // макс. поворот за тик, градусов
    private static final float AIM_TOLERANCE = 12.0f; // насколько точно надо навестись перед ударом

    private static final Random RANDOM = new Random();
    private static boolean enabled = false;
    private static boolean wasDown = false;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(AimMod::tick);
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        // Правый Shift: переключатель (не работает, пока открыт чат или меню)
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

        // Ищем ближайшего игрока, у которого мы не за спиной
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

        // Плавно наводимся на центр тела цели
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

        // Бьём только когда кулдаун восстановился и мы почти навелись
        float yawLeft = Math.abs(MathHelper.wrapDegrees(wantYaw - player.getYaw()));
        float pitchLeft = Math.abs(wantPitch - player.getPitch());
        if (yawLeft > AIM_TOLERANCE || pitchLeft > AIM_TOLERANCE) {
            return;
        }
        if (player.getAttackCooldownProgress(0.5f) < 1.0f) {
            return;
        }

        if (RANDOM.nextDouble() < MISS_CHANCE) {
            // промах: просто машем рукой, урона нет
            player.swingHand(Hand.MAIN_HAND);
            player.resetLastAttackedTicks();
        } else {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
        }
    }

    /** true, если мы стоим у цели за спиной (цель смотрит в сторону от нас) */
    private static boolean isBehind(PlayerEntity me, PlayerEntity other) {
        double yaw = Math.toRadians(other.getYaw());
        double lookX = -Math.sin(yaw);
        double lookZ = Math.cos(yaw);
        double toMeX = me.getX() - other.getX();
        double toMeZ = me.getZ() - other.getZ();
        return (lookX * toMeX + lookZ * toMeZ) < 0;
    }
}
