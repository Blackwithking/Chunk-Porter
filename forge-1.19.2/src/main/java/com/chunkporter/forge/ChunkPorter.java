package com.chunkporter.forge;

import com.chunkporter.forge.config.ImportConfig;
import com.chunkporter.forge.config.ServerExportConfig;
import com.chunkporter.forge.network.ChunkPorterChannel;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Chunk Porter, Forge 1.19.2 entry point.
 *
 * <p>Scaffold stage: only announces itself. Features are added by later waves.</p>
 */
@Mod(ChunkPorter.MOD_ID)
public class ChunkPorter {

    public static final String MOD_ID = "chunkporter";

    private static final Logger LOGGER = LogUtils.getLogger();

    public ChunkPorter() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ImportConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, ServerExportConfig.SPEC);
        ChunkPorterChannel.register();
        LOGGER.info("Chunk Porter (Forge 1.19.2) loaded");
    }
}
