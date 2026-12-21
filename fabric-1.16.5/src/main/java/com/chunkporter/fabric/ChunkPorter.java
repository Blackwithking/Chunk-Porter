package com.chunkporter.fabric;

import com.chunkporter.fabric.config.ImportConfig;
import org.apache.logging.log4j.LogManager;
import net.fabricmc.api.ModInitializer;
import org.apache.logging.log4j.Logger;

/**
 * Chunk Porter, Fabric 1.20.1 entry point.
 *
 * <p>Loads the loader-neutral config and announces the mod. Everything that
 * touches client-only classes (capture events, the client command, networking)
 * is wired by {@link ChunkPorterClient} through the {@code client} entrypoint, so
 * this class stays safe to instantiate on any side.</p>
 */
public class ChunkPorter implements ModInitializer {

    public static final String MOD_ID = "chunkporter";

    private static final Logger LOGGER = LogManager.getLogger();

    @Override
    public void onInitialize() {
        ImportConfig.load();
        LOGGER.info("Chunk Porter (Fabric 1.20.1) loaded");
    }
}
