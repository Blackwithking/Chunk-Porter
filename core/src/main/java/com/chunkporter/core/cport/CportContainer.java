package com.chunkporter.core.cport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An in-memory cport container: the {@link CportHeader} plus the chunk entries.
 * Chunks may be appended (in export order); {@link #chunks()} exposes an
 * unmodifiable view, so consumers cannot mutate a container they did not build.
 */
public final class CportContainer {

    private final CportHeader header;
    private final List<ChunkEntry> chunks = new ArrayList<ChunkEntry>();

    public CportContainer(CportHeader header) {
        this.header = Objects.requireNonNull(header, "header");
    }

    public CportHeader header() {
        return header;
    }

    /** Appends a chunk entry (export order is preserved). */
    public CportContainer add(ChunkEntry entry) {
        chunks.add(Objects.requireNonNull(entry, "entry"));
        return this;
    }

    /** Unmodifiable view of the chunk entries, in insertion order. */
    public List<ChunkEntry> chunks() {
        return Collections.unmodifiableList(chunks);
    }

    public int chunkCount() {
        return chunks.size();
    }

    @Override
    public String toString() {
        return "CportContainer{header=" + header + ", chunks=" + chunks.size() + "}";
    }
}
