package polystirol.whitelist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.UUID;

public class Config {
    private static final File CONFIG_FILE = FabricLoader.getInstance().getConfigDir().resolve("polystirol-whitelist.json").toFile();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public String ingestToken = "your-ingest-token";
    public String serverId = UUID.randomUUID().toString();
    public String apiUrl = "https://api.example.com";
    public int refreshRateSeconds = 300; // 5 minutes

    private static Config instance;

    public static Config get() {
        if (instance == null) {
            load();
        }
        return instance;
    }

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                instance = GSON.fromJson(reader, Config.class);
            } catch (Exception e) {
                PolystirolWhitelist.LOGGER.error("Failed to load config, using defaults", e);
                instance = new Config();
                // Optionally backup the broken config
                File backup = new File(CONFIG_FILE.getParentFile(), CONFIG_FILE.getName() + ".broken");
                CONFIG_FILE.renameTo(backup);
                PolystirolWhitelist.LOGGER.info("Renamed broken config to " + backup.getName());
                save();
            }
        } else {
            instance = new Config();
            save();
        }
    }

    public static void save() {
        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            GSON.toJson(instance, writer);
        } catch (IOException e) {
            PolystirolWhitelist.LOGGER.error("Failed to save config", e);
        }
    }
}
