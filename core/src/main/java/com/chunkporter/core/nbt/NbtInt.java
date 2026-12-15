package com.chunkporter.core.nbt;

/** TAG_Int: a signed 32-bit integer. */
public final class NbtInt extends NbtTag {

    private final int value;

    public NbtInt(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.INT;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtInt && ((NbtInt) o).value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return "Int(" + value + ")";
    }
}
