package com.chunkporter.forge.network;

import net.minecraft.network.PacketBuffer;

/**
 * Client to server: the data frame with this index has been written to the part
 * file. Acks drive the server's eight-frame window.
 */
public final class TransferAckMessage {

    private final int index;

    public TransferAckMessage(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("ack index must be >= 0");
        }
        this.index = index;
    }

    public int index() {
        return index;
    }

    public void encode(PacketBuffer buffer) {
        buffer.writeVarInt(index);
    }

    public static TransferAckMessage decode(PacketBuffer buffer) {
        return new TransferAckMessage(buffer.readVarInt());
    }
}
