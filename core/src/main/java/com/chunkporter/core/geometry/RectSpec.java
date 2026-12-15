package com.chunkporter.core.geometry;

import java.util.ArrayList;
import java.util.List;

/**
 * Rectangle selection given as the <em>block</em> coordinates of two opposite
 * corners. Corner order does not matter; the range is normalized to
 * {@code (minX, minZ) .. (maxX, maxZ)} before conversion.
 *
 * <p>Block bounds are widened outward to whole chunks using floor division by
 * 16: {@code minChunkX = Math.floorDiv(minX, 16)},
 * {@code maxChunkX = Math.floorDiv(maxX, 16)}. Floor division (not {@code /})
 * is required so negative coordinates land in the correct chunk; a block
 * coordinate exactly on a chunk boundary belongs to the chunk it starts
 * (e.g. block 16 → chunk 1, block -1 → chunk -1).</p>
 */
public final class RectSpec implements RangeSpec {

    private static final int BLOCKS_PER_CHUNK = 16;

    private final int minX;
    private final int minZ;
    private final int maxX;
    private final int maxZ;
    private final int minChunkX;
    private final int minChunkZ;
    private final int maxChunkX;
    private final int maxChunkZ;

    /**
     * @param x1 block X of one corner
     * @param z1 block Z of one corner
     * @param x2 block X of the opposite corner
     * @param z2 block Z of the opposite corner
     */
    public RectSpec(int x1, int z1, int x2, int z2) {
        this.minX = Math.min(x1, x2);
        this.minZ = Math.min(z1, z2);
        this.maxX = Math.max(x1, x2);
        this.maxZ = Math.max(z1, z2);
        this.minChunkX = Math.floorDiv(this.minX, BLOCKS_PER_CHUNK);
        this.minChunkZ = Math.floorDiv(this.minZ, BLOCKS_PER_CHUNK);
        this.maxChunkX = Math.floorDiv(this.maxX, BLOCKS_PER_CHUNK);
        this.maxChunkZ = Math.floorDiv(this.maxZ, BLOCKS_PER_CHUNK);
    }

    /**
     * Spec directly over chunk bounds. Converted to the exact block bounds of
     * the covered region ({@code chunk * 16 .. chunk * 16 + 15}), which
     * round-trips through floor division for negative chunks as well.
     */
    static RectSpec fromChunkBounds(int minCX, int minCZ, int maxCX, int maxCZ) {
        int loX = Math.min(minCX, maxCX);
        int loZ = Math.min(minCZ, maxCZ);
        int hiX = Math.max(minCX, maxCX);
        int hiZ = Math.max(minCZ, maxCZ);
        return new RectSpec(loX * BLOCKS_PER_CHUNK, loZ * BLOCKS_PER_CHUNK,
                hiX * BLOCKS_PER_CHUNK + BLOCKS_PER_CHUNK - 1,
                hiZ * BLOCKS_PER_CHUNK + BLOCKS_PER_CHUNK - 1);
    }

    /** Raw block bound (inclusive), smallest X. */
    public int minX() {
        return minX;
    }

    /** Raw block bound (inclusive), smallest Z. */
    public int minZ() {
        return minZ;
    }

    /** Raw block bound (inclusive), largest X. */
    public int maxX() {
        return maxX;
    }

    /** Raw block bound (inclusive), largest Z. */
    public int maxZ() {
        return maxZ;
    }

    /** Smallest covered chunk X (inclusive). */
    public int minChunkX() {
        return minChunkX;
    }

    /** Smallest covered chunk Z (inclusive). */
    public int minChunkZ() {
        return minChunkZ;
    }

    /** Largest covered chunk X (inclusive). */
    public int maxChunkX() {
        return maxChunkX;
    }

    /** Largest covered chunk Z (inclusive). */
    public int maxChunkZ() {
        return maxChunkZ;
    }

    @Override
    public List<ChunkPos> enumChunks() {
        long width = (long) maxChunkX - (long) minChunkX + 1L;
        long height = (long) maxChunkZ - (long) minChunkZ + 1L;
        RangeSpecs.requireEnumSize(width * height);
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
        return pos.chunkX() >= minChunkX && pos.chunkX() <= maxChunkX
                && pos.chunkZ() >= minChunkZ && pos.chunkZ() <= maxChunkZ;
    }

    @Override
    public String toString() {
        return "RectSpec[blocks=(" + minX + "," + minZ + ")-(" + maxX + ","
                + maxZ + "), chunks=(" + minChunkX + "," + minChunkZ + ")-("
                + maxChunkX + "," + maxChunkZ + ")]";
    }
}
