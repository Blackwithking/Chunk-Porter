package com.chunkporter.core.geometry;

/**
 * Immutable chunk coordinate pair.
 *
 * <p>Coordinates are chunk-aligned (one unit = 16x16 blocks), not block
 * coordinates. In core there is no Minecraft class available, so this is the
 * platform-independent stand-in.</p>
 */
public final class ChunkPos {

    private final int x;
    private final int z;

    public ChunkPos(int x, int z) {
        this.x = x;
        this.z = z;
    }

    /** Chunk column X coordinate. */
    public int chunkX() {
        return x;
    }

    /** Chunk column Z coordinate. */
    public int chunkZ() {
        return z;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ChunkPos)) {
            return false;
        }
        ChunkPos other = (ChunkPos) o;
        return x == other.x && z == other.z;
    }

    @Override
    public int hashCode() {
        return 31 * x + z;
    }

    /** Minecraft convention: {@code "x,z"}. */
    @Override
    public String toString() {
        return x + "," + z;
    }
}
