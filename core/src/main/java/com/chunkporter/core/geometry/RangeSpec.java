package com.chunkporter.core.geometry;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A selectable range of chunk columns (radius square or block rectangle).
 *
 * <p>{@link #enumChunks()} is the authoritative list of chunks a Chunk Porter
 * export covers; downstream features (missing-chunk warnings, chunk-count cap
 * checks) build on it.</p>
 */
public interface RangeSpec {

    /**
     * Upper bound on how many chunks a single {@link #enumChunks()} call may
     * return. Sized so that a 17x17..2001x2001 selection is fine while absurd
     * requests (e.g. radius 1024 = 2049*2049 = 4,198,401 chunks) fail fast
     * instead of allocating gigabytes.
     */
    int MAX_ENUMERABLE_CHUNKS = 4_000_000;

    /**
     * Enumerates every chunk covered by this spec.
     *
     * <p><b>Order is deterministic and part of the contract:</b> ascending
     * {@code z}, then ascending {@code x} — i.e. row-major rows of constant
     * {@code z} from the smallest to the largest {@code z}, and within each
     * row the smallest to the largest {@code x}. Callers (T10 warning order,
     * T15 cap check) rely on this exact order.</p>
     *
     * <p>Never returns {@code null} or duplicates.</p>
     *
     * @throws IllegalStateException if the chunk count would exceed
     *         {@link #MAX_ENUMERABLE_CHUNKS} (counted with {@code long}
     *         intermediate math, so no {@code int} overflow occurs first)
     */
    List<ChunkPos> enumChunks();

    /**
     * Returns {@code enumChunks()} minus {@code loaded} — the chunks this spec
     * covers that are <em>not</em> present in {@code loaded}.
     *
     * <p>Never returns {@code null}; returns an empty set when nothing is
     * missing. Iteration order follows {@link #enumChunks()}.</p>
     *
     * @param loaded the already-loaded chunk positions (may be empty)
     */
    default Set<ChunkPos> missingChunks(Set<ChunkPos> loaded) {
        List<ChunkPos> covered = enumChunks();
        Set<ChunkPos> missing = new LinkedHashSet<ChunkPos>();
        for (ChunkPos pos : covered) {
            if (!loaded.contains(pos)) {
                missing.add(pos);
            }
        }
        return missing;
    }

    /** Whether the given chunk column is inside this range. */
    boolean contains(ChunkPos pos);
}
