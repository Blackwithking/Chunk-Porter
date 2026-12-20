package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: one ordered data frame (at most 32 KiB of raw payload). */
public final class TransferDataMessage implements CustomPacketPayload {

    public static final Type<TransferDataMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("chunkporter", "data"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransferDataMessage> STREAM_CODEC =
            CustomPacketPayload.codec(TransferDataMessage::encode, TransferDataMessage::decode);

    private final TransferFrame frame;

    public TransferDataMessage(TransferFrame frame) {
        this.frame = FrameMessages.require(frame, TransferFrame.Kind.DATA);
    }

    public TransferFrame frame() {
        return frame;
    }

    @Override
    public Type<TransferDataMessage> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeByteArray(frame.encode());
    }

    public static TransferDataMessage decode(FriendlyByteBuf buffer) {
        return new TransferDataMessage(FrameMessages.read(buffer, TransferFrame.Kind.DATA));
    }
}
