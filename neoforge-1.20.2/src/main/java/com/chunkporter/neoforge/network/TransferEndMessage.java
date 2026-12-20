package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: closes the stream and echoes the announced SHA-256. */
public final class TransferEndMessage implements CustomPacketPayload {

    public static final Type<TransferEndMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("chunkporter", "end"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransferEndMessage> STREAM_CODEC =
            CustomPacketPayload.codec(TransferEndMessage::encode, TransferEndMessage::decode);

    private final TransferFrame frame;

    public TransferEndMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.END);
    }

    public TransferFrame frame() {
        return frame;
    }

    @Override
    public Type<TransferEndMessage> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferEndMessage decode(FriendlyByteBuf buffer) {
        return new TransferEndMessage(FrameMessages.read(buffer, TransferFrame.Kind.END));
    }
}
