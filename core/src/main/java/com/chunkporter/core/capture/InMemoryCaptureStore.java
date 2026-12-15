package com.chunkporter.core.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory capture store keyed by {@link CaptureSource} plus chunk
 * coordinates. A baseline replaces the whole {@link CapturedChunk} (dropping the old
 * delta log), deltas append in arrival order, and unload removes the entry.
 *
 * <p>Intended for tests and for the recording layer's own evidence tooling; the
 * persistent cache is a different {@link CaptureSink}.</p>
 */
public final class InMemoryCaptureStore implements CaptureSink {

    private final ConcurrentHashMap<Key, CapturedChunk> chunks = new ConcurrentHashMap<Key, CapturedChunk>();

    @Override
    public void onBaseline(CaptureSource source, ChunkBaseline baseline) {
        chunks.put(new Key(source, baseline.x(), baseline.z()), new CapturedChunk(baseline));
    }

    @Override
    public void onDelta(CaptureSource source, int x, int z, ChunkDelta delta) {
        CapturedChunk chunk = chunks.get(new Key(source, x, z));
        if (chunk != null) {
            chunk.appendDelta(delta);
        }
        // A delta with no baseline is intentionally ignored: we cannot decode it
        // without the baseline's registry snapshot.
    }

    @Override
    public void onChunkUnloaded(CaptureSource source, int x, int z) {
        chunks.remove(new Key(source, x, z));
    }

    /** The captured chunk, or {@code null} when none was recorded. */
    public CapturedChunk get(CaptureSource source, int x, int z) {
        return chunks.get(new Key(source, x, z));
    }

    /** Snapshot copy of all captured chunks. */
    public List<CapturedChunk> chunks() {
        return Collections.unmodifiableList(new ArrayList<CapturedChunk>(chunks.values()));
    }

    public int size() {
        return chunks.size();
    }

    public void clear() {
        chunks.clear();
    }

    private static final class Key {
        private final CaptureSource source;
        private final int x;
        private final int z;

        Key(CaptureSource source, int x, int z) {
            this.source = source;
            this.x = x;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Key)) {
                return false;
            }
            Key other = (Key) o;
            return x == other.x && z == other.z && source.equals(other.source);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * source.hashCode() + x) + z;
        }
    }
}
