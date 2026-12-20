package com.chunkporter.forge.network;

import net.minecraft.network.FriendlyByteBuf;

/** Server to client: the transfer is dead (timeout or I/O failure); drop the part file. */
public final class TransferAbortMessage {

    private static final int MAX_REASON_LENGTH = 256;

    private final String reason;

    public TransferAbortMessage(String reason) {
        this.reason = reason == null || reason.isEmpty() ? "unknown" : reason;
    }

    public String reason() {
        return reason;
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
