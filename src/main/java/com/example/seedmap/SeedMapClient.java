package com.example.seedmap;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public class SeedMapClient implements ClientModInitializer {
    public static final String MOD_ID = "seedmap";
    public static KeyMapping openKey; // rebind in Options > Controls > Key Binds > SeedMap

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
        });
    }
}
