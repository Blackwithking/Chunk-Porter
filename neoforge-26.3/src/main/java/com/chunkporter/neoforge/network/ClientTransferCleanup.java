package com.chunkporter.neoforge.network;

import java.io.IOException;
import java.nio.file.Path;

import com.chunkporter.core.transfer.PartFileLifecycle;
import com.chunkporter.neoforge.ChunkPorter;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

/**
 * Removes abandoned transfer part files at client startup.
 *
 * <p>A client killed mid-transfer never gets to delete its
 * {@code exports/tmp/<name>.<id>.part}; this hook deletes every part file older
 * than {@link PartFileLifecycle#DEFAULT_STALE_MILLIS} (six hours) once, before
 * the player can start a new transfer. A part that is younger is left alone in
 * case another game instance is still writing it.</p>
 */
public final class ClientTransferCleanup {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ClientTransferCleanup() {
    }

    /** FML 12 removed the bus selector from @EventBusSubscriber; mod-bus events are added directly. */
    public static void register(net.neoforged.bus.api.IEventBus modEventBus) {
        modEventBus.addListener(ClientTransferCleanup::onClientSetup);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> cleanup());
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
