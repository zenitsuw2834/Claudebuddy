package com.claudebuddy;

import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import java.util.Comparator;

public class ClaudeBuddy implements ModInitializer {
    public static final String MOD_ID = "claudebuddy";

    public static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "claude_bot"));

    public static final EntityType<ClaudeBot> CLAUDE_BOT = Registry.register(
            BuiltInRegistries.ENTITY_TYPE, KEY,
            EntityType.Builder.of(ClaudeBot::new, MobCategory.CREATURE).sized(0.6f, 1.8f).build(KEY));

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(CLAUDE_BOT, ClaudeBot.createAttributes());
        ClaudeAI.loadConfig();

        // /claude, /claude chat on|off, /claude reload
        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, env) ->
            dispatcher.register(Commands.literal("claude")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    ServerLevel level = p.level();
                    ClaudeBot bot = CLAUDE_BOT.create(level, EntitySpawnReason.COMMAND);
                    if (bot == null) return 0;
                    bot.snapTo(p.getX() + 1, p.getY(), p.getZ() + 1, p.getYRot(), 0);
                    level.addFreshEntity(bot);
                    c.getSource().sendSuccess(() -> Component.literal("<Claude> Hi! Main aa gaya. Ab normal baat karo, ya 'claude lakri' jaisi commands do."), false);
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("chat")
                    .then(Commands.literal("on").executes(c -> {
                        ClaudeAI.alwaysListen = true; ClaudeAI.saveConfig();
                        c.getSource().sendSuccess(() -> Component.literal("<Claude> Normal chat ON: ab har message sunta hun."), false);
                        return Command.SINGLE_SUCCESS;
                    }))
                    .then(Commands.literal("off").executes(c -> {
                        ClaudeAI.alwaysListen = false; ClaudeAI.saveConfig();
                        c.getSource().sendSuccess(() -> Component.literal("<Claude> Normal chat OFF: sirf 'claude' likhne par jawab dunga."), false);
                        return Command.SINGLE_SUCCESS;
                    })))
                .then(Commands.literal("reload").executes(c -> {
                    ClaudeAI.loadConfig();
                    c.getSource().sendSuccess(() -> Component.literal("<Claude> Config reload ho gaya."), false);
                    return Command.SINGLE_SUCCESS;
                }))));

        // Chat: always_listen=true -> normal baat; false -> sirf trigger word par
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.signedContent();
            boolean hasTrigger = text.toLowerCase().contains(ClaudeAI.triggerWord);
            if (!ClaudeAI.alwaysListen && !hasTrigger) return;
            ServerLevel level = sender.level();
            double range = hasTrigger ? 128 : ClaudeAI.listenRange;
            ClaudeBot bot = level.getEntitiesOfClass(ClaudeBot.class, sender.getBoundingBox().inflate(range))
                    .stream().min(Comparator.comparingDouble(b -> b.distanceToSqr(sender))).orElse(null);
            if (bot == null) return;
            if (hasTrigger && bot.handleCommand(text, sender)) return; // commands ke liye trigger word zaroori
            ClaudeAI.ask(sender, bot, text);
        });
    }
}
