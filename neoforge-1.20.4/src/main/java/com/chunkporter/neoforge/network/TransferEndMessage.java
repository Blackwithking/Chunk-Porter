package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: no more frames follow, verify and publish the file. */
public final class TransferEndMessage implements CustomPacketPayload {

    public static final ResourceLocation ID = new ResourceLocation("chunkporter", "end");

    private final TransferFrame frame;

    public TransferEndMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.END);
    }

    public TransferFrame frame() {
        return frame;
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferEndMessage decode(FriendlyByteBuf buffer) {
        return new TransferEndMessage(FrameMessages.read(buffer, TransferFrame.Kind.END));
    }
}
