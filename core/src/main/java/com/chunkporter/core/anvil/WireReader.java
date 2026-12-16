package com.chunkporter.core.anvil;

import com.chunkporter.core.cport.CportFormatException;

/**
 * Minimal big-endian reader over the raw section bytes of a 1.20.1 chunk packet.
 *
 * <p>This is deliberately not {@link java.io.DataInputStream}: the chunk packet
 * payload is an in-memory {@code byte[]} with no stream semantics, and every
 * underflow must surface as the checked {@link CportFormatException} that names the
 * violation (a truncated section must never yield a partial chunk).</p>
 */
public final class WireReader {

    private final byte[] data;
    private int position;

    public WireReader(byte[] data) {
        if (data == null) {
            throw new IllegalArgumentException("data must not be null");
        }
        this.data = data;
    }

    /** Current read offset from the start of the payload. */
    public int position() {
        return position;
    }

    /** Number of bytes left after the current offset. */
    public int remaining() {
        return data.length - position;
    }

    public boolean hasRemaining() {
        return position < data.length;
    }

    public int readUnsignedByte() throws CportFormatException {
        require(1, "unsigned byte");
        return data[position++] & 0xFF;
    }

    public int readUnsignedShort() throws CportFormatException {
        require(2, "unsigned short");
        int value = ((data[position] & 0xFF) << 8) | (data[position + 1] & 0xFF);
        position += 2;
        return value;
    }

    public int readInt() throws CportFormatException {
        require(4, "int");
        int value = ((data[position] & 0xFF) << 24)
                | ((data[position + 1] & 0xFF) << 16)
                | ((data[position + 2] & 0xFF) << 8)
                | (data[position + 3] & 0xFF);
        position += 4;
        return value;
    }

    public long readLong() throws CportFormatException {
        require(8, "long");
        long value = ((long) (data[position] & 0xFF) << 56)
                | ((long) (data[position + 1] & 0xFF) << 48)
                | ((long) (data[position + 2] & 0xFF) << 40)
                | ((long) (data[position + 3] & 0xFF) << 32)
                | ((long) (data[position + 4] & 0xFF) << 24)
                | ((long) (data[position + 5] & 0xFF) << 16)
                | ((long) (data[position + 6] & 0xFF) << 8)
                | (long) (data[position + 7] & 0xFF);
        position += 8;
        return value;
    }

    /**
     * Reads a LEB128 VarInt (Minecraft {@code FriendlyByteBuf.readVarInt} shape):
     * at most five bytes, little-endian groups of seven bits. The returned int may be
     * negative for a five-byte encoding; callers that need a registry id or a length
     * validate that it is non-negative.
     */
    public int readVarInt() throws CportFormatException {
        int result = 0;
        int shift = 0;
        while (true) {
            if (shift >= 35) {
                throw new CportFormatException(
                        "VarInt at offset " + position + " is longer than 5 bytes");
            }
            int b = readUnsignedByte();
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
            shift += 7;
        }
    }

    /** Reads {@code count} bytes (a defensive copy). */
    public byte[] readBytes(int count) throws CportFormatException {
        if (count < 0) {
            throw new CportFormatException("negative byte count: " + count);
        }
        require(count, count + " byte(s)");
        byte[] out = new byte[count];
        System.arraycopy(data, position, out, 0, count);
        position += count;
        return out;
    }

    /** True when every byte from the current offset to the end is zero. */
    public boolean remainingBytesAreZero() {
        for (int i = position; i < data.length; i++) {
            if (data[i] != 0) {
                return false;
            }
        }
        return true;
    }

    private void require(int count, String what) throws CportFormatException {
        if (count > data.length - position) {
            throw new CportFormatException("truncated section bytes: need " + count
                    + " byte(s) for " + what + " at offset " + position
                    + " but only " + (data.length - position) + " remain");
        }
    }
}
