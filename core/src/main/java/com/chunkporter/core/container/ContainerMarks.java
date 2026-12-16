package com.chunkporter.core.container;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtCompound;

/**
 * Per-{@code (source, dimension, x, y, z)} store of "synced" container marks:
 * which block entities the player actually opened, and the item snapshot
 * observed in them.
 *
 * <p>A position is {@link State#SYNCED} only while it holds a <em>complete</em>
 * snapshot that no invalidation rule has fired on since. Invalidated snapshots
 * are not deleted: they stay as timestamped stale history (a non-strict mode
 * reference hint), they just stop counting as synced.</p>
 *
 * <p>Invalidation rules (each one drops the mark back to NOT_SYNCED):</p>
 * <ul>
 *   <li>a new baseline generation for the owning chunk — the snapshot was
 *       taken under an older baseline and the chunk has since been resent,
 *       so the observation can no longer be trusted
 *       ({@link #invalidateChunk});</li>
 *   <li>a block change at that position — the container may have been replaced
 *       or the block state touched ({@link #invalidateAt});</li>
 *   <li>a {@code BLOCK_ENTITY_DATA} delta at that position — the server
 *       resent the block entity's update tag, which for containers can carry
 *       changed content ({@link #invalidateAt});</li>
 *   <li>a session change — a world leave/join makes every recorded mark
 *       meaningless, so the whole store is dropped
 *       ({@link #clearAll}/{@link #clearSource}).</li>
 * </ul>
 *
 * <p>A container <em>close</em> is deliberately not an invalidation: closing a
 * menu only stops live slot updates for it, the last observed content remains
 * the best available truth until one of the rules above fires.</p>
 *
 * <p>Snapshots whose menu position could never be established are kept
 * separately ({@link #positionUnknownSnapshots}) — a position is never guessed.</p>
 *
 * <p>Thread-safe: packet handlers call from the network thread, the
 * interaction event from the render/game thread.</p>
 */
public final class ContainerMarks {

    /** Sync state of one block position. */
    public enum State {
        /** A complete, still-valid snapshot exists at this position. */
        SYNCED,
        /** Never opened, invalidated, or only partially observed. */
        NOT_SYNCED
    }

    private static final class MarkKey {
        private final CaptureSource source;
        private final int x;
        private final int y;
        private final int z;

        MarkKey(CaptureSource source, int x, int y, int z) {
            this.source = source;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof MarkKey)) {
                return false;
            }
            MarkKey other = (MarkKey) o;
            return x == other.x && y == other.y && z == other.z && source.equals(other.source);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * x + y) + z) + source.hashCode();
        }
    }

    private static final class Entry {
        private final ContainerSnapshot snapshot;
        private final boolean valid;

        Entry(ContainerSnapshot snapshot, boolean valid) {
            this.snapshot = snapshot;
            this.valid = valid;
        }
    }

    private final ConcurrentHashMap<MarkKey, Entry> marks = new ConcurrentHashMap<MarkKey, Entry>();
    private final ConcurrentHashMap<CaptureSource, CopyOnWriteArrayList<ContainerSnapshot>> positionUnknown =
            new ConcurrentHashMap<CaptureSource, CopyOnWriteArrayList<ContainerSnapshot>>();

    /** Records an observation. A position-known snapshot marks its position synced. */
    public void record(ContainerSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.positionKnown()) {
            marks.put(key(snapshot.source(), snapshot.x(), snapshot.y(), snapshot.z()),
                    new Entry(snapshot, true));
        } else {
            positionUnknown.computeIfAbsent(snapshot.source(), k -> new CopyOnWriteArrayList<ContainerSnapshot>())
                    .add(snapshot);
        }
    }

    /**
     * The sync state of a position. SYNCED requires a valid <em>and</em>
     * complete snapshot: a snapshot assembled from partial slot updates never
     * counts as a full content sync.
     */
    public State state(CaptureSource source, int x, int y, int z) {
        Entry entry = marks.get(key(source, x, y, z));
        return entry != null && entry.valid && entry.snapshot.complete() ? State.SYNCED : State.NOT_SYNCED;
    }

    /** The still-valid snapshot at this position, or {@code null} when not synced. */
    public ContainerSnapshot snapshotFor(CaptureSource source, int x, int y, int z) {
        Entry entry = marks.get(key(source, x, y, z));
        return entry != null && entry.valid ? entry.snapshot : null;
    }

    /**
     * The most recent snapshot at this position regardless of validity —
     * a timestamped reference for non-strict-mode hints — or {@code null}.
     */
    public ContainerSnapshot latestSnapshot(CaptureSource source, int x, int y, int z) {
        Entry entry = marks.get(key(source, x, y, z));
        return entry != null ? entry.snapshot : null;
    }

    /**
     * Applies a live slot update to the valid snapshot at this position
     * (a {@code ClientboundContainerSetSlotPacket} while the menu is open).
     * Stale or absent snapshots are left untouched: a partial update must not
     * resurrect invalidated history.
     */
    public void applySlotUpdate(CaptureSource source, int x, int y, int z,
                                int containerSlot, NbtCompound item, long updateTimeMillis) {
        Objects.requireNonNull(item, "item");
        marks.computeIfPresent(key(source, x, y, z), (k, entry) -> {
            if (!entry.valid) {
                return entry;
            }
            return new Entry(entry.snapshot.withSlot(containerSlot, item, updateTimeMillis), true);
        });
    }

    /**
     * Invalidates the mark at a position (block change or block-entity data
     * delta there). The snapshot is kept as stale history.
     */
    public void invalidateAt(CaptureSource source, int x, int y, int z) {
        marks.computeIfPresent(key(source, x, y, z), (k, entry) ->
                entry.valid ? new Entry(entry.snapshot, false) : entry);
    }

    /**
     * Invalidates every still-valid snapshot in the given chunk that was
     * captured under a baseline generation older than {@code newGeneration}
     * (a full chunk packet replaced the baseline underneath them).
     */
    public void invalidateChunk(CaptureSource source, int chunkX, int chunkZ, long newGeneration) {
        for (Map.Entry<MarkKey, Entry> mapEntry : marks.entrySet()) {
            MarkKey markKey = mapEntry.getKey();
            Entry entry = mapEntry.getValue();
            if (entry.valid
                    && markKey.source.equals(source)
                    && (markKey.x >> 4) == chunkX
                    && (markKey.z >> 4) == chunkZ
                    && entry.snapshot.generation() < newGeneration) {
                mapEntry.setValue(new Entry(entry.snapshot, false));
            }
        }
    }

    /** Drops everything recorded for one source (leaving its world/session). */
    public void clearSource(CaptureSource source) {
        for (MarkKey markKey : marks.keySet()) {
            if (markKey.source.equals(source)) {
                marks.remove(markKey);
            }
        }
        positionUnknown.remove(source);
    }

    /** Full reset (session change): every mark everywhere is invalid. */
    public void clearAll() {
        marks.clear();
        positionUnknown.clear();
    }

    /** Snapshots of menus whose position could not be established, oldest first. */
    public List<ContainerSnapshot> positionUnknownSnapshots(CaptureSource source) {
        CopyOnWriteArrayList<ContainerSnapshot> list = positionUnknown.get(source);
        if (list == null) {
            return Collections.<ContainerSnapshot>emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<ContainerSnapshot>(list));
    }

    private static MarkKey key(CaptureSource source, int x, int y, int z) {
        return new MarkKey(source, x, y, z);
    }
}
