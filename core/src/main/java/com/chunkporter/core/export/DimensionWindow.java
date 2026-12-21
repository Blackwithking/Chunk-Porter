package com.chunkporter.core.export;

import java.util.Objects;

/**
 * The section window of a 1.20.1 dimension: its lowest section {@code Y} and the
 * number of sections in its height.
 *
 * <p>The capture layer records only the dimension id inside a {@link
 * com.chunkporter.core.capture.CapturedChunk} baseline; the parser needs the
 * window to decode the raw section payload. The mapping lives here, in one
 * place, so every chunk of an export is parsed with the same window:</p>
 *
 * <ul>
 *   <li>{@code minecraft:overworld} - 24 sections, lowest section {@code -4}
 *       (height 384, {@code Y = -64..319});</li>
 *   <li>every other dimension (nether, end, modded) - 16 sections, lowest
 *       section {@code 0} (height 256).</li>
 * </ul>
 *
 * <p>Pure Java, Minecraft-free and unit-testable.</p>
 */
public final class DimensionWindow {

    /** The 1.20.1 overworld window ({@code minSectionY = -4}, 24 sections). */
    public static final DimensionWindow OVERWORLD = new DimensionWindow(-4, 24);

    /** The window shared by the nether, the end and everything else ({@code 0}, 16). */
    public static final DimensionWindow STANDARD = new DimensionWindow(0, 16);

    private static final String OVERWORLD_ID = "minecraft:overworld";

    private final int minSectionY;
    private final int sectionCount;

    private DimensionWindow(int minSectionY, int sectionCount) {
        this.minSectionY = minSectionY;
        this.sectionCount = sectionCount;
    }

    /**
     * The window for a namespaced dimension id. Only the overworld has the
     * 384-block window; every other dimension uses the 256-block window.
     *
     * @param dimensionId namespaced dimension id, e.g. {@code "minecraft:overworld"}
     * @throws NullPointerException when {@code dimensionId} is {@code null}
     */
    public static DimensionWindow of(String dimensionId) {
        Objects.requireNonNull(dimensionId, "dimensionId");
        return OVERWORLD_ID.equals(dimensionId) ? OVERWORLD : STANDARD;
    }

    /**
     * The window of a live dimension: its lowest section {@code Y} and its
     * section count (e.g. from the running level's height accessor). Modded
     * dimensions can use other heights than the vanilla 256/384 layouts, so
     * exporters derive the window from the live world instead of assuming one.
     *
     * @param minSectionY lowest section Y of the dimension
     * @param sectionCount number of sections in the dimension height
     * @throws IllegalArgumentException when {@code sectionCount} is not positive
     */
    public static DimensionWindow of(int minSectionY, int sectionCount) {
        if (sectionCount <= 0) {
            throw new IllegalArgumentException("sectionCount must be positive: " + sectionCount);
        }
        return new DimensionWindow(minSectionY, sectionCount);
    }

    /** Lowest section {@code Y} of the dimension (overworld {@code -4}). */
    public int minSectionY() {
        return minSectionY;
    }

    /** Number of sections in the dimension height (overworld 24). */
    public int sectionCount() {
        return sectionCount;
    }

    @Override
    public String toString() {
        return "DimensionWindow[minSectionY=" + minSectionY
                + ", sectionCount=" + sectionCount + "]";
    }
}
