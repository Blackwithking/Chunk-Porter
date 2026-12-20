package com.chunkporter.neoforge.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: the transfer is dead (timeout or I/O failure); drop the part file. */
public final class TransferAbortMessage implements CustomPacketPayload {

    public static final Type<TransferAbortMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("chunkporter", "transfer_abort"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransferAbortMessage> STREAM_CODEC =
            CustomPacketPayload.codec(TransferAbortMessage::encode, TransferAbortMessage::decode);

    private static final int MAX_REASON_LENGTH = 256;

    private final String reason;

    public TransferAbortMessage(String reason) {
        this.reason = reason == null || reason.isEmpty() ? "unknown" : reason;
    }

    public String reason() {
        return reason;
    }

    @Override
    public Type<TransferAbortMessage> type() {
        return TYPE;
    }

    public void encode(FriendlyByteBuf buffer) {
        String trimmed = reason.length() > MAX_REASON_LENGTH
                ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        buffer.writeUtf(trimmed, MAX_REASON_LENGTH);
    }

    public static TransferAbortMessage decode(FriendlyByteBuf buffer) {
        return new TransferAbortMessage(buffer.readUtf(MAX_REASON_LENGTH));
    }
}
