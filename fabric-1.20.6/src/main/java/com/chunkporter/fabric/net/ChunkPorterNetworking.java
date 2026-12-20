package com.chunkporter.fabric.net;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.resources.ResourceLocation;

/**
 * Networking seam for Fabric 1.20.1 (T16 stub).
 *
 * <p>Forge used a {@code SimpleChannel}; the Fabric API equivalent is a named
 * channel with a client receiver ({@link ClientPlayNetworking}) and a server
 * receiver ({@code ServerPlayNetworking}). Only the client half is registered
 * here, because the mod is client-only and recording never requires server
 * cooperation: the channel exists so a future task (T16) can add server-assisted
 * preflight/transfer without touching the entrypoint.</p>
 *
 * <p>The receiver deliberately does nothing. A server must not expect this
 * channel to alter anything until T16 defines its payload.</p>
 */
@Environment(EnvType.CLIENT)
public final class ChunkPorterNetworking {

    /** Channel id shared by the future client and server halves. */
    public static final ResourceLocation CHANNEL =
            new ResourceLocation("chunkporter", "capture");

    private ChunkPorterNetworking() {
    }

    /**
     * Registers the client receiver. Called from the client entrypoint.
     *
     * <p>Fabric API 0.100.8+ (Minecraft 1.20.6) only accepts a typed
     * {@code CustomPacketPayload.Type} here, and no payload type is defined yet
     * (the channel was a no-op placeholder), so nothing is registered.</p>
     */
    public static void registerClient() {
        // T16: register a typed CustomPacketPayload receiver once a payload exists.
    }
}
