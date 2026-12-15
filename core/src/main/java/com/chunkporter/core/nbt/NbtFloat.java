package com.chunkporter.core.nbt;

/** TAG_Float: an IEEE 754 single-precision float. */
public final class NbtFloat extends NbtTag {

    private final float value;

    public NbtFloat(float value) {
        this.value = value;
    }

    public float value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.FLOAT;
    }

    @Override
    public boolean equals(Object o) {
        // Float.compare treats +0.0/-0.0 and NaN consistently with the wire form.
        return o instanceof NbtFloat && Float.compare(((NbtFloat) o).value, value) == 0;
    }

    @Override
    public int hashCode() {
        return Float.floatToIntBits(value);
    }

    @Override
    public String toString() {
        return "Float(" + value + "f)";
    }
}
