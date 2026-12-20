package com.claudebuddy;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public class ClaudeBuddyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ClaudeBuddy.CLAUDE_BOT, ClaudeBotRenderer::new);
    }
}
