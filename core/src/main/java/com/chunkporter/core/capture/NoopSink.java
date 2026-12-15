package com.chunkporter.core.capture;

/**
 * A sink that discards everything. Used while capture is disabled or in tests that
 * only care about the capture layer not crashing.
 */
public final class NoopSink implements CaptureSink {

    public static final NoopSink INSTANCE = new NoopSink();

    @Override
    public void onBaseline(CaptureSource source, ChunkBaseline baseline) {
        // intentionally empty
    }

    @Override
    public void onDelta(CaptureSource source, int x, int z, ChunkDelta delta) {
        // intentionally empty
    }

    @Override
    public void onChunkUnloaded(CaptureSource source, int x, int z) {
        // intentionally empty
    }
}
