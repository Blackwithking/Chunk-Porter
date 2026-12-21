package com.chunkporter.forge.mixin;

import com.chunkporter.forge.capture.CaptureManager;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SChunkDataPacket;
import net.minecraft.network.play.server.SMultiBlockChangePacket;
import net.minecraft.network.play.server.SUnloadChunkPacket;
import net.minecraft.network.play.server.SUpdateTileEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client-side chunk packets that shape a chunk column (1.15.2).
 *
 * <p>Every injector runs at {@code HEAD}, before vanilla applies the packet, and
 * only reads the packet. No vanilla method is rewritten, cancelled or redirected:
 * if the capture layer throws, {@link CaptureManager} swallows and logs the failure,
 * so the network thread keeps its original behaviour.</p>
 *
 * <p>Hooked signatures (1.15.2 official mappings, SRG in parentheses — verified
 * with {@code javap} against {@code forge-1.15.2-31.2.60-srg.jar}):</p>
 * <pre>
 * handleLevelChunk(SChunkDataPacket)              func_147263_a
 * handleChunkBlocksUpdate(SMultiBlockChangePacket) func_147287_a
 * handleBlockUpdate(SChangeBlockPacket)            func_147234_a
 * handleBlockEntityData(SUpdateTileEntityPacket)   func_147273_a
 * handleForgetLevelChunk(SUnloadChunkPacket)       func_184326_a
 * </pre>
 *
 * <p>1.15.2 drift vs 1.18+: there is no {@code ClientboundLevelChunkWithLightPacket}
 * wrapper and no {@code ClientboundLevelChunkPacketData} carrier — the chunk column
 * arrives in one {@code SChunkDataPacket} whose section bytes live behind
 * {@code getReadBuffer()}; biome-update packets do not exist yet either (the column
 * carries its biomes as 1.15 per-cell ids in the 1024-entry {@code Level.Biomes}
 * array inside the packet buffer).</p>
 */
@Mixin(ClientPlayNetHandler.class)
public class ChunkPacketCaptureMixin {

    @Inject(method = "handleLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureLevelChunk(SChunkDataPacket packet, CallbackInfo ci) {
        CaptureManager.get().onLevelChunk((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureSectionBlocks(SMultiBlockChangePacket packet, CallbackInfo ci) {
        CaptureManager.get().onSectionBlocksUpdate((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBlockUpdate(SChangeBlockPacket packet, CallbackInfo ci) {
        CaptureManager.get().onBlockUpdate((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBlockEntityData(SUpdateTileEntityPacket packet, CallbackInfo ci) {
        CaptureManager.get().onBlockEntityData((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureForgetChunk(SUnloadChunkPacket packet, CallbackInfo ci) {
        CaptureManager.get().onForgetLevelChunk((ClientPlayNetHandler) (Object) this, packet);
    }
}
