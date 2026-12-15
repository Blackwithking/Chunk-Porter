package com.chunkporter.core.nbt;

import java.util.Arrays;
import java.util.Objects;

/**
 * TAG_Byte_Array: a length-prefixed array of signed bytes. Defensive value object:
 * the array is copied on construction and on every access, so the tag is deeply
 * immutable and safe to share.
 */
public final class NbtByteArray extends NbtTag {

    private final byte[] value;

    public NbtByteArray(byte[] value) {
        Objects.requireNonNull(value, "value");
        this.value = value.clone();
    }

    /** Returns a copy of the array; callers can never mutate the tag's state. */
    public byte[] value() {
        return value.clone();
    }

    public int length() {
        return value.length;
    }

    @Override
    public NbtType type() {
        return NbtType.BYTE_ARRAY;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtByteArray && Arrays.equals(((NbtByteArray) o).value, value);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(value);
    }

    @Override
    public String toString() {
        return "ByteArray(" + value.length + " bytes)";
    }
}
