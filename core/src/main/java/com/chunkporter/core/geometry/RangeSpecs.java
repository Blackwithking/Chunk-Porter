package com.chunkporter.core.geometry;

/**
 * Factory for {@link RangeSpec} implementations. The API is intentionally
 * small: radius squares and block-coordinate rectangles cover the mod's UI.
 */
public final class RangeSpecs {

    private RangeSpecs() {
    }

    /**
     * Square of side {@code 2r + 1} chunks centered on the given chunk.
     *
     * @throws IllegalArgumentException if {@code r < 0}
     */
    public static RadiusSpec radius(int centerChunkX, int centerChunkZ, int r) {
        return new RadiusSpec(centerChunkX, centerChunkZ, r);
    }

    /**
     * Rectangle from the block coordinates of two opposite corners; corner
     * order is irrelevant. Chunk bounds are floor-divided by 16, so negative
     * coordinates and exact chunk boundaries resolve correctly.
     */
    public static RectSpec rect(int x1, int z1, int x2, int z2) {
        return new RectSpec(x1, z1, x2, z2);
    }

    /**
     * Rectangle over explicit chunk bounds (inclusive, either corner order).
     */
    public static RectSpec fromChunkBounds(int minChunkX, int minChunkZ,
                                           int maxChunkX, int maxChunkZ) {
        return RectSpec.fromChunkBounds(minChunkX, minChunkZ,
                maxChunkX, maxChunkZ);
    }

    /**
     * Shared {@link RangeSpec#enumChunks()} size guard. Uses {@code long}
     * math so the multiplication itself can never overflow {@code int}.
     *
     * @throws IllegalStateException above {@link RangeSpec#MAX_ENUMERABLE_CHUNKS}
     */
    static void requireEnumSize(long chunkCount) {
        if (chunkCount > RangeSpec.MAX_ENUMERABLE_CHUNKS) {
            throw new IllegalStateException(
                    "chunk enumeration of " + chunkCount
                            + " exceeds limit of "
                            + RangeSpec.MAX_ENUMERABLE_CHUNKS + " chunks");
        }
    }
}
