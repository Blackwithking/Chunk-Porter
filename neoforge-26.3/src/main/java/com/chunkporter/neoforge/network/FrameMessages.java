package com.chunkporter.neoforge.network;

import com.chunkporter.core.transfer.TransferException;
import com.chunkporter.core.transfer.TransferFrame;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Small helpers shared by the five channel messages: every message carries one
 * {@link TransferFrame} in its transport-independent wire form, so the channel
 * never re-implements the protocol.
 */
final class FrameMessages {

    private FrameMessages() {
    }

    static TransferFrame read(FriendlyByteBuf buffer, TransferFrame.Kind expected) {
        byte[] bytes = buffer.readByteArray(TransferFrame.MAX_ENCODED_BYTES);
        TransferFrame frame;
        try {
            frame = TransferFrame.decode(bytes);
        } catch (TransferException e) {
            // The decoder runs on the network thread; a malformed frame must not
            // escape as a checked exception. The channel handler logs and ignores it.
            throw new IllegalArgumentException("malformed transfer frame: " + e.getMessage(), e);
        }
        if (frame.kind() != expected) {
            throw new IllegalArgumentException("expected a " + expected
                    + " frame but received " + frame.kind());
        }
        return frame;
    }

    static TransferFrame require(TransferFrame frame, TransferFrame.Kind expected) {
        if (frame == null || frame.kind() != expected) {
            throw new IllegalArgumentException("expected a " + expected + " frame");
        }
        return frame;
    }
}
