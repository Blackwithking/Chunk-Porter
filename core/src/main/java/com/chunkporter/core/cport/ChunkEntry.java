package com.chunkporter.core.cport;

import java.util.Objects;

import com.chunkporter.core.nbt.NbtCompound;

/**
 * One chunk column inside a cport container: its chunk coordinates (absolute or
 * offset, per the header's {@code CoordMode}) and its chunk data compound in the
 * canonical 1.18-style Anvil chunk format (see {@code docs/cport-format.md} §7).
 * Immutable value object with deep equality on {@code data}.
 */
public final class ChunkEntry {

    private final int x;
    private final int z;
    private final NbtCompound data;

    public ChunkEntry(int x, int z, NbtCompound data) {
        this.x = x;
        this.z = z;
        this.data = Objects.requireNonNull(data, "data");
    }

    public int x() {
        return x;
    }

    public int z() {
        return z;
    }

    public NbtCompound data() {
        return data;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ChunkEntry)) {
            return false;
        }
        ChunkEntry e = (ChunkEntry) o;
        return x == e.x && z == e.z && data.equals(e.data);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * x + z) + data.hashCode();
    }

    @Override
    public String toString() {
        return "ChunkEntry(" + x + ", " + z + ", " + data + ")";
    }
}
