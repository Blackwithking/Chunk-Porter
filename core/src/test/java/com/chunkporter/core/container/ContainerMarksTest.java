package com.chunkporter.core.container;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invalidation matrix of {@link ContainerMarks} (each trigger), keying by
 * (source, dimension, position), and the position-unknown first-class state.
 */
class ContainerMarksTest {

    private static final CaptureSource SERVER_A_OVERWORLD = new CaptureSource("server-a:25565", "minecraft:overworld");
    private static final CaptureSource SERVER_A_NETHER = new CaptureSource("server-a:25565", "minecraft:the_nether");
    private static final CaptureSource SERVER_B_OVERWORLD = new CaptureSource("server-b:25565", "minecraft:overworld");

    private static ContainerSnapshot.SlotEntry slot(int index, String itemId) {
        return new ContainerSnapshot.SlotEntry(index, item(itemId, 1));
    }

    private static NbtCompound item(String id, int count) {
        NbtCompound compound = new NbtCompound();
        compound.put("id", new NbtString(id));
        compound.put("Count", new NbtByte((byte) count));
        return compound;
    }

    private static ContainerSnapshot syncedSnapshot(CaptureSource source, int x, int y, int z, long generation) {
        return ContainerSnapshot.at(source, x, y, z, 7, 1000L, generation, true,
                Arrays.asList(slot(0, "minecraft:stone"), slot(1, "minecraft:dirt")));
    }

