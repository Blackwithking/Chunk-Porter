package com.chunkporter.neoforge.container;

import com.chunkporter.neoforge.ChunkPorter;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;

/**
 * Client-only lifecycle wiring for the container capture layer.
 *
 * <p>Registered by annotation so {@code ChunkPorter} stays untouched. The
 * right-click block interaction is the only way to associate a menu with a
 * block position ({@code ClientboundOpenScreenPacket} carries no coordinates);
 * a world join/leave starts/ends the capture session, which invalidates every
 * recorded mark.</p>
 */
@EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT)
public final class ContainerCaptureEvents {

    private ContainerCaptureEvents() {
    }

    /** Fires on both logical sides; only the client one can see menu packets. */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        ContainerCaptureManager.get().onRightClickBlock(event.getLevel(), event.getPos());
    }

    @SubscribeEvent
    public static void onPlayerLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ContainerCaptureManager.get().startSession();
    }

    @SubscribeEvent
    public static void onPlayerLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ContainerCaptureManager.get().endSession();
    }
}
