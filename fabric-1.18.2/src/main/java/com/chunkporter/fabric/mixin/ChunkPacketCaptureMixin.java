package com.chunkporter.fabric.mixin;

import com.chunkporter.fabric.capture.CaptureManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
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
 * <p>Hooked signatures (1.20.1 official mappings, SRG in parentheses):</p>
 * <pre>
 * handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket)      m_183388_
 * handleChunkBlocksUpdate(ClientboundSectionBlocksUpdatePacket)        m_5771_
 * handleBlockUpdate(ClientboundBlockUpdatePacket)                      m_6773_
 * handleBlockEntityData(ClientboundBlockEntityDataPacket)              m_7545_
 * handleForgetLevelChunk(ClientboundForgetLevelChunkPacket)            m_5729_
 * </pre>
 *
 * <p>1.18.2 drift: {@code ClientboundChunksBiomesPacket} / {@code handleChunksBiomes}
 * do not exist yet (they arrive in 1.19); in 1.18.2 biomes are part of the chunk
 * column payload, so the baseline capture already covers them.</p>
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

    @Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$captureForgetChunk(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        CaptureManager.get().onForgetLevelChunk((ClientPacketListener) (Object) this, packet);
    }
}
