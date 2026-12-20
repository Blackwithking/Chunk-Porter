package com.chunkporter.neoforge;

import com.chunkporter.neoforge.config.ClientConfig;
import com.chunkporter.neoforge.config.ServerExportConfig;
import com.chunkporter.neoforge.network.ChunkPorterChannel;
import com.chunkporter.neoforge.network.ClientTransferCleanup;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Chunk Porter, NeoForge 1.21.1 entry point.
 *
 * <p>Registers the two config specs ({@code chunkporter-client.toml} and
 * {@code chunkporter-server.toml}) and the T16 transfer payload handlers. Features
 * are added by the per-feature classes.</p>
 */
@Mod(ChunkPorter.MOD_ID)
public class ChunkPorter {

    public static final String MOD_ID = "chunkporter";

    private static final Logger LOGGER = LogUtils.getLogger();

    public ChunkPorter(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        modContainer.registerConfig(ModConfig.Type.LOCAL, ServerExportConfig.SPEC);
        modEventBus.addListener(ChunkPorterChannel::registerPayloads);
        ClientTransferCleanup.register(modEventBus);
        LOGGER.info("Chunk Porter (NeoForge 26.3) loaded");
    }
}
