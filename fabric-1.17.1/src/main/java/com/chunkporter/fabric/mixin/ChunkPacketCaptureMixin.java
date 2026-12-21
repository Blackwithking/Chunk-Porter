package com.chunkporter.fabric.mixin;

import com.chunkporter.fabric.capture.CaptureManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client-side chunk packets that shape a chunk column.
 *
 * <p>Every injector runs at {@code HEAD}, before vanilla applies the packet, and
 * only reads the packet. No vanilla method is rewritten, cancelled or redirected:
 * if the capture layer throws, {@link CaptureManager} swallows and logs the failure,
 * so the network thread keeps its original behaviour.</p>
 *
 * <p>Hooked signatures (1.17.1 official mappings; SRG ids in the forge module's
 * mixin-mappings.tsrg — Fabric remaps through intermediary, no tsrg needed):
 * handleLevelChunk(ClientboundLevelChunkPacket),
 * handleChunkBlocksUpdate(ClientboundSectionBlocksUpdatePacket),
 * handleBlockUpdate(ClientboundBlockUpdatePacket),
 * handleBlockEntityData(ClientboundBlockEntityDataPacket),
 * handleForgetLevelChunk(ClientboundForgetLevelChunkPacket).</p>
 *
 * <p>1.17.1 drift: there is no {@code ClientboundLevelChunkWithLightPacket}
 * wrapper — the chunk column arrives in one {@code ClientboundLevelChunkPacket}
 * whose section bytes live behind {@code getReadBuffer()}; the WithLight split
 * arrives in 1.18. No biome-update packets either (the column carries its
 * biomes inside the section payload). Light is a separate packet in 1.17.1 and
 * is not captured — lighting is recomputed on import.</p>
 */
@Mixin(ClientPacketListener.class)
public class ChunkPacketCaptureMixin {

    @Inject(method = "handleLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureLevelChunk(ClientboundLevelChunkPacket packet, CallbackInfo ci) {
        CaptureManager.get().onLevelChunk((ClientPacketListener) (Object) this, packet);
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

    @Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureForgetChunk(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        CaptureManager.get().onForgetLevelChunk((ClientPacketListener) (Object) this, packet);
    }
}
