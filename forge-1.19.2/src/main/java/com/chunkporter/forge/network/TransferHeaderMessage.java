package com.chunkporter.forge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;

/** Server to client: announces file name, frame count, size and SHA-256. */
public final class TransferHeaderMessage {

    private final TransferFrame frame;

    public TransferHeaderMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.HEADER);
    }

    public TransferFrame frame() {
        return frame;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferHeaderMessage decode(FriendlyByteBuf buffer) {
        return new TransferHeaderMessage(FrameMessages.read(buffer, TransferFrame.Kind.HEADER));
    }
}
