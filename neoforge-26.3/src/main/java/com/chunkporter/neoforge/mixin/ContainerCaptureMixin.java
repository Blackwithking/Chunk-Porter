package com.chunkporter.neoforge.mixin;

import com.chunkporter.neoforge.container.ContainerCaptureManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client-side container packets that carry block-entity content,
 * and the packets that invalidate previously captured content.
 *
 * <p>Every injector runs at {@code HEAD}, before vanilla applies the packet,
 * and only reads the packet (item stacks are taken from the packet itself, the
 * slot layout from the already-open menu). No vanilla method is rewritten,
 * cancelled or redirected: if the container capture layer throws,
 * {@link ContainerCaptureManager} swallows and logs the failure, so the
 * network thread keeps its original behaviour. The chunk packets
 * ({@code handleLevelChunkWithLight}, {@code handleBlockUpdate},
 * {@code handleChunkBlocksUpdate}, {@code handleBlockEntityData}) are hooked
 * here a second time, read-only, purely for mark invalidation — the
 * coordinating capture manager is owned by a parallel task and must stay
 * untouched.</p>
 *
 * <p>Hooked signatures (1.20.1 official mappings, SRG in parentheses):</p>
 * <pre>
 * handleOpenScreen(ClientboundOpenScreenPacket)                      m_5980_
 * handleContainerContent(ClientboundContainerSetContentPacket)        m_6837_
 * handleContainerSetSlot(ClientboundContainerSetSlotPacket)          m_5735_
 * handleContainerClose(ClientboundContainerClosePacket)               m_7776_
 * handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket)     m_183388_
 * handleBlockUpdate(ClientboundBlockUpdatePacket)                     m_6773_
 * handleChunkBlocksUpdate(ClientboundSectionBlocksUpdatePacket)       m_5771_
 * handleBlockEntityData(ClientboundBlockEntityDataPacket)             m_7545_
 * </pre>
 */
@Mixin(ClientPacketListener.class)
public class ContainerCaptureMixin {

    // --------------------------------------------------------------- capture

    @Inject(method = "handleOpenScreen", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onOpenScreen(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onOpenScreen((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleContainerContent", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerContent(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerContent((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerSetSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerSetSlot((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleContainerClose", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerClose(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerClose(packet);
    }

    // ---------------------------------------------------------- invalidation

    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnNewBaseline(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onLevelChunkWithLight((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onBlockUpdate((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnSectionBlocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onSectionBlocksUpdate((ClientPacketListener) (Object) this, packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnBlockEntityData(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onBlockEntityData((ClientPacketListener) (Object) this, packet);
    }
}
