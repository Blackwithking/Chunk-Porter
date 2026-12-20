package com.chunkporter.fabric.container;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

/**
 * Client-only lifecycle wiring for the container capture layer.
 *
 * <p>Fabric API's {@link UseBlockCallback} replaces Forge's
 * {@code PlayerInteractEvent.RightClickBlock}; it is the only way to associate a
 * menu with a block position, because {@code ClientboundOpenScreenPacket} carries
 * no coordinates. The callback fires on both logical sides, so only the client
 * world and the main hand are observed. A world join/leave starts/ends the
 * capture session, which invalidates every recorded mark.</p>
 */
public final class ContainerCaptureEvents {

    private ContainerCaptureEvents() {
    }

    public static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
            if (hand == InteractionHand.MAIN_HAND && level.isClientSide()) {
                ContainerCaptureManager.get().onRightClickBlock(level, hitResult.getBlockPos());
            }
            return InteractionResult.PASS;
        });
        ClientPlayConnectionEvents.JOIN.register(
                (handler, sender, client) -> ContainerCaptureManager.get().startSession());
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> ContainerCaptureManager.get().endSession());
    }
}
