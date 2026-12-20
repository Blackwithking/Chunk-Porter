package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: announces file name, frame count, size and SHA-256. */
public final class TransferHeaderMessage implements CustomPacketPayload {

    public static final Type<TransferHeaderMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("chunkporter", "header"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransferHeaderMessage> STREAM_CODEC =
            CustomPacketPayload.codec(TransferHeaderMessage::encode, TransferHeaderMessage::decode);

    private final TransferFrame frame;

    public TransferHeaderMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.HEADER);
    }

    public TransferFrame frame() {
        return frame;
    }

    @Override
    public Type<TransferHeaderMessage> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferHeaderMessage decode(FriendlyByteBuf buffer) {
        return new TransferHeaderMessage(FrameMessages.read(buffer, TransferFrame.Kind.HEADER));
    }
}
