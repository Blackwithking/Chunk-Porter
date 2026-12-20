package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: announces file name, frame count, size and SHA-256. */
public final class TransferHeaderMessage implements CustomPacketPayload {

    public static final ResourceLocation ID = new ResourceLocation("chunkporter", "header");

    private final TransferFrame frame;

    public TransferHeaderMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.HEADER);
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

    public static TransferHeaderMessage decode(FriendlyByteBuf buffer) {
        return new TransferHeaderMessage(FrameMessages.read(buffer, TransferFrame.Kind.HEADER));
    }
}
