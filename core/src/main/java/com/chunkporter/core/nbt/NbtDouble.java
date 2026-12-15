package com.chunkporter.core.nbt;

/** TAG_Double: an IEEE 754 double-precision float. */
public final class NbtDouble extends NbtTag {

    private final double value;

    public NbtDouble(double value) {
        this.value = value;
    }

    public double value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.DOUBLE;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtDouble && Double.compare(((NbtDouble) o).value, value) == 0;
    }

    @Override
    public int hashCode() {
        long bits = Double.doubleToLongBits(value);
        return (int) (bits ^ (bits >>> 32));
    }

    @Override
    public String toString() {
        return "Double(" + value + "d)";
    }
}
