package com.chunkporter.forge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.PacketBuffer;

/** Server to client: closes the stream and echoes the announced SHA-256. */
public final class TransferEndMessage {

    private final TransferFrame frame;

    public TransferEndMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.END);
    }

    public TransferFrame frame() {
        return frame;
    }

    public void encode(PacketBuffer buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferEndMessage decode(PacketBuffer buffer) {
        return new TransferEndMessage(FrameMessages.read(buffer, TransferFrame.Kind.END));
    }
}
