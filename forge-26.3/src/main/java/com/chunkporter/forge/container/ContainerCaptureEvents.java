package com.chunkporter.forge.container;

import com.chunkporter.forge.ChunkPorter;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-only lifecycle wiring for the container capture layer.
 *
 * <p>Registered by annotation so {@code ChunkPorter} stays untouched. The
 * right-click block interaction is the only way to associate a menu with a
 * block position ({@code ClientboundOpenScreenPacket} carries no coordinates);
 * a world join/leave starts/ends the capture session, which invalidates every
 * recorded mark.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT)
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
