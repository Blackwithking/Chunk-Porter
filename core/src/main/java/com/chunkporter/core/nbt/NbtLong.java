package com.chunkporter.core.nbt;

/** TAG_Long: a signed 64-bit integer. */
public final class NbtLong extends NbtTag {

    private final long value;

    public NbtLong(long value) {
        this.value = value;
    }

    public long value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.LONG;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtLong && ((NbtLong) o).value == value;
    }

    @Override
    public int hashCode() {
        return (int) (value ^ (value >>> 32));
    }

    @Override
    public String toString() {
        return "Long(" + value + "L)";
    }
}
