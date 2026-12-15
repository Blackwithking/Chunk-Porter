package com.chunkporter.core.capture;

import java.util.Objects;

/**
 * Identifies where a chunk baseline was recorded from.
 *
 * <p>{@code sourceId} never mixes two source worlds: for multiplayer it is the
 * server address (the {@code host:port} string the client connected to), for
 * singleplayer it is the save-directory name. {@code dimensionId} is the
 * namespaced dimension id (e.g. {@code "minecraft:overworld"}).</p>
 *
 * <p>Value object: immutable, with structural {@code equals}/{@code hashCode} so
 * it can key the capture store.</p>
 */
public final class CaptureSource {

    private final String sourceId;
    private final String dimensionId;

    public CaptureSource(String sourceId, String dimensionId) {
        this.sourceId = requireText("sourceId", sourceId);
        this.dimensionId = requireText("dimensionId", dimensionId);
    }

    public String sourceId() {
        return sourceId;
    }

    public String dimensionId() {
        return dimensionId;
    }

    private static String requireText(String field, String value) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CaptureSource)) {
            return false;
        }
        CaptureSource other = (CaptureSource) o;
        return sourceId.equals(other.sourceId) && dimensionId.equals(other.dimensionId);
    }

    @Override
    public int hashCode() {
        return 31 * sourceId.hashCode() + dimensionId.hashCode();
    }

    @Override
    public String toString() {
        return "CaptureSource(" + sourceId + ", " + dimensionId + ")";
    }
}
