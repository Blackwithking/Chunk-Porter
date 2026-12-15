package com.chunkporter.core.nbt;

/** TAG_Byte: a signed 8-bit integer. */
public final class NbtByte extends NbtTag {

    private final byte value;

    public NbtByte(byte value) {
        this.value = value;
    }

    public byte value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.BYTE;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtByte && ((NbtByte) o).value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }

    @Override
    public String toString() {
        return "Byte(" + value + ")";
    }
}
