package com.chunkporter.core.export;

import java.util.Objects;

import com.chunkporter.core.geometry.RangeSpec;

/**
 * One {@code /chunkporter export} invocation: the requested region, the dimension
 * to read it from, an optional output-name override, and the strictness flag.
 *
 * <p>The {@link RangeSpec} is the range description: its {@code enumChunks()}
 * list is the authoritative set of chunk columns the export covers, and its
 * concrete type/fields (radius vs. rect) supply the header range fields.</p>
 *
 * <p>Immutable value object.</p>
 */
public final class ExportRequest {

    private final RangeSpec range;
    private final String dimension;
    private final String fileNameOverride;
    private final boolean strict;

    /**
     * @param range            the requested region (never {@code null})
     * @param dimension        namespaced dimension id (never {@code null}/empty)
     * @param fileNameOverride output file name, or {@code null} for the default
     * @param strict           refuse the export while unsynced containers exist
     */
    public ExportRequest(RangeSpec range, String dimension, String fileNameOverride, boolean strict) {
        this.range = Objects.requireNonNull(range, "range");
        this.dimension = requireText("dimension", dimension);
        this.fileNameOverride = fileNameOverride;
        this.strict = strict;
    }

    /** The requested region; {@code enumChunks()} is the export's chunk list. */
    public RangeSpec range() {
        return range;
    }

    /** Namespaced dimension id ({@code "minecraft:overworld"}). */
    public String dimension() {
        return dimension;
    }

    /** Output file name override, or {@code null} to derive the default name. */
    public String fileNameOverride() {
        return fileNameOverride;
    }

    /** True when the export must be refused while unsynced containers exist. */
    public boolean strict() {
        return strict;
    }

    private static String requireText(String field, String value) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return value;
    }

    @Override
    public String toString() {
        return "ExportRequest{range=" + range + ", dimension=" + dimension
                + ", fileName=" + fileNameOverride + ", strict=" + strict + "}";
    }
}
