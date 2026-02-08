package polystirol.whitelist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class WhitelistManager {
    private final MinecraftServer server;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private Set<String> currentWhitelist = new HashSet<>();
    private final boolean hasEasyWhitelist;
    private boolean lastWhitelistEnabledState = false;

    public WhitelistManager(MinecraftServer server) {
        this.server = server;
        this.hasEasyWhitelist = FabricLoader.getInstance().isModLoaded("easywhitelist");
        
        if (this.hasEasyWhitelist) {
            PolystirolWhitelist.LOGGER.info("EasyWhitelist mod detected. Using it for whitelist management.");
        } else {
            PolystirolWhitelist.LOGGER.info("EasyWhitelist mod not detected. Using vanilla whitelist management.");
        }
        
        // Initialize current whitelist from vanilla
        // Even if EasyWhitelist is present, it likely syncs to vanilla whitelist.json or we can use it as a baseline.
        // This prevents "Player is already whitelisted" errors if we start with an empty set but the server has players.
        String[] names = server.getPlayerManager().getWhitelist().getNames();
        for (String name : names) {
            currentWhitelist.add(name);
        }
    }

    public void start() {
        // Ensure whitelist is enabled
        ensureWhitelistEnabled();
        // Initialize last known state
        lastWhitelistEnabledState = server.getPlayerManager().isWhitelistEnabled();
        
        long interval = Config.get().refreshRateSeconds;
        // Run immediately and then periodically
        scheduler.scheduleAtFixedRate(this::updateWhitelist, 0, interval, TimeUnit.SECONDS);
    }

    public void stop() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(1, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
        }
    }

    private void updateWhitelist() {
        Config config = Config.get();
        if (config.apiUrl.contains("example.com") || config.ingestToken.equals("your-ingest-token")) {
            PolystirolWhitelist.LOGGER.warn("Whitelist mod is not configured. Please edit config/polystirol-whitelist.json");
            return;
        }
        String url = config.apiUrl + "/game-servers/" + config.serverId + "/whitelist";

        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("X-Ingest-Token", config.ingestToken)
                    .GET()
                    .build();

            client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenAccept(this::handleResponse)
                    .exceptionally(e -> {
                        if (e.getCause() instanceof java.net.ConnectException || e.getCause() instanceof java.nio.channels.UnresolvedAddressException) {
                            PolystirolWhitelist.LOGGER.warn("Could not connect to whitelist API. Please check your config URL: " + url);
                        } else {
                            PolystirolWhitelist.LOGGER.error("Error updating whitelist", e);
                        }
                        return null;
                    });

        } catch (Exception e) {
            PolystirolWhitelist.LOGGER.error("Error initiating whitelist update", e);
        }
    }

    private void handleResponse(HttpResponse<String> response) {
        if (response.statusCode() == 200) {
            try {
                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                JsonArray nicknames = json.getAsJsonArray("nicknames");

                Set<String> newWhitelist = new HashSet<>();
                for (JsonElement nick : nicknames) {
                    newWhitelist.add(nick.getAsString());
                }

                server.execute(() -> applyWhitelistChanges(newWhitelist));

            } catch (Exception e) {
                PolystirolWhitelist.LOGGER.error("Error parsing whitelist response", e);
            }
        } else {
            PolystirolWhitelist.LOGGER.warn("Failed to update whitelist: HTTP " + response.statusCode());
        }
    }

    private void applyWhitelistChanges(Set<String> newWhitelist) {
        // Ensure whitelist is enabled before applying changes
        boolean whitelistWasEnabled = ensureWhitelistEnabled();
        
        ServerCommandSource source = server.getCommandSource();
        
        // For vanilla, we can re-read the current state to be sure we are diffing against reality
        if (!hasEasyWhitelist) {
            currentWhitelist.clear();
            String[] names = server.getPlayerManager().getWhitelist().getNames();
            for (String name : names) {
                currentWhitelist.add(name);
            }
        }

        // Track if any changes were made
        boolean hasChanges = false;
        
        // Add players who are in new list but not in current
        for (String name : newWhitelist) {
            if (!currentWhitelist.contains(name)) {
                runCommand(source, "add", name);
                hasChanges = true;
            }
        }
        
        // Remove players who are in current list but not in new list
        for (String name : currentWhitelist) {
            if (!newWhitelist.contains(name)) {
                runCommand(source, "remove", name);
                hasChanges = true;
            }
        }
        
        // Check if whitelist enabled state changed
        boolean currentWhitelistEnabled = server.getPlayerManager().isWhitelistEnabled();
        if (whitelistWasEnabled || currentWhitelistEnabled != lastWhitelistEnabledState) {
            hasChanges = true;
        }
        
        // Update local cache
        currentWhitelist = new HashSet<>(newWhitelist);
        lastWhitelistEnabledState = currentWhitelistEnabled;
        
        // Log only if there were changes
        if (hasChanges) {
            PolystirolWhitelist.LOGGER.info("Whitelist updated. Total entries: {}, Enabled: {}", 
                newWhitelist.size(), currentWhitelistEnabled);
        }
    }
    
    private boolean ensureWhitelistEnabled() {
        try {
            // Check if whitelist is enabled
            boolean isEnabled = server.getPlayerManager().isWhitelistEnabled();
            if (!isEnabled) {
                PolystirolWhitelist.LOGGER.info("Whitelist is disabled. Enabling it now...");
                ServerCommandSource source = server.getCommandSource();
                String cmd = hasEasyWhitelist ? "easywhitelist on" : "whitelist on";
                server.getCommandManager().getDispatcher().execute(cmd, source);
                PolystirolWhitelist.LOGGER.info("Whitelist has been enabled");
                return true; // Indicates whitelist was just enabled
            }
            return false; // Whitelist was already enabled
        } catch (Exception e) {
            PolystirolWhitelist.LOGGER.error("Failed to enable whitelist", e);
            return false;
        }
    }
    
    private void runCommand(ServerCommandSource source, String action, String name) {
        String cmd;
        if (hasEasyWhitelist) {
            cmd = "easywhitelist " + action + " " + name;
        } else {
            cmd = "whitelist " + action + " " + name;
        }
        try {
            server.getCommandManager().getDispatcher().execute(cmd, source);
        } catch (Exception e) {
            // Suppress "already whitelisted" errors which are expected during sync
            String msg = e.getMessage();
            if (msg != null && (msg.contains("already whitelisted") || msg.contains("not whitelisted"))) {
                PolystirolWhitelist.LOGGER.debug("Ignored expected whitelist error for {}: {}", name, msg);
            } else {
                PolystirolWhitelist.LOGGER.error("Failed to execute command: " + cmd, e);
            }
        }
    }
}
