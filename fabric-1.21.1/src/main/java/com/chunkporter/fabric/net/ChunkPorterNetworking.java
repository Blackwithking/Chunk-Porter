package com.chunkporter.fabric.net;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.resources.ResourceLocation;

/**
 * Networking seam for Fabric 1.21.1 (T16 stub).
 *
 * <p>For Fabric 1.21.1 the legacy channel receiver used by the 1.20.1 module no
 * longer exists: Fabric API's play networking registers typed
 * {@code CustomPacketPayload}s through {@code PayloadTypeRegistry} and
 * {@code ClientPlayNetworking#registerGlobalReceiver}. The mod is client-only and
 * recording never requires server cooperation, so no payload is defined yet and
 * the client registration stays a no-op; the channel id is kept for the future
 * Fabric transfer payload.</p>
 */
@Environment(EnvType.CLIENT)
public final class ChunkPorterNetworking {

    /** Channel namespace shared with the Forge transfer channel. */
    public static final ResourceLocation CHANNEL =
            ResourceLocation.fromNamespaceAndPath("chunkporter", "capture");

    private ChunkPorterNetworking() {
    }

    /** Registers the client receiver; no payload is defined yet, so this is a no-op. */
    public static void registerClient() {
        // T16: register PayloadTypeRegistry.playS2C() + ClientPlayNetworking here once
        // the Fabric transfer payload is defined.
    }
}
