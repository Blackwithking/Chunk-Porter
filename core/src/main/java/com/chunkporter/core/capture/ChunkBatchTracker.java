package com.chunkporter.core.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Accounting for the batched chunk-delivery flow introduced in Minecraft 1.20.2.
 *
 * <p>There is no container packet that carries a whole batch: the server wraps a
 * run of ordinary full-chunk packets between a batch-start and a batch-finished
 * marker ({@code ClientboundChunkBatchStartPacket} /
 * {@code ClientboundChunkBatchFinishedPacket}), and paces the run with the
 * client's desired chunks-per-tick answer. A logical batch therefore routinely
 * straddles client ticks, and a disconnect or a server restart can cut a batch
 * off before its finish marker arrives.</p>
 *
 * <p>This class is deliberately only an accounting state machine. It never holds
 * or delays chunk payloads: the recording layer delivers every full-chunk frame
 * to its {@link CaptureSink} the moment it arrives, then reports the frame here.
 * That ordering gives the two properties the recording path needs:</p>
 * <ul>
 *   <li>frames arriving across any number of ticks are still recorded in full
 *       (tick boundaries are recorded as batch metadata, not used as flush
 *       points that could drop an open batch);</li>
 *   <li>a missing finish marker or a finished count that disagrees with the
 *       number of frames actually seen is reported as a {@link Gap} for
 *       diagnostics, while every frame that did arrive stays recorded.</li>
 * </ul>
 *
 * <p>Servers older than 1.20.2 send no batch markers at all; frames in that mode
 * are counted as {@code unbatchedFrames} and never produce gaps.</p>
 *
 * <p>All methods are synchronized; ordering is the caller's arrival order. Pure
 * Java 8, no Minecraft dependency.</p>
 */
public final class ChunkBatchTracker {

    /** One accounting discrepancy between a batch's markers and its frames. */
    public static final class Gap {

        private final long batchId;
        private final int announcedBatchSize;
        private final int receivedFrames;
        private final String reason;

        Gap(long batchId, int announcedBatchSize, int receivedFrames, String reason) {
            this.batchId = batchId;
            this.announcedBatchSize = announcedBatchSize;
            this.receivedFrames = receivedFrames;
            this.reason = reason;
        }

        public long batchId() {
            return batchId;
        }

        /** Count announced by the finish packet, or {@code -1} when no finish arrived. */
        public int announcedBatchSize() {
            return announcedBatchSize;
        }

        public int receivedFrames() {
            return receivedFrames;
        }

        /**
         * Frames announced by the server but not seen by the tracker, or
         * {@code -1} when the batch never announced its size.
         */
        public int missingFrames() {
            return announcedBatchSize < 0 ? -1 : Math.max(0, announcedBatchSize - receivedFrames);
        }

        public String reason() {
            return reason;
        }

        @Override
        public String toString() {
            return "Gap(batch=" + batchId + ", announced=" + announcedBatchSize
                    + ", received=" + receivedFrames + ", missing=" + missingFrames()
                    + ", reason=" + reason + ")";
        }
    }

    /** Immutable view of the tracker counters and recorded gaps. */
    public static final class Snapshot {

        private final long framesReceived;
        private final long unbatchedFrames;
        private final long batchesStarted;
        private final long batchesFinished;
        private final long batchesSpanningTicks;
        private final long incompleteBatches;
        private final long duplicateFrames;
        private final List<Gap> gaps;
        private final long droppedGapReports;

        Snapshot(long framesReceived, long unbatchedFrames, long batchesStarted,
                 long batchesFinished, long batchesSpanningTicks, long incompleteBatches,
                 long duplicateFrames, List<Gap> gaps, long droppedGapReports) {
            this.framesReceived = framesReceived;
            this.unbatchedFrames = unbatchedFrames;
            this.batchesStarted = batchesStarted;
            this.batchesFinished = batchesFinished;
            this.batchesSpanningTicks = batchesSpanningTicks;
            this.incompleteBatches = incompleteBatches;
            this.duplicateFrames = duplicateFrames;
            this.gaps = Collections.unmodifiableList(new ArrayList<Gap>(gaps));
            this.droppedGapReports = droppedGapReports;
        }

        public long framesReceived() {
            return framesReceived;
        }

        public long unbatchedFrames() {
            return unbatchedFrames;
        }

        public long batchesStarted() {
            return batchesStarted;
        }

        public long batchesFinished() {
            return batchesFinished;
        }

        public long batchesSpanningTicks() {
            return batchesSpanningTicks;
        }

        public long incompleteBatches() {
            return incompleteBatches;
        }

        public long duplicateFrames() {
            return duplicateFrames;
        }

        public List<Gap> gaps() {
            return gaps;
        }

        public long droppedGapReports() {
            return droppedGapReports;
        }

        public boolean hasGaps() {
            return !gaps.isEmpty();
        }

