package polystirol.whitelist;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PolystirolWhitelist implements ModInitializer {
    public static final String MOD_ID = "polystirol-whitelist";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    
    private WhitelistManager whitelistManager;

    @Override
    public void onInitialize() {
        LOGGER.info("Initializing Polystirol Whitelist Mod");
        
        Config.load();
        
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            whitelistManager = new WhitelistManager(server);
            whitelistManager.start();
            LOGGER.info("Whitelist manager started");
        });
        
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (whitelistManager != null) {
                whitelistManager.stop();
                LOGGER.info("Whitelist manager stopped");
            }
        });
    }
}
