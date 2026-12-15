package com.chunkporter.core.cport;

/**
 * The immutable, self-validating header of a cport container (see
 * {@code docs/cport-format.md} §2). All required strings must be non-null and
 * non-empty, {@code coordMode} must be a known value, and {@code radius} must be
 * non-negative; any violation throws {@link CportFormatException} at construction,
 * so a {@code CportHeader} can never carry invalid values.
 */
public final class CportHeader {

    /** The container format version this revision writes and reads. */
    public static final int FORMAT_VERSION = 1;

    /** {@code RangeMode}: square region around a center chunk. */
    public static final String RANGE_MODE_RADIUS = "radius";
    /** {@code RangeMode}: axis-aligned rectangle between two corners. */
    public static final String RANGE_MODE_RECT = "rect";
    /** {@code CoordMode}: chunk X/Z are absolute world coordinates. */
    public static final String COORD_MODE_ORIGINAL = "original";
    /** {@code CoordMode}: chunk X/Z are offsets from the range reference origin. */
    public static final String COORD_MODE_ORIGIN = "origin";

    private final String sourceMC;
    private final String sourceLoader;
    private final String modFingerprint;
    private final String dim;
    private final String rangeMode;
    private final String coordMode;
    private final int centerX;
    private final int centerZ;
    private final int radius;
    private final int x1;
    private final int z1;
    private final int x2;
    private final int z2;

    private CportHeader(String sourceMC, String sourceLoader, String modFingerprint, String dim,
                        String rangeMode, String coordMode,
                        int centerX, int centerZ, int radius,
                        int x1, int z1, int x2, int z2) {
        this.sourceMC = sourceMC;
        this.sourceLoader = sourceLoader;
        this.modFingerprint = modFingerprint;
        this.dim = dim;
        this.rangeMode = rangeMode;
        this.coordMode = coordMode;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = radius;
        this.x1 = x1;
        this.z1 = z1;
        this.x2 = x2;
        this.z2 = z2;
    }

    /**
     * Header for a radius-mode export: the square of chunks within {@code radius}
     * around ({@code centerX}, {@code centerZ}).
     */
    public static CportHeader radius(String sourceMC, String sourceLoader, String modFingerprint,
                                     String dim, int centerX, int centerZ, int radius, String coordMode)
            throws CportFormatException {
        requireText("SourceMC", sourceMC);
        requireText("SourceLoader", sourceLoader);
        requireText("ModFingerprint", modFingerprint);
        requireText("Dim", dim);
        requireCoordMode(coordMode);
        if (radius < 0) {
            throw new CportFormatException("Radius must be >= 0, found " + radius);
        }
        return new CportHeader(sourceMC, sourceLoader, modFingerprint, dim,
                RANGE_MODE_RADIUS, coordMode, centerX, centerZ, radius, 0, 0, 0, 0);
    }

    /**
     * Header for a rect-mode export: the axis-aligned rectangle spanned by corners
     * ({@code x1},{@code z1}) and ({@code x2},{@code z2}), in any order (the format
     * does not normalize corners; adapters compute min/max).
     */
    public static CportHeader rect(String sourceMC, String sourceLoader, String modFingerprint,
                                   String dim, int x1, int z1, int x2, int z2, String coordMode)
            throws CportFormatException {
        requireText("SourceMC", sourceMC);
        requireText("SourceLoader", sourceLoader);
        requireText("ModFingerprint", modFingerprint);
        requireText("Dim", dim);
        requireCoordMode(coordMode);
        return new CportHeader(sourceMC, sourceLoader, modFingerprint, dim,
                RANGE_MODE_RECT, coordMode, 0, 0, 0, x1, z1, x2, z2);
    }

    /** The container format version of this header; always {@link #FORMAT_VERSION}. */
    public int formatVersion() {
        return FORMAT_VERSION;
    }

    public String sourceMC() {
        return sourceMC;
    }

    public String sourceLoader() {
        return sourceLoader;
    }

    public String modFingerprint() {
        return modFingerprint;
    }

    /** Namespaced dimension id, e.g. {@code "minecraft:overworld"}. */
    public String dim() {
        return dim;
    }

    /** {@link #RANGE_MODE_RADIUS} or {@link #RANGE_MODE_RECT}. */
    public String rangeMode() {
        return rangeMode;
    }

    /** {@link #COORD_MODE_ORIGINAL} or {@link #COORD_MODE_ORIGIN}. */
    public String coordMode() {
        return coordMode;
    }

    public int centerX() {
        return centerX;
    }

    public int centerZ() {
        return centerZ;
    }

    public int radius() {
        return radius;
    }

    public int x1() {
        return x1;
    }

    public int z1() {
        return z1;
    }

    public int x2() {
        return x2;
    }

    public int z2() {
        return z2;
    }

    private static void requireText(String field, String value) throws CportFormatException {
        if (value == null) {
            throw new CportFormatException("header field '" + field + "' must not be null");
        }
        if (value.isEmpty()) {
            throw new CportFormatException("header field '" + field + "' must not be empty");
        }
    }

    private static void requireCoordMode(String coordMode) throws CportFormatException {
        if (!COORD_MODE_ORIGINAL.equals(coordMode) && !COORD_MODE_ORIGIN.equals(coordMode)) {
            throw new CportFormatException("unknown CoordMode '" + coordMode
                    + "' (expected 'original' or 'origin')");
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CportHeader)) {
            return false;
        }
        CportHeader h = (CportHeader) o;
        return centerX == h.centerX && centerZ == h.centerZ && radius == h.radius
                && x1 == h.x1 && z1 == h.z1 && x2 == h.x2 && z2 == h.z2
                && sourceMC.equals(h.sourceMC) && sourceLoader.equals(h.sourceLoader)
                && modFingerprint.equals(h.modFingerprint) && dim.equals(h.dim)
                && rangeMode.equals(h.rangeMode) && coordMode.equals(h.coordMode);
    }

    @Override
    public int hashCode() {
        int result = sourceMC.hashCode();
        result = 31 * result + sourceLoader.hashCode();
        result = 31 * result + modFingerprint.hashCode();
        result = 31 * result + dim.hashCode();
        result = 31 * result + rangeMode.hashCode();
        result = 31 * result + coordMode.hashCode();
        result = 31 * result + centerX;
        result = 31 * result + centerZ;
        result = 31 * result + radius;
        result = 31 * result + x1;
        result = 31 * result + z1;
        result = 31 * result + x2;
        result = 31 * result + z2;
        return result;
    }

    @Override
    public String toString() {
        return "CportHeader{rangeMode=" + rangeMode
                + (RANGE_MODE_RADIUS.equals(rangeMode)
                        ? ", center=(" + centerX + "," + centerZ + "), radius=" + radius
                        : ", rect=(" + x1 + "," + z1 + ")-(" + x2 + "," + z2 + ")")
                + ", dim=" + dim + ", coordMode=" + coordMode
                + ", sourceMC=" + sourceMC + ", sourceLoader=" + sourceLoader + "}";
    }
}