    @Test
    void recordThenReadBack() {
        ContainerMarks marks = new ContainerMarks();
        ContainerSnapshot snapshot = syncedSnapshot(SERVER_A_OVERWORLD, 100, 64, -200, 3L);
        marks.record(snapshot);

        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 64, -200));
        assertEquals(snapshot, marks.snapshotFor(SERVER_A_OVERWORLD, 100, 64, -200));
        assertEquals(snapshot, marks.latestSnapshot(SERVER_A_OVERWORLD, 100, 64, -200));
    }

    @Test
    void defaultStateIsNotSynced() {
        ContainerMarks marks = new ContainerMarks();
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 0, 0, 0));
        assertNull(marks.snapshotFor(SERVER_A_OVERWORLD, 0, 0, 0));
    }

    @Test
    void incompleteSnapshotDoesNotCountAsSynced() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(ContainerSnapshot.at(SERVER_A_OVERWORLD, 10, 20, 30, 7, 1000L, 1L, false,
                Arrays.asList(slot(0, "minecraft:stone"))));

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 10, 20, 30));
        // but it is still readable as a reference hint
        assertEquals(1, marks.latestSnapshot(SERVER_A_OVERWORLD, 10, 20, 30).slots().size());
    }

    // ------------------------------------------------------------- keying

    @Test
    void keyedBySourceDimensionAndPosition() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 100, 64, -200, 3L));

        // different position
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 101, 64, -200));
        // different dimension
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_NETHER, 100, 64, -200));
        // different source
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_B_OVERWORLD, 100, 64, -200));
        // the exact key
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 64, -200));
    }

    @Test
    void samePositionDifferentSourcesAreIndependent() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));
        marks.record(syncedSnapshot(SERVER_B_OVERWORLD, 1, 2, 3, 1L));

        marks.invalidateAt(SERVER_A_OVERWORLD, 1, 2, 3);

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_B_OVERWORLD, 1, 2, 3));
    }

    // ------------------------------------------------- invalidation matrix

    @Test
    void invalidateAtDropsTheMarkButKeepsStaleHistory() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 5, 64, 5, 1L));

        marks.invalidateAt(SERVER_A_OVERWORLD, 5, 64, 5);

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 5, 64, 5));
        assertNull(marks.snapshotFor(SERVER_A_OVERWORLD, 5, 64, 5));
        // stale history survives for non-strict timestamped hints
        ContainerSnapshot stale = marks.latestSnapshot(SERVER_A_OVERWORLD, 5, 64, 5);
        assertEquals(5, stale.x());
        assertEquals(1000L, stale.capturedAtMillis());
    }

    @Test
    void invalidateAtTwiceIsIdempotent() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 5, 64, 5, 1L));
        marks.invalidateAt(SERVER_A_OVERWORLD, 5, 64, 5);
        marks.invalidateAt(SERVER_A_OVERWORLD, 5, 64, 5);
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 5, 64, 5));
    }

    @Test
    void newBaselineGenerationInvalidatesOlderSnapshotsInThatChunk() {
        ContainerMarks marks = new ContainerMarks();
        // chunk (6, -13): positions x in [96,111], z in [-208,-193]
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 100, 64, -200, 4L));

        marks.invalidateChunk(SERVER_A_OVERWORLD, 6, -13, 5L);

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 64, -200));
    }

    @Test
    void generationInvalidationSparesOtherChunksSourcesAndCurrentGeneration() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 100, 64, -200, 4L));      // chunk (6, -13)
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 112, 64, -200, 4L));      // chunk (7, -13), adjacent
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 100, 64, -216, 4L));      // chunk (6, -14), adjacent
        marks.record(syncedSnapshot(SERVER_B_OVERWORLD, 100, 64, -200, 4L));      // other source
        marks.record(syncedSnapshot(SERVER_A_NETHER, 100, 64, -200, 4L));         // other dimension

        // a new baseline for the SAME generation (re-announcement of current
        // generation) must not invalidate a snapshot captured under it
        marks.record(ContainerSnapshot.at(SERVER_A_OVERWORLD, 100, 32, -200, 7, 2000L, 5L, true,
                Arrays.<ContainerSnapshot.SlotEntry>asList()));
        marks.invalidateChunk(SERVER_A_OVERWORLD, 6, -13, 5L);

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 64, -200));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 112, 64, -200));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 64, -216));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_B_OVERWORLD, 100, 64, -200));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_NETHER, 100, 64, -200));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 100, 32, -200));
    }

    @Test
    void sessionChangeClearsEverything() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));
        marks.record(ContainerSnapshot.positionUnknown(SERVER_A_OVERWORLD, 7, 1000L, true,
                Arrays.<ContainerSnapshot.SlotEntry>asList()));

        marks.clearAll();

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));
        assertNull(marks.latestSnapshot(SERVER_A_OVERWORLD, 1, 2, 3));
        assertTrue(marks.positionUnknownSnapshots(SERVER_A_OVERWORLD).isEmpty());
    }

    @Test
    void clearSourceDropsOnlyThatSource() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));
        marks.record(syncedSnapshot(SERVER_B_OVERWORLD, 1, 2, 3, 1L));

        marks.clearSource(SERVER_A_OVERWORLD);

        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));
        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_B_OVERWORLD, 1, 2, 3));
    }

    @Test
    void reopeningAfterInvalidationReestablishesSync() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));
        marks.invalidateAt(SERVER_A_OVERWORLD, 1, 2, 3);
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));

        ContainerSnapshot fresh = syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 2L);
        marks.record(fresh);

        assertEquals(ContainerMarks.State.SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));
        assertEquals(fresh, marks.snapshotFor(SERVER_A_OVERWORLD, 1, 2, 3));
    }

    // ------------------------------------------------------- slot updates

    @Test
    void slotUpdateReplacesTheSlotOfTheValidSnapshot() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));

        NbtCompound newItem = item("minecraft:diamond", 5);
        marks.applySlotUpdate(SERVER_A_OVERWORLD, 1, 2, 3, 1, newItem, 5000L);

        ContainerSnapshot updated = marks.snapshotFor(SERVER_A_OVERWORLD, 1, 2, 3);
        assertEquals(newItem, updated.itemFor(1));
        assertEquals(item("minecraft:stone", 1), updated.itemFor(0));
        assertEquals(5000L, updated.capturedAtMillis());
        assertTrue(updated.complete());
    }

    @Test
    void slotUpdateOnStaleSnapshotIsIgnored() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(syncedSnapshot(SERVER_A_OVERWORLD, 1, 2, 3, 1L));
        marks.invalidateAt(SERVER_A_OVERWORLD, 1, 2, 3);

        marks.applySlotUpdate(SERVER_A_OVERWORLD, 1, 2, 3, 1, item("minecraft:diamond", 5), 5000L);

        // the stale snapshot must not be resurrected into a valid one
        assertNull(marks.snapshotFor(SERVER_A_OVERWORLD, 1, 2, 3));
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 1, 2, 3));
        // and its recorded history is unchanged apart from nothing
        assertEquals(1000L, marks.latestSnapshot(SERVER_A_OVERWORLD, 1, 2, 3).capturedAtMillis());
    }

    @Test
    void slotUpdateOnUnknownPositionIsIgnored() {
        ContainerMarks marks = new ContainerMarks();
        marks.applySlotUpdate(SERVER_A_OVERWORLD, 9, 9, 9, 0, item("minecraft:stone", 1), 1L);
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 9, 9, 9));
    }

    // ------------------------------------------------- position unknown

    @Test
    void positionUnknownSnapshotsAreStoredSeparatelyAndNeverMarkAPosition() {
        ContainerMarks marks = new ContainerMarks();
        marks.record(ContainerSnapshot.positionUnknown(SERVER_A_OVERWORLD, 7, 1234L, true,
                Arrays.asList(slot(0, "minecraft:stone"))));

        // no position may claim this observation
        assertEquals(ContainerMarks.State.NOT_SYNCED, marks.state(SERVER_A_OVERWORLD, 0, 0, 0));

        List<ContainerSnapshot> unknown = marks.positionUnknownSnapshots(SERVER_A_OVERWORLD);
        assertEquals(1, unknown.size());
        assertFalse(unknown.get(0).positionKnown());
        assertEquals(7, unknown.get(0).menuId());
        assertTrue(marks.positionUnknownSnapshots(SERVER_B_OVERWORLD).isEmpty());
    }

    @Test
    void nullArgumentsAreRejected() {
        ContainerMarks marks = new ContainerMarks();
        assertThrows(NullPointerException.class, () -> marks.record(null));
        assertThrows(NullPointerException.class,
                () -> marks.applySlotUpdate(SERVER_A_OVERWORLD, 1, 2, 3, 0, null, 1L));
    }

    // helper reuse for preflight-adjacent NBT building
    static NbtCompound blockEntity(String id, int x, int y, int z) {
        NbtCompound compound = new NbtCompound();
        if (id != null) {
            compound.put("id", new NbtString(id));
        }
        compound.put("x", new NbtInt(x));
        compound.put("y", new NbtInt(y));
        compound.put("z", new NbtInt(z));
        return compound;
    }

    static NbtCompound withItems(NbtCompound compound, String itemId) {
        NbtList items = new NbtList();
        NbtCompound entry = new NbtCompound();
        entry.put("id", new NbtString(itemId));
        entry.put("Count", new NbtByte((byte) 1));
        entry.put("Slot", new NbtByte((byte) 0));
        items.add(entry);
        compound.put("Items", items);
        return compound;
    }
}