        @Override
        public String toString() {
            return "ChunkBatchTracker(frames=" + framesReceived
                    + ", unbatched=" + unbatchedFrames
                    + ", started=" + batchesStarted
                    + ", finished=" + batchesFinished
                    + ", spanningTicks=" + batchesSpanningTicks
                    + ", incomplete=" + incompleteBatches
                    + ", gaps=" + gaps.size() + ")";
        }
    }

    /** Upper bound on retained gap records so a broken stream cannot grow memory. */
    private static final int MAX_RETAINED_GAPS = 128;

    private static final class Batch {
        private final long id;
        private final Set<Long> chunkKeys = new LinkedHashSet<Long>();
        private int frames;
        private boolean sawTickBoundary;

        Batch(long id) {
            this.id = id;
        }

        boolean addChunk(int x, int z) {
            frames++;
            return chunkKeys.add(pack(x, z));
        }

        void markTickBoundary() {
            if (frames > 0) {
                sawTickBoundary = true;
            }
        }
    }

    private Batch open;
    private long nextBatchId = 1L;

    private long framesReceived;
    private long unbatchedFrames;
    private long duplicateFrames;
    private long batchesStarted;
    private long batchesFinished;
    private long batchesSpanningTicks;
    private long incompleteBatches;

    private final List<Gap> gaps = new ArrayList<Gap>();
    private long droppedGapReports;

    /** Marks the start of a server batch. An already-open batch is closed as incomplete. */
    public synchronized void onBatchStart() {
        if (open != null) {
            closeIncomplete("superseded-by-new-batch");
        }
        open = new Batch(nextBatchId++);
        batchesStarted++;
    }

    /**
     * Reports one full-chunk frame. The caller must already have delivered the
     * frame's baseline to the sink; this method only accounts for it.
     *
     * @return {@code true} when the frame belongs to an open batch
     */
    public synchronized boolean onChunkFrame(int x, int z) {
        framesReceived++;
        if (open == null) {
            unbatchedFrames++;
            return false;
        }
        if (!open.addChunk(x, z)) {
            duplicateFrames++;
        }
        return true;
    }

    /**
     * Marks a client tick boundary. An open batch is allowed to continue across
     * ticks (the server paces batches per tick); the boundary is recorded so a
     * batch that spans ticks is visible in the snapshot, and nothing is flushed
     * or discarded here.
     */
    public synchronized void onTick() {
        if (open != null) {
            open.markTickBoundary();
        }
    }

    /**
     * Reports the server's batch-finished marker with its announced batch size.
     * A mismatch is recorded as a gap; frames already delivered stay delivered.
     */
    public synchronized void onBatchFinished(int announcedBatchSize) {
        if (open == null) {
            incompleteBatches++;
            recordGap(new Gap(nextBatchId++, announcedBatchSize, 0, "finished-without-start"));
            return;
        }
        Batch batch = open;
        open = null;
        batchesFinished++;
        if (batch.sawTickBoundary) {
            batchesSpanningTicks++;
        }
        if (announcedBatchSize < 0) {
            recordGap(new Gap(batch.id, announcedBatchSize, batch.frames, "negative-announced-size"));
        } else if (announcedBatchSize != batch.frames) {
            recordGap(new Gap(batch.id, announcedBatchSize, batch.frames, "count-mismatch"));
        }
    }

    /**
     * Ends the session (world leave / disconnect). An open batch can never
     * receive its finish marker any more and is reported as incomplete; every
     * frame received so far is already recorded elsewhere.
     */
    public synchronized void onSessionEnd() {
        if (open != null) {
            closeIncomplete("session-ended-mid-batch");
        }
    }

    /** Resets all counters (a new capture session). */
    public synchronized void reset() {
        open = null;
        nextBatchId = 1L;
        framesReceived = 0L;
        unbatchedFrames = 0L;
        duplicateFrames = 0L;
        batchesStarted = 0L;
        batchesFinished = 0L;
        batchesSpanningTicks = 0L;
        incompleteBatches = 0L;
        gaps.clear();
        droppedGapReports = 0L;
    }

    /** Snapshot copy of the current accounting state. */
    public synchronized Snapshot snapshot() {
        return new Snapshot(framesReceived, unbatchedFrames, batchesStarted, batchesFinished,
                batchesSpanningTicks, incompleteBatches, duplicateFrames, gaps,
                droppedGapReports);
    }

    private void closeIncomplete(String reason) {
        Batch batch = open;
        open = null;
        incompleteBatches++;
        if (batch.sawTickBoundary) {
            batchesSpanningTicks++;
        }
        recordGap(new Gap(batch.id, -1, batch.frames, reason));
    }

    private void recordGap(Gap gap) {
        if (gaps.size() < MAX_RETAINED_GAPS) {
            gaps.add(gap);
        } else {
            droppedGapReports++;
        }
    }

    private static long pack(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
