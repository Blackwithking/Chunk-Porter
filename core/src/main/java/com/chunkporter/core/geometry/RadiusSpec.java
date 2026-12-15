package com.chunkporter.core.geometry;

import java.util.ArrayList;
import java.util.List;

/**
 * Square selection of chunk columns: every chunk whose coordinates lie within
 * {@code r} chunks (inclusive) of a center chunk — a square of side
 * {@code 2r + 1}.
 */
public final class RadiusSpec implements RangeSpec {

    private final int centerChunkX;
    private final int centerChunkZ;
    private final int r;

    /**
     * @param centerChunkX center chunk X
     * @param centerChunkZ center center chunk Z
     * @param r            radius in chunks, must be {@code >= 0}
     * @throws IllegalArgumentException if {@code r < 0}; the message names the
     *         offending value
     */
    public RadiusSpec(int centerChunkX, int centerChunkZ, int r) {
        if (r < 0) {
            throw new IllegalArgumentException(
                    "radius r must be >= 0 but was r=" + r);
        }
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        this.r = r;
    }

    public int centerChunkX() {
        return centerChunkX;
    }

    public int centerChunkZ() {
        return centerChunkZ;
    }

    public int r() {
        return r;
    }

    @Override
    public List<ChunkPos> enumChunks() {
        long side = 2L * (long) r + 1L;
        RangeSpecs.requireEnumSize(side * side);
        int minChunkX = centerChunkX - r;
        int maxChunkX = centerChunkX + r;
        int minChunkZ = centerChunkZ - r;
        int maxChunkZ = centerChunkZ + r;
        List<ChunkPos> out = new ArrayList<ChunkPos>();
        // Deterministic order: ascending z, then ascending x.
        for (int z = minChunkZ; z <= maxChunkZ; z++) {
            for (int x = minChunkX; x <= maxChunkX; x++) {
                out.add(new ChunkPos(x, z));
            }
        }
        return out;
    }

    @Override
    public boolean contains(ChunkPos pos) {
        long dx = (long) pos.chunkX() - (long) centerChunkX;
        long dz = (long) pos.chunkZ() - (long) centerChunkZ;
        return dx >= -r && dx <= r && dz >= -r && dz <= r;
    }

    @Override
    public String toString() {
        return "RadiusSpec[center=(" + centerChunkX + "," + centerChunkZ
                + "), r=" + r + "]";
    }
}
