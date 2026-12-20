package com.chunkporter.core.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Behavioral coverage for the 1.20.2+ chunk-batch accounting state machine:
 * a batch may span ticks without losing frames, a short or cut-off batch is
 * reported as a gap instead of dropping frames, and 1.20.1-style servers that
 * send no batch markers still count cleanly.
 */
class ChunkBatchTrackerTest {

    @Test
    void batchSpanningTicksKeepsEveryFrameWithoutGap() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchStart();
        tracker.onChunkFrame(0, 0);
        tracker.onChunkFrame(1, 0);
        // Client tick boundary between two server batches' worth of frames.
        tracker.onTick();
        tracker.onChunkFrame(2, 0);
        tracker.onTick();
        tracker.onChunkFrame(3, 0);
        tracker.onBatchFinished(4);

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(4, snapshot.framesReceived());
        assertEquals(1, snapshot.batchesStarted());
        assertEquals(1, snapshot.batchesFinished());
        assertEquals(1, snapshot.batchesSpanningTicks());
        assertEquals(0, snapshot.unbatchedFrames());
        assertEquals(0, snapshot.incompleteBatches());
        assertFalse(snapshot.hasGaps());
        assertTrue(snapshot.gaps().isEmpty());
    }

    @Test
    void announcedBatchSizeLargerThanReceivedReportsMissingFrames() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchStart();
        tracker.onChunkFrame(4, -2);
        tracker.onChunkFrame(5, -2);
        tracker.onBatchFinished(5);

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        // The two frames that did arrive are still accounted for; only the gap is flagged.
        assertEquals(2, snapshot.framesReceived());
        assertTrue(snapshot.hasGaps());
        ChunkBatchTracker.Gap gap = snapshot.gaps().get(0);
        assertEquals(1, gap.batchId());
        assertEquals(5, gap.announcedBatchSize());
        assertEquals(2, gap.receivedFrames());
        assertEquals(3, gap.missingFrames());
        assertEquals("count-mismatch", gap.reason());
    }

    @Test
    void supersededBatchIsReportedIncomplete() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchStart();
        tracker.onChunkFrame(0, 1);
        tracker.onTick();
        tracker.onBatchStart();
        tracker.onChunkFrame(1, 1);
        tracker.onBatchFinished(1);

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(2, snapshot.framesReceived());
        assertEquals(2, snapshot.batchesStarted());
        assertEquals(1, snapshot.batchesFinished());
        assertEquals(1, snapshot.incompleteBatches());
        assertEquals(1, snapshot.batchesSpanningTicks());
        assertEquals(1, snapshot.gaps().size());
        ChunkBatchTracker.Gap gap = snapshot.gaps().get(0);
        assertEquals("superseded-by-new-batch", gap.reason());
        assertEquals(-1, gap.announcedBatchSize());
        assertEquals(1, gap.receivedFrames());
        assertEquals(-1, gap.missingFrames());
    }

    @Test
    void sessionEndClosesOpenBatchAsIncomplete() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchStart();
        tracker.onChunkFrame(7, 7);
        tracker.onChunkFrame(8, 7);
        tracker.onSessionEnd();

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(2, snapshot.framesReceived());
        assertEquals(1, snapshot.batchesStarted());
        assertEquals(0, snapshot.batchesFinished());
        assertEquals(1, snapshot.incompleteBatches());
        assertEquals(1, snapshot.gaps().size());
        assertEquals("session-ended-mid-batch", snapshot.gaps().get(0).reason());
        assertEquals(2, snapshot.gaps().get(0).receivedFrames());
        assertEquals(-1, snapshot.gaps().get(0).missingFrames());
    }

    @Test
    void finishWithoutStartReportsGap() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchFinished(3);

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(0, snapshot.framesReceived());
        assertEquals(1, snapshot.incompleteBatches());
        assertEquals(1, snapshot.gaps().size());
        assertEquals("finished-without-start", snapshot.gaps().get(0).reason());
        assertEquals(3, snapshot.gaps().get(0).missingFrames());
    }

    @Test
    void framesWithoutBatchMarkersCountAsUnbatched() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        assertFalse(tracker.onChunkFrame(0, 0));
        assertFalse(tracker.onChunkFrame(1, 0));
        assertFalse(tracker.onChunkFrame(2, 0));

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(3, snapshot.framesReceived());
        assertEquals(3, snapshot.unbatchedFrames());
        assertEquals(0, snapshot.batchesStarted());
        assertFalse(snapshot.hasGaps());
    }

    @Test
    void duplicateCoordinateInsideOneBatchIsCountedSeparately() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();

        tracker.onBatchStart();
        assertTrue(tracker.onChunkFrame(3, 3));
        assertTrue(tracker.onChunkFrame(3, 3));
        tracker.onBatchFinished(2);

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(2, snapshot.framesReceived());
        assertEquals(1, snapshot.duplicateFrames());
        assertFalse(snapshot.hasGaps());
    }

    @Test
    void resetClearsCountersAndOpenBatch() {
        ChunkBatchTracker tracker = new ChunkBatchTracker();
        tracker.onBatchStart();
        tracker.onChunkFrame(0, 0);
        tracker.onBatchFinished(2);
        tracker.reset();

        ChunkBatchTracker.Snapshot snapshot = tracker.snapshot();
        assertEquals(0, snapshot.framesReceived());
        assertEquals(0, snapshot.batchesStarted());
        assertEquals(0, snapshot.batchesFinished());
        assertFalse(snapshot.hasGaps());
    }
}
