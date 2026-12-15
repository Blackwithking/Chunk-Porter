package com.chunkporter.core.nbt;

import java.util.Arrays;
import java.util.Objects;

/**
 * TAG_Int_Array: a length-prefixed array of signed 32-bit integers. Defensive value
 * object: the array is copied on construction and on every access.
 */
public final class NbtIntArray extends NbtTag {

    private final int[] value;

    public NbtIntArray(int[] value) {
        Objects.requireNonNull(value, "value");
        this.value = value.clone();
    }

    /** Returns a copy of the array; callers can never mutate the tag's state. */
    public int[] value() {
        return value.clone();
    }

    public int length() {
        return value.length;
    }

    @Override
    public NbtType type() {
        return NbtType.INT_ARRAY;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtIntArray && Arrays.equals(((NbtIntArray) o).value, value);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(value);
    }

    @Override
    public String toString() {
        return "IntArray(" + value.length + " ints)";
    }
}
