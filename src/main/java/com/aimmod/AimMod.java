package com.aimmod;

import java.util.Random;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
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
    private static final float AIM_TOLERANCE = 12.0f;
    private static final double SEARCH_RADIUS = 20.0;

    private static final Random RANDOM = new Random();
    private static boolean enabled = false;
    private static int missDelay = 0;
    private static int groundWait = 0;
    private static boolean controlling = false;

    // выбранный командой ник (null = бить ближнего)
    private static String forcedName = null;

    // настройки
    private static double range = 3.0;
    private static int missPercent = 25;
    private static float maxTurn = 35.0f;
    private static boolean crits = true;
    private static boolean noBackHits = true;

    private static final int[] KEYS = {
        GLFW.GLFW_KEY_RIGHT_SHIFT,
        GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN,
        GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_LEFT,
        GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN,
        GLFW.GLFW_KEY_INSERT, GLFW.GLFW_KEY_END
    };
    private static final boolean[] wasDown = new boolean[KEYS.length];

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(AimMod::tick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("aim")
                .executes(ctx -> {
                    forcedName = null;
                    ctx.getSource().sendFeedback(Text.literal("Aim: бью ближнего игрока"));
                    return 1;
                })
                .then(ClientCommandManager.argument("nick", StringArgumentType.word())
                    .executes(ctx -> {
                        forcedName = StringArgumentType.getString(ctx, "nick");
                        ctx.getSource().sendFeedback(Text.literal("Aim: цель " + forcedName));
                        return 1;
                    })));
        });
    }

    private static boolean pressed(MinecraftClient client, int index) {
        boolean down = client.currentScreen == null
                && GLFW.glfwGetKey(client.getWindow().getHandle(), KEYS[index]) == GLFW.GLFW_PRESS;
        boolean fresh = down && !wasDown[index];
        wasDown[index] = down;
        return fresh;
    }

    private static void say(ClientPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text), true);
    }

    private static void release(MinecraftClient client) {
        if (controlling) {
            client.options.forwardKey.setPressed(false);
            client.options.jumpKey.setPressed(false);
            controlling = false;
        }
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        if (pressed(client, 0)) {
            enabled = !enabled;
            say(player, enabled ? "Aim: ВКЛЮЧЕН" : "Aim: ВЫКЛЮЧЕН");
        }
        if (pressed(client, 1)) {
            range = Math.min(6.0, range + 0.5);
            say(player, "Дальность: " + range);
        }
        if (pressed(client, 2)) {
            range = Math.max(1.0, range - 0.5);
            say(player, "Дальность: " + range);
        }
        if (pressed(client, 3)) {
            missPercent = Math.min(100, missPercent + 5);
            say(player, "Шанс промаха: " + missPercent + "%");
        }
        if (pressed(client, 4)) {
            missPercent = Math.max(0, missPercent - 5);
            say(player, "Шанс промаха: " + missPercent + "%");
        }
        if (pressed(client, 5)) {
            maxTurn = Math.min(90.0f, maxTurn + 5.0f);
            say(player, "Скорость наводки: " + (int) maxTurn);
        }
        if (pressed(client, 6)) {
            maxTurn = Math.max(5.0f, maxTurn - 5.0f);
            say(player, "Скорость наводки: " + (int) maxTurn);
        }
        if (pressed(client, 7)) {
            crits = !crits;
            say(player, "Криты: " + (crits ? "ВКЛ" : "ВЫКЛ"));
        }
        if (pressed(client, 8)) {
            noBackHits = !noBackHits;
            say(player, "Не бить со спины: " + (noBackHits ? "ВКЛ" : "ВЫКЛ"));
        }

        if (!enabled || client.currentScreen != null || !player.isAlive()) {
            release(client);
            return;
        }

        PlayerEntity target = findTarget(client, player);
        if (target == null) {
            release(client);
            return;
        }

        // наводка (работает всегда, в том числе со спины)
        Vec3d eyes = player.getEyePos();
        Vec3d aim = new Vec3d(target.getX(), target.getY() + target.getHeight() / 2.0, target.getZ());
        double dx = aim.x - eyes.x;
        double dy = aim.y - eyes.y;
        double dz = aim.z - eyes.z;
        float wantYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));

        float yawDiff = MathHelper.wrapDegrees(wantYaw - player.getYaw());
        float pitchDiff = wantPitch - player.getPitch();
        player.setYaw(player.getYaw() + MathHelper.clamp(yawDiff, -maxTurn, maxTurn));
        player.setPitch(MathHelper.clamp(player.getPitch() + MathHelper.clamp(pitchDiff, -maxTurn, maxTurn), -90.0f, 90.0f));

        float yawLeft = Math.abs(MathHelper.wrapDegrees(wantYaw - player.getYaw()));
        float pitchLeft = Math.abs(wantPitch - player.getPitch());
        boolean aimed = yawLeft <= AIM_TOLERANCE && pitchLeft <= AIM_TOLERANCE;

        double dist = Math.sqrt(player.squaredDistanceTo(target));
        boolean inReach = dist <= range;
        boolean cooldownReady = player.getAttackCooldownProgress(0.5f) >= 1.0f;

        // мы у цели за спиной: наводимся и идём, но не бьём
        boolean behind = noBackHits && isBehind(player, target);

        // движение: идём к цели, перепрыгиваем препятствия, прыгаем ради крита
        double stopDist = Math.min(1.8, range - 0.2);
        boolean walk = aimed && dist > stopDist;
        boolean jump = false;
        if (player.isOnGround()) {
            if (walk && player.horizontalCollision) {
                jump = true;
            }
            if (crits && inReach && cooldownReady && aimed && !behind) {
                jump = true;
            }
        }
        client.options.forwardKey.setPressed(walk);
        client.options.jumpKey.setPressed(jump);
        controlling = true;

        // удар
        if (missDelay > 0) {
            missDelay--;
            return;
        }
        if (!inReach || !aimed || !cooldownReady || behind) {
            groundWait = 0;
            return;
        }

        boolean canCrit = !player.isOnGround() && player.getVelocity().y < 0
                && !player.isTouchingWater() && !player.isClimbing();
        if (crits && !canCrit) {
            groundWait++;
            if (groundWait < 15) {
                return; // ждём, пока прыжок пойдёт вниз
            }
        }
        groundWait = 0;

        if (RANDOM.nextInt(100) < missPercent) {
            player.swingHand(Hand.MAIN_HAND);
            missDelay = 12;
        } else {
            if (crits) {
                player.setSprinting(false);
            }
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
        }
    }

    private static PlayerEntity findTarget(MinecraftClient client, ClientPlayerEntity player) {
        // выбранный командой игрок
        if (forcedName != null) {
            for (PlayerEntity other : client.world.getPlayers()) {
                if (other != player && other.isAlive()
                        && other.getName().getString().equalsIgnoreCase(forcedName)) {
                    return other;
                }
            }
            return null;
        }
        // иначе ближайший
        PlayerEntity target = null;
        double best = SEARCH_RADIUS * SEARCH_RADIUS;
        for (PlayerEntity other : client.world.getPlayers()) {
            if (other == player || !other.isAlive() || other.isSpectator()) {
                continue;
            }
            double d = player.squaredDistanceTo(other);
            if (d > best) {
                continue;
            }
            best = d;
            target = other;
        }
        return target;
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
