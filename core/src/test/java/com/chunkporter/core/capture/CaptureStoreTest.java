package com.chunkporter.core.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;

/**
 * Behavioral coverage for the in-memory capture store and the append-only delta log:
 * a new full packet replaces the baseline and clears deltas, delta sequences must
 * increase, and sources with the same chunk coordinates never mix.
 */
class CaptureStoreTest {

    private static final CaptureSource SERVER_A =
            new CaptureSource("127.0.0.1:25565", "minecraft:overworld");
    private static final CaptureSource SERVER_B =
            new CaptureSource("localhost:25566", "minecraft:overworld");

    private static ChunkDelta delta(long sequence) {
        return new ChunkDelta(sequence, DeltaKind.BLOCK_UPDATE,
                new NbtCompound().put("StateId", new NbtInt((int) sequence)));
    }

    @Test
    void newBaselineReplacesBaselineAndClearsDeltas() {
        InMemoryCaptureStore store = new InMemoryCaptureStore();
        store.onBaseline(SERVER_A, CaptureModelRoundtripTest.baseline(1L));
        store.onDelta(SERVER_A, 3, -7, delta(1L));
        store.onDelta(SERVER_A, 3, -7, delta(2L));

        CapturedChunk first = store.get(SERVER_A, 3, -7);
        assertNotNull(first);
        assertEquals(2, first.deltaCount());
        assertEquals(1L, first.baseline().generation());

        store.onBaseline(SERVER_A, CaptureModelRoundtripTest.baseline(2L));

        CapturedChunk replaced = store.get(SERVER_A, 3, -7);
        assertEquals(2L, replaced.baseline().generation());
        assertEquals(0, replaced.deltaCount());
        assertEquals(1, store.size());
    }

    @Test
    void deltaSequenceMustStrictlyIncrease() {
        CapturedChunk chunk = new CapturedChunk(CaptureModelRoundtripTest.baseline(1L));
        chunk.appendDelta(delta(5L));
        assertEquals(1, chunk.deltaCount());

        assertThrows(IllegalArgumentException.class, () -> chunk.appendDelta(delta(5L)));
        assertThrows(IllegalArgumentException.class, () -> chunk.appendDelta(delta(4L)));

        chunk.appendDelta(delta(6L));
        assertEquals(2, chunk.deltaCount());
        assertEquals(6L, chunk.deltas().get(1).sequence());
    }

    @Test
    void sourcesWithSameCoordinatesAreIsolated() {
        InMemoryCaptureStore store = new InMemoryCaptureStore();
        store.onBaseline(SERVER_A, CaptureModelRoundtripTest.baseline(1L));
        store.onBaseline(SERVER_B, CaptureModelRoundtripTest.baseline(1L));
        store.onDelta(SERVER_A, 3, -7, delta(1L));

        assertNotNull(store.get(SERVER_A, 3, -7));
        assertNotNull(store.get(SERVER_B, 3, -7));
        assertEquals(1, store.get(SERVER_A, 3, -7).deltaCount());
        assertEquals(0, store.get(SERVER_B, 3, -7).deltaCount());
        assertEquals(2, store.size());

        assertNull(store.get(new CaptureSource("other", "minecraft:overworld"), 3, -7));
    }

    @Test
    void deltaWithoutBaselineIsIgnored() {
        InMemoryCaptureStore store = new InMemoryCaptureStore();
        store.onDelta(SERVER_A, 0, 0, delta(1L));
        assertEquals(0, store.size());
    }

    @Test
    void unloadRemovesEntry() {
        InMemoryCaptureStore store = new InMemoryCaptureStore();
        store.onBaseline(SERVER_A, CaptureModelRoundtripTest.baseline(1L));
        store.onChunkUnloaded(SERVER_A, 3, -7);
        assertEquals(0, store.size());
        assertNull(store.get(SERVER_A, 3, -7));
    }

    @Test
    void noopSinkAcceptsEverythingAndStoresNothing() {
        NoopSink sink = NoopSink.INSTANCE;
        sink.onBaseline(SERVER_A, CaptureModelRoundtripTest.baseline(1L));
        sink.onDelta(SERVER_A, 3, -7, delta(1L));
        sink.onChunkUnloaded(SERVER_A, 3, -7);
        assertSame(NoopSink.INSTANCE, sink);
    }
}
