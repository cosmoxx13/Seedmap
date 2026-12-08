package com.example.seedmap;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

public class SeedMapClient implements ClientModInitializer {
    public static final String MOD_ID = "seedmap";
    public static KeyMapping openKey; // rebind in Options > Controls > Key Binds > SeedMap
    private static int tick;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
            new KeyMapping("key.seedmap.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.consumeClick()) {
                if (mc.level != null && mc.getSingleplayerServer() != null) {
                    mc.gui.setScreen(new SeedMapScreen());
                } else if (mc.player != null) {
                    mc.player.sendOverlayMessage(
                        net.minecraft.network.chat.Component.literal(
                            "SeedMap needs a single-player world (it uses the integrated server's world generation)."));
                }
            }

            tick++;
            var server = mc.getSingleplayerServer();
            if (server != null && mc.player != null && mc.level != null) {
                if (tick % 20 == 0) {
                    ServerLevel sl = server.getLevel(mc.player.level().dimension());
                    if (sl != null) BiomeCache.prefetch(sl, mc.player.getX(), mc.player.getZ());
                }
                if (tick % 600 == 0) BiomeCache.saveAll();
            }
        });
    }
}
