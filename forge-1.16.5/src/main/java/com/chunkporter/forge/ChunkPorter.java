package com.chunkporter.forge;

import com.chunkporter.forge.config.ClientConfig;
import com.chunkporter.forge.config.ServerExportConfig;
import com.chunkporter.forge.network.ChunkPorterChannel;
import org.apache.logging.log4j.LogManager;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.apache.logging.log4j.Logger;

/**
 * Chunk Porter, Forge 1.20.1 entry point.
 *
 * <p>Registers the two config specs ({@code chunkporter-client.toml} and
 * {@code chunkporter-server.toml}) and the T16 transfer channel. Features are
 * added by the per-feature classes.</p>
 */
@Mod(ChunkPorter.MOD_ID)
public class ChunkPorter {

    public static final String MOD_ID = "chunkporter";

    private static final Logger LOGGER = LogManager.getLogger();

    public ChunkPorter() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, ServerExportConfig.SPEC);
        ChunkPorterChannel.register();
        LOGGER.info("Chunk Porter (Forge 1.20.1) loaded");
    }
}
