package com.chunkporter.core.container;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtString;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Snapshot value semantics: slot lookup, immutable patching via
 * {@code withSlot}, and the position-unknown factory.
 */
class ContainerSnapshotTest {

    private static final CaptureSource SOURCE = new CaptureSource("server:25565", "minecraft:overworld");

    private static NbtCompound item(String id, int count) {
        NbtCompound compound = new NbtCompound();
        compound.put("id", new NbtString(id));
        compound.put("Count", new NbtByte((byte) count));
        return compound;
    }

    private static ContainerSnapshot.SlotEntry slot(int index, String itemId) {
        return new ContainerSnapshot.SlotEntry(index, item(itemId, 1));
    }

    @Test
    void itemFindsByContainerSlot() {
        ContainerSnapshot snapshot = ContainerSnapshot.at(SOURCE, 10, 64, -10, 4, 1000L, 2L, true,
                Arrays.asList(slot(0, "minecraft:stone"), slot(1, "minecraft:dirt")));

        assertEquals(item("minecraft:stone", 1), snapshot.itemFor(0));
        assertEquals(item("minecraft:dirt", 1), snapshot.itemFor(1));
        assertNull(snapshot.itemFor(2));
    }

    @Test
    void withSlotReplacesExistingSlotWithoutMutatingTheOriginal() {
        ContainerSnapshot original = ContainerSnapshot.at(SOURCE, 10, 64, -10, 4, 1000L, 2L, true,
                Arrays.asList(slot(0, "minecraft:stone"), slot(1, "minecraft:dirt")));
        NbtCompound diamond = item("minecraft:diamond", 5);

        ContainerSnapshot patched = original.withSlot(1, diamond, 9000L);

        assertEquals(diamond, patched.itemFor(1));
        assertEquals(9000L, patched.capturedAtMillis());
        assertEquals(2, patched.slots().size());
        // the original is untouched
        assertEquals(item("minecraft:dirt", 1), original.itemFor(1));
        assertEquals(1000L, original.capturedAtMillis());
    }

    @Test
    void withSlotAppendsUnknownSlotAndKeepsCompleteness() {
        ContainerSnapshot original = ContainerSnapshot.at(SOURCE, 10, 64, -10, 4, 1000L, 2L, true,
                Arrays.asList(slot(0, "minecraft:stone")));

        ContainerSnapshot patched = original.withSlot(12, item("minecraft:glass", 3), 9000L);

        assertEquals(2, patched.slots().size());
        assertEquals(item("minecraft:glass", 3), patched.itemFor(12));
        assertEquals(true, patched.complete());

        ContainerSnapshot partial = ContainerSnapshot.at(SOURCE, 10, 64, -10, 4, 1000L, 2L, false,
                Arrays.<ContainerSnapshot.SlotEntry>asList());
        assertEquals(false, partial.withSlot(0, item("minecraft:stone", 1), 9000L).complete());
    }

    @Test
    void withSlotPreservesGenerationAndKeying() {
        ContainerSnapshot original = ContainerSnapshot.at(SOURCE, 10, 64, -10, 4, 1000L, 7L, true,
                Arrays.asList(slot(0, "minecraft:stone")));

        ContainerSnapshot patched = original.withSlot(0, item("minecraft:dirt", 2), 9000L);

        assertEquals(7L, patched.generation());
        assertEquals(10, patched.x());
        assertEquals(64, patched.y());
        assertEquals(-10, patched.z());
        assertEquals(4, patched.menuId());
        assertEquals(SOURCE, patched.source());
        assertEquals(true, patched.positionKnown());
    }

    @Test
    void chunkCoordinatesAreFloorDivided() {
        ContainerSnapshot snapshot = ContainerSnapshot.at(SOURCE, -1, 64, -16, 4, 1000L, 1L, true,
                Arrays.<ContainerSnapshot.SlotEntry>asList());

        assertEquals(-1, snapshot.chunkX());
        assertEquals(-1, snapshot.chunkZ());
    }

    @Test
    void positionUnknownFactoryFixesCoordinatesAndGeneration() {
        ContainerSnapshot snapshot = ContainerSnapshot.positionUnknown(SOURCE, 9, 1234L, true,
                Arrays.asList(slot(0, "minecraft:stone")));

        assertEquals(false, snapshot.positionKnown());
        assertEquals(0, snapshot.x());
        assertEquals(0, snapshot.y());
        assertEquals(0, snapshot.z());
        assertEquals(0L, snapshot.generation());
        assertEquals(9, snapshot.menuId());
    }

    @Test
    void slotEntriesCompareByValue() {
        assertEquals(slot(0, "minecraft:stone"), slot(0, "minecraft:stone"));
        assertNotEquals(slot(0, "minecraft:stone"), slot(1, "minecraft:stone"));
        assertNotEquals(slot(0, "minecraft:stone"), slot(0, "minecraft:dirt"));
    }

    @Test
    void slotsListIsUnmodifiable() {
        List<ContainerSnapshot.SlotEntry> slots = Arrays.asList(slot(0, "minecraft:stone"));
        ContainerSnapshot snapshot = ContainerSnapshot.at(SOURCE, 0, 0, 0, 1, 1L, 1L, true, slots);

        assertThrows(UnsupportedOperationException.class, () -> snapshot.slots().clear());
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThrows(NullPointerException.class,
                () -> new ContainerSnapshot(null, 0, 0, 0, true, 1, 1L, 1L, true,
                        Arrays.<ContainerSnapshot.SlotEntry>asList()));
        assertThrows(NullPointerException.class,
                () -> new ContainerSnapshot(SOURCE, 0, 0, 0, true, 1, 1L, 1L, true, null));
        assertThrows(NullPointerException.class,
                () -> new ContainerSnapshot.SlotEntry(0, null));
        ContainerSnapshot snapshot = ContainerSnapshot.at(SOURCE, 0, 0, 0, 1, 1L, 1L, true,
                Arrays.asList(slot(0, "minecraft:stone")));
        assertThrows(NullPointerException.class,
                () -> snapshot.withSlot(0, null, 1L));
    }
}
