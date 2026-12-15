package com.chunkporter.forge;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Chunk Porter, Forge 1.20.1 entry point.
 *
 * <p>Scaffold stage: only announces itself. Features are added by later waves.</p>
 */
@Mod(ChunkPorter.MOD_ID)
public class ChunkPorter {

    public static final String MOD_ID = "chunkporter";

    private static final Logger LOGGER = LogUtils.getLogger();

    public ChunkPorter() {
        LOGGER.info("Chunk Porter (Forge 1.20.1) loaded");
    }
}
