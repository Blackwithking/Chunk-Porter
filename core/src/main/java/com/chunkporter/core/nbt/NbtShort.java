package com.chunkporter.core.nbt;

/** TAG_Short: a signed 16-bit integer. */
public final class NbtShort extends NbtTag {

    private final short value;

    public NbtShort(short value) {
        this.value = value;
    }

    public short value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.SHORT;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtShort && ((NbtShort) o).value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return "Short(" + value + ")";
    }
}
