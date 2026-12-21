package com.chunkporter.fabric.config;

import com.chunkporter.fabric.world.WorldGenerator;
import org.apache.logging.log4j.LogManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.logging.log4j.Logger;

/**
 * Client config for the import flow, stored as
 * {@code <configDir>/chunkporter.properties}.
 *
 * <p>Fabric has no {@code ForgeConfigSpec}; the keys are plain properties and are
 * read when an import creates a world, so changing one does not require a
 * restart. Only the world generator is configurable in v1. A missing file is
 * created with the default, an unknown value falls back to
 * {@link WorldGenerator#FLAT} and is logged.</p>
 */
public final class ImportConfig {

    private static final Logger LOGGER = LogManager.getLogger();

    private static final String FILE_NAME = "chunkporter.properties";
    private static final String KEY_WORLD_GENERATOR = "worldGenerator";
    private static final String DEFAULT_GENERATOR = "minecraft:flat";

    private static volatile String worldGenerator = DEFAULT_GENERATOR;

    private ImportConfig() {
    }

    /** Reads (or creates) the config file. Called once from the main entrypoint. */
    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                properties.load(in);
            } catch (IOException e) {
                LOGGER.warn("[chunkporter] could not read {}; using defaults", file, e);
            }
        } else {
            properties.setProperty(KEY_WORLD_GENERATOR, DEFAULT_GENERATOR);
            try {
                Files.createDirectories(file.getParent());
                try (OutputStream out = Files.newOutputStream(file)) {
                    properties.store(out, "Chunk Porter client config");
                }
            } catch (IOException e) {
                LOGGER.warn("[chunkporter] could not write {}; using defaults", file, e);
            }
        }
        String configured = properties.getProperty(KEY_WORLD_GENERATOR, DEFAULT_GENERATOR);
        WorldGenerator parsed = WorldGenerator.parse(configured);
        if (parsed == null) {
            LOGGER.warn("[chunkporter] unknown {} '{}'; falling back to {}",
                    KEY_WORLD_GENERATOR, configured, DEFAULT_GENERATOR);
            parsed = WorldGenerator.FLAT;
        }
        worldGenerator = parsed.id();
        LOGGER.info("[chunkporter] world generator is {}", worldGenerator);
    }

    /** The configured generator; an unknown value falls back to {@link WorldGenerator#FLAT}. */
    public static WorldGenerator generator() {
        WorldGenerator parsed = WorldGenerator.parse(worldGenerator);
        return parsed == null ? WorldGenerator.FLAT : parsed;
    }
}
