package com.chunkporter.core.nbt;

/** TAG_String: a modified-UTF-8 string ({@code DataInput.readUTF} semantics). */
public final class NbtString extends NbtTag {

    private final String value;

    public NbtString(String value) {
        this.value = java.util.Objects.requireNonNull(value, "value");
    }

    public String value() {
        return value;
    }

    @Override
    public NbtType type() {
        return NbtType.STRING;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtString && ((NbtString) o).value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "String(\"" + value + "\")";
    }
}
