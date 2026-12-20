package com.chunkporter.neoforge.mixin;

import com.chunkporter.neoforge.capture.CaptureManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchStartPacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client-side chunk packets that shape a chunk column on 1.21.1.
 *
 * <p>Every injector runs at {@code HEAD}, before vanilla applies the packet, and
 * only reads the packet. No vanilla method is rewritten, cancelled or redirected:
 * if the capture layer throws, {@link CaptureManager} swallows and logs the failure,
 * so the network thread keeps its original behaviour.</p>
 *
 * <p>Hooked signatures (1.21.1 Mojang official names; NeoForge 1.21.1 runs with
 * official names at runtime, so no SRG refmap is needed):</p>
 * <pre>
 * handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket)
 * handleChunkBlocksUpdate(ClientboundSectionBlocksUpdatePacket)
 * handleBlockUpdate(ClientboundBlockUpdatePacket)
 * handleBlockEntityData(ClientboundBlockEntityDataPacket)
 * handleChunksBiomes(ClientboundChunksBiomesPacket)
 * handleForgetLevelChunk(ClientboundForgetLevelChunkPacket)
 * handleChunkBatchStart(ClientboundChunkBatchStartPacket)
 * handleChunkBatchFinished(ClientboundChunkBatchFinishedPacket)
 * </pre>
 *
 * <p>The two batch-marker hooks exist because 1.20.2+ servers deliver full chunks in
 * batches that may span ticks; the chunk frames themselves still arrive as ordinary
 * {@code ClientboundLevelChunkWithLightPacket}s and are recorded immediately.</p>
 */
@Mixin(ClientPacketListener.class)
public class ChunkPacketCaptureMixin {

    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureLevelChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        CaptureManager.get().onLevelChunkWithLight((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureSectionBlocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        CaptureManager.get().onSectionBlocksUpdate((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        CaptureManager.get().onBlockUpdate((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBlockEntityData(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        CaptureManager.get().onBlockEntityData((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleChunksBiomes", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureChunkBiomes(ClientboundChunksBiomesPacket packet, CallbackInfo ci) {
        CaptureManager.get().onChunkBiomes((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureForgetChunk(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        CaptureManager.get().onForgetLevelChunk((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleChunkBatchStart", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBatchStart(ClientboundChunkBatchStartPacket packet, CallbackInfo ci) {
        CaptureManager.get().onChunkBatchStart();
    }

    @Inject(method = "handleChunkBatchFinished", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureBatchFinished(ClientboundChunkBatchFinishedPacket packet, CallbackInfo ci) {
        CaptureManager.get().onChunkBatchFinished(packet.batchSize());
    }
}
