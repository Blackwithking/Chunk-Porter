package com.chunkporter.forge.network;

import java.io.IOException;
import java.nio.file.Path;

import com.chunkporter.core.transfer.PartFileLifecycle;
import com.chunkporter.forge.ChunkPorter;
import org.apache.logging.log4j.LogManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.apache.logging.log4j.Logger;

/**
 * Removes abandoned transfer part files at client startup.
 *
 * <p>A client killed mid-transfer never gets to delete its
 * {@code exports/tmp/<name>.<id>.part}; this hook deletes every part file older
 * than {@link PartFileLifecycle#DEFAULT_STALE_MILLIS} (six hours) once, before
 * the player can start a new transfer. A part that is younger is left alone in
 * case another game instance is still writing it.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT)
public final class ClientTransferCleanup {

    private static final Logger LOGGER = LogManager.getLogger();

    private ClientTransferCleanup() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // 1.14.4 FMLClientSetupEvent has no enqueueWork; hop onto the client
        // thread through the Minecraft task executor instead.
        event.getMinecraftSupplier().get().execute(ClientTransferCleanup::cleanup);
    }

    private static void cleanup() {
        Path tmp = PartFileLifecycle.tmpDirectory(ClientTransferReceiver.exportsDirectory());
        try {
            int deleted = PartFileLifecycle.cleanupStaleParts(tmp,
                    PartFileLifecycle.DEFAULT_STALE_MILLIS);
            if (deleted > 0) {
                LOGGER.info("Chunk Porter: startup cleanup removed {} stale transfer part file(s)"
                        + " from {}", deleted, tmp);
            }
        } catch (IOException e) {
            LOGGER.warn("Chunk Porter: startup transfer cleanup failed for {}", tmp, e);
        }
    }
}
