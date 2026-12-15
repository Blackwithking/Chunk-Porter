package com.chunkporter.core.nbt;

/**
 * The thirteen NBT wire tag types (including {@link #END}).
 *
 * <p>Wire ids are fixed by the NBT specification: 0..12. {@link #byId(int)} maps a
 * wire id to its type and returns {@code null} for any other value, which is how the
 * reader detects corrupt tag ids.</p>
 */
public enum NbtType {
    /** Terminator of compound payloads; also the element type of an empty list. */
    END((byte) 0),
    /** Signed 8-bit integer. */
    BYTE((byte) 1),
    /** Signed 16-bit integer, big-endian. */
    SHORT((byte) 2),
    /** Signed 32-bit integer, big-endian. */
    INT((byte) 3),
    /** Signed 64-bit integer, big-endian. */
    LONG((byte) 4),
    /** IEEE 754 single-precision float, big-endian. */
    FLOAT((byte) 5),
    /** IEEE 754 double-precision float, big-endian. */
    DOUBLE((byte) 6),
    /** Variable-length array of signed bytes, length-prefixed. */
    BYTE_ARRAY((byte) 7),
    /** Modified-UTF-8 string, unsigned 16-bit byte length prefix. */
    STRING((byte) 8),
    /** Homogeneous list of tags, element type + length prefixed. */
    LIST((byte) 9),
    /** Ordered collection of named tags, terminated by {@link #END}. */
    COMPOUND((byte) 10),
    /** Variable-length array of signed 32-bit integers, length-prefixed. */
    INT_ARRAY((byte) 11),
    /** Variable-length array of signed 64-bit integers, length-prefixed. */
    LONG_ARRAY((byte) 12);

    private static final NbtType[] WIRE_IDS = values();

    private final byte id;

    NbtType(byte id) {
        this.id = id;
    }

    /** The wire id of this type (0..12). */
    public byte id() {
        return id;
    }

    /**
     * Returns the type for a wire tag id, or {@code null} if the id is not a valid
     * NBT tag id (used by the reader to reject corrupt streams).
     */
    public static NbtType byId(int id) {
        if (id < 0 || id >= WIRE_IDS.length) {
            return null;
        }
        return WIRE_IDS[id];
    }
}
