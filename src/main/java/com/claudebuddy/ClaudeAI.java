package com.claudebuddy;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class ClaudeAI {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    // ---- config (config/claudebuddy.json) ----
    public static String apiKey = "";
    public static String model = "claude-haiku-5-5";
    public static boolean alwaysListen = true;     // true = normal baat, "claude" likhna zaroori nahi
    public static String triggerWord = "claude";   // commands (aao, ruk, lakri...) ke liye hamesha zaroori
    public static double listenRange = 48;         // itne blocks ke andar bot normal chat sunta hai
    public static int maxTokens = 250;
    public static int historySize = 12;            // kitne pichle messages yaad rakhe
    public static String personality =
        "Friendly, funny Minecraft buddy. Talks like a real friend, not like an assistant.";

    private static final Map<UUID, List<JsonObject>> HISTORY = new HashMap<>();

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("claudebuddy.json"); }

    public static void loadConfig() {
        try {
            if (!Files.exists(file())) saveConfig();
            JsonObject o = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            if (o.has("api_key")) apiKey = o.get("api_key").getAsString();
            if (o.has("model")) model = o.get("model").getAsString();
            if (o.has("always_listen")) alwaysListen = o.get("always_listen").getAsBoolean();
            if (o.has("trigger_word")) triggerWord = o.get("trigger_word").getAsString().toLowerCase();
            if (o.has("listen_range")) listenRange = o.get("listen_range").getAsDouble();
            if (o.has("max_tokens")) maxTokens = o.get("max_tokens").getAsInt();
            if (o.has("history_size")) historySize = o.get("history_size").getAsInt();
            if (o.has("personality")) personality = o.get("personality").getAsString();
            saveConfig(); // missing keys ko defaults ke sath file me likh do
        } catch (Exception e) { e.printStackTrace(); }
    }

    public static void saveConfig() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("api_key", apiKey.isEmpty() ? "PASTE_YOUR_ANTHROPIC_API_KEY_HERE" : apiKey);
            o.addProperty("model", model);
            o.addProperty("always_listen", alwaysListen);
            o.addProperty("trigger_word", triggerWord);
            o.addProperty("listen_range", listenRange);
            o.addProperty("max_tokens", maxTokens);
            o.addProperty("history_size", historySize);
            o.addProperty("personality", personality);
            Files.writeString(file(), GSON.toJson(o));
        } catch (Exception e) { e.printStackTrace(); }
    }

    private static void say(MinecraftServer server, String msg) {
        server.execute(() -> server.getPlayerList().broadcastSystemMessage(Component.literal("<Claude> " + msg), false));
    }

    public static void ask(ServerPlayer p, ClaudeBot bot, String text) {
        MinecraftServer server = p.level().getServer();
        if (apiKey.isBlank() || apiKey.startsWith("PASTE")) {
            say(server, "Mera API key set nahi hai. config/claudebuddy.json me key daalo.");
            return;
        }
        String ctx = String.format(
            "Player: %s. Health %.0f/20, food %d/20. Position %d %d %d in %s. Holding: %s. My current job: %s.",
            p.getName().getString(), p.getHealth(), p.getFoodData().getFoodLevel(),
            p.getBlockX(), p.getBlockY(), p.getBlockZ(), p.level().dimension().location(),
            p.getMainHandItem().getHoverName().getString(), bot.mode);

        JsonArray msgs = new JsonArray();
        synchronized (HISTORY) {
            for (JsonObject h : HISTORY.getOrDefault(p.getUUID(), List.of())) msgs.add(h);
        }
        JsonObject user = msg("user", text);
        msgs.add(user);

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("max_tokens", maxTokens);
        body.addProperty("system",
            "You are Claude, a companion playing Minecraft next to the player. " + personality
          + " Reply in the same language the player uses (Roman Urdu, Urdu or English). "
          + "You can chat about anything, normal casual baat too, not only Minecraft. "
          + "Keep replies short (1-3 sentences), no markdown. When relevant give practical survival/progression advice. "
          + "Game state: " + ctx);
        body.add("messages", msgs);

        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
            .timeout(Duration.ofSeconds(30))
            .header("content-type", "application/json")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();

        CompletableFuture.runAsync(() -> {
            try {
                HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) { say(server, "API error " + r.statusCode() + " (key/model check karo)"); return; }
                JsonObject j = JsonParser.parseString(r.body()).getAsJsonObject();
                String reply = j.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
                synchronized (HISTORY) {
                    List<JsonObject> h = HISTORY.computeIfAbsent(p.getUUID(), k -> new ArrayList<>());
                    h.add(user); h.add(msg("assistant", reply));
                    while (h.size() > historySize) h.remove(0);
                    while (!h.isEmpty() && !h.get(0).get("role").getAsString().equals("user")) h.remove(0);
                }
                say(server, reply);
            } catch (Exception e) { say(server, "Net problem hai, dobara try karo."); }
        });
    }

    private static JsonObject msg(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role); m.addProperty("content", content);
        return m;
    }
}
