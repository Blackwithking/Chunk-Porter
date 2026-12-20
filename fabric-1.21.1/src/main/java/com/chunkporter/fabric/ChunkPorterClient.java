package com.chunkporter.fabric;

import com.chunkporter.fabric.capture.ClientCaptureEvents;
import com.chunkporter.fabric.command.ClientCommandHandler;
import com.chunkporter.fabric.container.ContainerCaptureEvents;
import com.chunkporter.fabric.net.ChunkPorterNetworking;
import net.fabricmc.api.ClientModInitializer;

/**
 * Client-only wiring for Fabric 1.21.1: capture lifecycle, container interaction
 * tracking, the local {@code /chunkporter} command and the networking seam.
 *
 * <p>Fabric has no equivalent of Forge's {@code @Mod.EventBusSubscriber}; each
 * feature registers itself on the Fabric API event it needs.</p>
 */
public class ChunkPorterClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ClientCaptureEvents.register();
        ContainerCaptureEvents.register();
        ClientCommandHandler.register();
        ChunkPorterNetworking.registerClient();
    }
}
