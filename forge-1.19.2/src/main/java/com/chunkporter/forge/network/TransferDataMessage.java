package com.chunkporter.forge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;

/** Server to client: one ordered data frame (at most 32 KiB of raw payload). */
public final class TransferDataMessage {

    private final TransferFrame frame;

    public TransferDataMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.DATA);
    }

    public TransferFrame frame() {
        return frame;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferDataMessage decode(FriendlyByteBuf buffer) {
        return new TransferDataMessage(FrameMessages.read(buffer, TransferFrame.Kind.DATA));
    }
}
