package com.chunkporter.core.nbt;

import java.util.Arrays;
import java.util.Objects;

/**
 * TAG_Long_Array: a length-prefixed array of signed 64-bit integers. Defensive value
 * object: the array is copied on construction and on every access.
 */
public final class NbtLongArray extends NbtTag {

    private final long[] value;

    public NbtLongArray(long[] value) {
        Objects.requireNonNull(value, "value");
        this.value = value.clone();
    }

    /** Returns a copy of the array; callers can never mutate the tag's state. */
    public long[] value() {
        return value.clone();
    }

    public int length() {
        return value.length;
    }

    @Override
    public NbtType type() {
        return NbtType.LONG_ARRAY;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtLongArray && Arrays.equals(((NbtLongArray) o).value, value);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(value);
    }

    @Override
    public String toString() {
        return "LongArray(" + value.length + " longs)";
    }
}
