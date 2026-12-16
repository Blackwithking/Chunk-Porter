package com.chunkporter.core.geometry;

/**
 * Chunk-count ceiling for a server-side export, with the arithmetic kept independent
 * of {@link RangeSpec#enumChunks()} so an over-cap request is rejected <em>before</em>
 * any chunk list is allocated.
 *
 * <p>Counts are computed with {@code long} math, so an extreme radius or a rectangle
 * spanning most of the coordinate space cannot overflow into a false "allowed" answer.
 * The default ceiling ({@value #DEFAULT_MAX_CHUNKS} chunks) is a 64x64 area — large
 * enough for a big base, small enough that one command cannot hang the server.</p>
 */
public final class ExportCap {

    /** Default ceiling: 64x64 chunks. */
    public static final int DEFAULT_MAX_CHUNKS = 64 * 64;

    /** The server config key that overrides the ceiling. */
    public static final String CONFIG_KEY = "maxExportChunks";

    private final int maxChunks;

    /**
     * @param maxChunks positive chunk ceiling
     * @throws IllegalArgumentException if {@code maxChunks < 1}
     */
    public ExportCap(int maxChunks) {
        if (maxChunks < 1) {
            throw new IllegalArgumentException("maxChunks must be >= 1 but was " + maxChunks);
        }
        this.maxChunks = maxChunks;
    }

    public int maxChunks() {
        return maxChunks;
    }

    /** Number of chunks covered by a radius square: {@code (2r + 1)^2}. */
    public static long radiusChunkCount(int radius) {
        if (radius < 0) {
            throw new IllegalArgumentException("radius must be >= 0 but was " + radius);
        }
        long side = 2L * (long) radius + 1L;
        return saturatedMultiply(side, side);
    }

    /** Number of chunks covered by a chunk-coordinate rectangle (either corner order). */
    public static long rectChunkCount(int x1, int z1, int x2, int z2) {
        long width = (long) Math.max(x1, x2) - (long) Math.min(x1, x2) + 1L;
        long height = (long) Math.max(z1, z2) - (long) Math.min(z1, z2) + 1L;
        return saturatedMultiply(width, height);
    }

    /**
     * {@code a * b}, saturating at {@link Long#MAX_VALUE} instead of wrapping: an
     * absurd range must never wrap into a small number that looks allowed.
     */
    private static long saturatedMultiply(long a, long b) {
        try {
            return Math.multiplyExact(a, b);
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }

    /** Whether {@code chunkCount} fits under this ceiling. */
    public boolean allows(long chunkCount) {
        return chunkCount >= 0 && chunkCount <= maxChunks;
    }

    /**
     * The operator-facing violation text, or {@code null} when the range fits.
     *
     * <p>The message intentionally names both the actual count and the current limit,
     * plus the config key that raises it, so an admin can act on it without reading
     * the source.</p>
     *
     * @param chunkCount number of chunks the requested range covers
     * @param rangeText  human-readable range, e.g. {@code "radius 40 around chunk 3,4"}
     */
    public String violation(long chunkCount, String rangeText) {
        if (chunkCount < 0) {
            throw new IllegalArgumentException("chunkCount must be >= 0 but was " + chunkCount);
        }
        if (allows(chunkCount)) {
            return null;
        }
        return "export of " + rangeText + " covers " + chunkCount
                + " chunks, over the current limit of " + maxChunks
                + " chunks (config key '" + CONFIG_KEY + "' in chunkporter-server.toml)";
    }
}
