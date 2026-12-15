package com.chunkporter.core.capture;

/**
 * The sink that receives the recording layer's output.
 *
 * <p>Two implementations exist in this module: {@link NoopSink} (disabled capture)
 * and {@link InMemoryCaptureStore} (thread-safe in-memory store used by tests and by
 * the recording layer's own diagnostics). The Forge module supplies a debug-file sink
 * for T4 and will supply the persistent cache sink in T5, so this interface is the
 * only seam those layers need.</p>
 *
 * <p>Calls may arrive on the client network thread; implementations must be safe to
 * call from any thread.</p>
 */
public interface CaptureSink {

    /** A full chunk packet arrived; it replaces any previous baseline for the chunk. */
    void onBaseline(CaptureSource source, ChunkBaseline baseline);

    /** An incremental update arrived for a chunk that has a recorded baseline. */
    void onDelta(CaptureSource source, int x, int z, ChunkDelta delta);

    /**
     * A chunk was unloaded ({@code ClientboundForgetLevelChunkPacket}). Default is a
     * no-op; cache implementations use it to drop or mark stale entries.
     */
    default void onChunkUnloaded(CaptureSource source, int x, int z) {
        // no-op by default
    }
}
