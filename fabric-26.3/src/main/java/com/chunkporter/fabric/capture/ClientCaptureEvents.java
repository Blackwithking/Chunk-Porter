package com.chunkporter.fabric.capture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * Client-only lifecycle wiring for the capture layer.
 *
 * <p>Fabric API's play-connection events replace Forge's
 * {@code ClientPlayerNetworkEvent}: a join arms a fresh session and a disconnect
 * disarms it, which bounds memory use and keeps one world's chunk documents from
 * being rewritten by the next session. The client tick marks batch boundaries
 * for the chunk-batch accounting state machine, like Forge's
 * {@code ClientTickEvent.Post}.</p>
 */
public final class ClientCaptureEvents {

    private ClientCaptureEvents() {
    }

    public static void register() {
        ClientPlayConnectionEvents.JOIN.register(
                (handler, sender, client) -> CaptureManager.get().startSession());
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> CaptureManager.get().endSession());
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> CaptureManager.get().onClientTick());
    }
}
