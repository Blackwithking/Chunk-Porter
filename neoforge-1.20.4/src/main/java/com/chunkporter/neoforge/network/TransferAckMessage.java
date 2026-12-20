package com.chunkporter.neoforge.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: the data frame with this index has been written to the part
 * file. Acks drive the server's eight-frame window.
 */
public final class TransferAckMessage implements CustomPacketPayload {

    public static final ResourceLocation ID = new ResourceLocation("chunkporter", "transfer_ack");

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

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(index);
    }

    public static TransferAckMessage decode(FriendlyByteBuf buffer) {
        return new TransferAckMessage(buffer.readVarInt());
    }
}
