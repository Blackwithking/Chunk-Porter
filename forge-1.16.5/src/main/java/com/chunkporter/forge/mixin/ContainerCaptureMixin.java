package com.chunkporter.forge.mixin;

import com.chunkporter.forge.container.ContainerCaptureManager;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SChunkDataPacket;
import net.minecraft.network.play.server.SCloseWindowPacket;
import net.minecraft.network.play.server.SMultiBlockChangePacket;
import net.minecraft.network.play.server.SOpenWindowPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.network.play.server.SUpdateTileEntityPacket;
import net.minecraft.network.play.server.SWindowItemsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the client-side container packets that carry block-entity content,
 * and the packets that invalidate previously captured content (1.14.4).
 *
 * <p>Every injector runs at {@code HEAD}, before vanilla applies the packet,
 * and only reads the packet (item stacks are taken from the packet itself, the
 * slot layout from the already-open menu). No vanilla method is rewritten,
 * cancelled or redirected: if the container capture layer throws,
 * {@link ContainerCaptureManager} swallows and logs the failure, so the
 * network thread keeps its original behaviour. The chunk packets are hooked
 * here a second time, read-only, purely for mark invalidation.</p>
 *
 * <p>Hooked signatures (1.14.4 official mappings, SRG in parentheses — verified
 * with {@code javap} against {@code forge-1.14.4-28.2.28-srg.jar}):</p>
 * <pre>
 * handleOpenScreen(SOpenWindowPacket)               func_217272_a
 * handleContainerContent(SWindowItemsPacket)         func_147241_a
 * handleContainerSetSlot(SSetSlotPacket)             func_147266_a
 * handleContainerClose(SCloseWindowPacket)           func_147276_a
 * handleLevelChunk(SChunkDataPacket)                 func_147263_a
 * handleBlockUpdate(SChangeBlockPacket)              func_147234_a
 * handleChunkBlocksUpdate(SMultiBlockChangePacket)   func_147287_a
 * handleBlockEntityData(SUpdateTileEntityPacket)     func_147273_a
 * </pre>
 */
@Mixin(ClientPlayNetHandler.class)
public class ContainerCaptureMixin {

    // --------------------------------------------------------------- capture

    @Inject(method = "handleOpenScreen", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onOpenScreen(SOpenWindowPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onOpenScreen((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleContainerContent", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerContent(SWindowItemsPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerContent((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerSetSlot(SSetSlotPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerSetSlot((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleContainerClose", at = @At("HEAD"), cancellable = false)
    private void chunkporter$onContainerClose(SCloseWindowPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onContainerClose(packet);
    }

    // ---------------------------------------------------------- invalidation

    @Inject(method = "handleLevelChunk", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnNewBaseline(SChunkDataPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onLevelChunk((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnBlockUpdate(SChangeBlockPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onBlockUpdate((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnSectionBlocks(SMultiBlockChangePacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onSectionBlocksUpdate((ClientPlayNetHandler) (Object) this, packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = false)
    private void chunkporter$invalidateOnBlockEntityData(SUpdateTileEntityPacket packet, CallbackInfo ci) {
        ContainerCaptureManager.get().onBlockEntityData((ClientPlayNetHandler) (Object) this, packet);
    }
}
