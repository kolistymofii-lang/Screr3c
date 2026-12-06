package com.aimmod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class AutoTotem {
    private static boolean enabled = true;
    private static boolean wasDown = false;
    private static int wait = 0;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(AutoTotem::tick);
    }

    private static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null) {
            return;
        }

        // Правый Ctrl: вкл/выкл автототем
        boolean down = client.currentScreen == null
                && GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS;
        if (down && !wasDown) {
            enabled = !enabled;
            player.sendMessage(Text.literal(enabled ? "АвтоТотем: ВКЛ" : "АвтоТотем: ВЫКЛ"), true);
        }
        wasDown = down;

        if (!enabled || !player.isAlive()) {
            return;
        }
        if (client.currentScreen != null && !(client.currentScreen instanceof ChatScreen)) {
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        if (player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
            return;
        }

        // ищем тотем в инвентаре и меняем его с левой рукой
        var slots = player.playerScreenHandler.slots;
        for (int i = 9; i <= 44; i++) {
            if (slots.get(i).getStack().isOf(Items.TOTEM_OF_UNDYING)) {
                client.interactionManager.clickSlot(
                        player.playerScreenHandler.syncId, i, 40, SlotActionType.SWAP, player);
                wait = 2;
                return;
            }
        }
    }
}
