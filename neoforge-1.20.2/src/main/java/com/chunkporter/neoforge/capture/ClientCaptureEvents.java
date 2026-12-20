package com.chunkporter.neoforge.capture;

import com.chunkporter.neoforge.ChunkPorter;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;

/**
 * Client-only lifecycle wiring for the capture layer.
 *
 * <p>Registered by annotation so {@link ChunkPorter} stays untouched. A world join
 * arms a fresh session and a world leave disarms it, which bounds memory use and
 * keeps one world's chunk documents from being rewritten by the next session.</p>
 */
@EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT)
public final class ClientCaptureEvents {

    private ClientCaptureEvents() {
    }

    @SubscribeEvent
    public static void onPlayerLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        CaptureManager.get().startSession();
    }

    @SubscribeEvent
    public static void onPlayerLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        CaptureManager.get().endSession();
    }

    /** Marks client tick boundaries for the chunk-batch accounting state machine. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        CaptureManager.get().onClientTick();
    }
}
