package com.chunkporter.core.export;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.geometry.ChunkPos;

/**
 * The outcome of one export run: how many chunks were written, which requested
 * chunks had no recorded data, the preflight listing, the produced file (if any),
 * and the non-fatal warnings.
 *
 * <p>{@link #writtenPath()} is {@code null} when no file was produced - an empty
 * cache, a strict refusal before writing, or a failure. The warnings then describe
 * why, and the command prints them.</p>
 *
 * <p>Immutable value object; the lists are unmodifiable copies.</p>
 */
public final class ExportResult {

    private final int chunkCount;
    private final List<ChunkPos> missingChunks;
    private final List<PreflightRules.PreflightEntry> unsyncedContainers;
    private final Path writtenPath;
    private final long byteSize;
    private final List<String> warnings;
    private final boolean historical;

    public ExportResult(int chunkCount,
                        List<ChunkPos> missingChunks,
                        List<PreflightRules.PreflightEntry> unsyncedContainers,
                        Path writtenPath,
                        long byteSize,
                        List<String> warnings,
                        boolean historical) {
        if (chunkCount < 0) {
            throw new IllegalArgumentException("chunkCount must be >= 0, found " + chunkCount);
        }
        if (byteSize < 0L) {
            throw new IllegalArgumentException("byteSize must be >= 0, found " + byteSize);
        }
        this.chunkCount = chunkCount;
        this.missingChunks = immutableCopy(missingChunks);
        this.unsyncedContainers = immutableCopy(unsyncedContainers);
        this.writtenPath = writtenPath;
        this.byteSize = byteSize;
        this.warnings = immutableCopy(warnings);
        this.historical = historical;
    }

    /** Chunk columns actually written to the container. */
    public int chunkCount() {
        return chunkCount;
    }

    /** Requested chunk columns that had no usable recorded data, in range order. */
    public List<ChunkPos> missingChunks() {
        return missingChunks;
    }

    /** The preflight listing: content-bearing containers that were not synced. */
    public List<PreflightRules.PreflightEntry> unsyncedContainers() {
        return unsyncedContainers;
    }

    /** The produced {@code .cport} file, or {@code null} when nothing was written. */
    public Path writtenPath() {
        return writtenPath;
    }

    /** Size of the produced file in bytes, or {@code 0} when nothing was written. */
    public long byteSize() {
        return byteSize;
    }

    /** Non-fatal warnings (missing chunks, strict refusal, historical range, ...). */
    public List<String> warnings() {
        return warnings;
    }

    /**
     * True when at least one written chunk was available only from the persistent
     * cache and is not loaded in the live level - those chunks are not part of
     * the live entity snapshot, so their entities are not in the export.
     */
    public boolean historical() {
        return historical;
    }

    /** True when a container file was produced. */
    public boolean written() {
        return writtenPath != null;
    }

    private static <T> List<T> immutableCopy(List<T> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<T>(source));
    }

    @Override
    public String toString() {
        return "ExportResult{chunks=" + chunkCount
                + ", missing=" + missingChunks.size()
                + ", unsynced=" + unsyncedContainers.size()
                + ", path=" + writtenPath + ", bytes=" + byteSize
                + ", historical=" + historical + "}";
    }
}
