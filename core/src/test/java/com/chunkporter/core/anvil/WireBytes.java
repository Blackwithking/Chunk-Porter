package com.chunkporter.core.anvil;

import java.io.ByteArrayOutputStream;

/** Tiny big-endian/VarInt byte builder for hand-crafted section payloads. */
final class WireBytes {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    WireBytes u8(int value) {
        out.write(value & 0xFF);
        return this;
    }

    WireBytes u16(int value) {
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
        return this;
    }

    WireBytes i32(int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
        return this;
    }

    WireBytes i64(long value) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            out.write((int) (value >>> shift) & 0xFF);
        }
        return this;
    }

    WireBytes varInt(int value) {
        int remaining = value;
        while ((remaining & ~0x7F) != 0) {
            out.write((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        out.write(remaining & 0x7F);
        return this;
    }

    WireBytes longs(long[] values) {
        for (long value : values) {
            i64(value);
        }
        return this;
    }

    byte[] bytes() {
        return out.toByteArray();
    }
}
