package com.chunkporter.core.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;

/**
 * A baseline plus the ordered, append-only delta log recorded for the same chunk.
 *
 * <p>A new full packet for the chunk replaces the baseline and clears the old deltas;
 * {@link CaptureSink#onBaseline} implementations do that by constructing a new
 * {@code CapturedChunk}. Delta sequences within one captured chunk are strictly
 * increasing — a violation is rejected rather than silently reordered.</p>
 */
public final class CapturedChunk {

    private final Object lock = new Object();

    private ChunkBaseline baseline;
    private final List<ChunkDelta> deltas = new ArrayList<ChunkDelta>();
    private long lastSequence = Long.MIN_VALUE;

    public CapturedChunk(ChunkBaseline baseline) {
        if (baseline == null) {
            throw new IllegalArgumentException("baseline must not be null");
        }
        this.baseline = baseline;
    }

    public ChunkBaseline baseline() {
        synchronized (lock) {
            return baseline;
        }
    }

    /** Replaces the baseline (a newer full packet) and clears the delta log. */
    public void replaceBaseline(ChunkBaseline newBaseline) {
        if (newBaseline == null) {
            throw new IllegalArgumentException("newBaseline must not be null");
        }
        synchronized (lock) {
            this.baseline = newBaseline;
            this.deltas.clear();
            this.lastSequence = Long.MIN_VALUE;
        }
    }

    /**
     * Appends a delta. Sequences must be strictly increasing within the chunk.
     *
     * @throws IllegalArgumentException when the sequence is not greater than the
     *         previous one
     */
    public void appendDelta(ChunkDelta delta) {
        if (delta == null) {
            throw new IllegalArgumentException("delta must not be null");
        }
        synchronized (lock) {
            if (delta.sequence() <= lastSequence) {
                throw new IllegalArgumentException("delta sequence " + delta.sequence()
                        + " is not greater than the previous sequence " + lastSequence);
            }
            deltas.add(delta);
            lastSequence = delta.sequence();
        }
    }

    /** Snapshot copy of the delta log, in arrival order. */
    public List<ChunkDelta> deltas() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<ChunkDelta>(deltas));
        }
    }

    public int deltaCount() {
        synchronized (lock) {
            return deltas.size();
        }
    }

    /** Serializes the captured chunk including the full registry snapshot. */
    public NbtCompound toNbt() {
        return toNbt(true);
    }

    public NbtCompound toNbt(boolean includeSnapshot) {
        NbtCompound root = new NbtCompound();
        NbtList deltaList = new NbtList();
        synchronized (lock) {
            root.put("Baseline", baseline.toNbt(includeSnapshot));
            for (ChunkDelta delta : deltas) {
                deltaList.add(delta.toNbt());
            }
        }
        root.put("Deltas", deltaList);
        return root;
    }

    /** Reads a captured chunk written by {@link #toNbt()}. */
    public static CapturedChunk fromNbt(NbtCompound root) {
        return fromNbt(root, null);
    }

    /**
     * Reads a captured chunk whose baseline references a shared snapshot instead of
     * embedding one.
     */
    public static CapturedChunk fromNbt(NbtCompound root, RegistrySnapshot snapshot) {
        CapturedChunk chunk = new CapturedChunk(
                ChunkBaseline.fromNbt(NbtSupport.requireCompound(root, "Baseline"), snapshot));
        NbtList deltaList = NbtSupport.requireList(root, "Deltas");
        for (int i = 0; i < deltaList.size(); i++) {
            chunk.appendDelta(ChunkDelta.fromNbt(
                    NbtSupport.requireListCompound(deltaList, i, "Deltas[" + i + "]")));
        }
        return chunk;
    }

    @Override
    public String toString() {
        return "CapturedChunk(" + baseline.x() + ", " + baseline.z()
                + ", deltas=" + deltaCount() + ")";
    }
}
