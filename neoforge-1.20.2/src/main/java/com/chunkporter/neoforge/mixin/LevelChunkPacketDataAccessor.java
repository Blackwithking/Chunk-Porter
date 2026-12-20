package com.chunkporter.neoforge.mixin;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes the full chunk packet's raw section payload.
 *
 * <p>{@code ClientboundLevelChunkPacketData} keeps the server-serialized section
 * bytes in a private {@code byte[] buffer}; {@link #chunkporter$buffer()} hands the
 * capture layer that array without parsing it. The array is shared with vanilla, so
 * callers must copy before retaining it (the core model clones in its constructor).</p>
 *
 * <p>The refmap entry for this accessor lives in {@code chunkporter.refmap.json}:
 * {@code buffer [B -> f_195648_} for the 1.20.1 SRG runtime.</p>
 */
@Mixin(ClientboundLevelChunkPacketData.class)
public interface LevelChunkPacketDataAccessor {

    @Accessor("buffer")
    byte[] chunkporter$buffer();
}
