package com.chunkporter.core.container;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preflight predicate cases: vanilla chest / furnace / sign / jukebox,
 * unknown modded block entities, synced positions, and the chunk-level
 * listing.
 */
class PreflightRulesTest {

    private static final CaptureSource SOURCE = new CaptureSource("server-a:25565", "minecraft:overworld");

    private static final Set<String> MENU_CAPABLE = new HashSet<String>(Arrays.asList(
            "minecraft:chest", "minecraft:trapped_chest", "minecraft:furnace",
            "minecraft:barrel", "minecraft:shulker_box", "minecraft:lectern", "minecraft:beacon"));

    private static final Set<String> CONTENT_FREE = new HashSet<String>(Arrays.asList(
            "minecraft:sign", "minecraft:skull", "minecraft:banner", "minecraft:bed",
            "minecraft:beehive", "minecraft:campfire", "minecraft:ender_chest"));

    private static NbtCompound blockEntity(String id, int x, int y, int z) {
        NbtCompound compound = new NbtCompound();
        if (id != null) {
            compound.put("id", new NbtString(id));
        }
        compound.put("x", new NbtInt(x));
        compound.put("y", new NbtInt(y));
        compound.put("z", new NbtInt(z));
        return compound;
    }

    private static NbtCompound item(String id, int count) {
        NbtCompound compound = new NbtCompound();
        compound.put("id", new NbtString(id));
        compound.put("Count", new NbtByte((byte) count));
        return compound;
    }

    private static NbtCompound withItems(NbtCompound compound, String itemId) {
        NbtList items = new NbtList();
        NbtCompound entry = new NbtCompound();
        entry.put("id", new NbtString(itemId));
        entry.put("Count", new NbtByte((byte) 1));
        entry.put("Slot", new NbtByte((byte) 0));
        items.add(entry);
        compound.put("Items", items);
        return compound;
    }

    // ------------------------------------------------------------- classify

    @Test
    void unopenedChestIsListedNotSynced() {
        NbtCompound chest = blockEntity("minecraft:chest", 1, 64, 1);
        assertEquals(PreflightRules.Decision.NOT_SYNCED,
                PreflightRules.classify("minecraft:chest", chest,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void syncedChestIsNotListed() {
        NbtCompound chest = blockEntity("minecraft:chest", 1, 64, 1);
        assertEquals(PreflightRules.Decision.SYNCED,
                PreflightRules.classify("minecraft:chest", chest,
                        ContainerMarks.State.SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void furnaceWithItemsListedBecauseOfItemFields() {
        // a furnace carries an Items list even though its type is also menu capable
        NbtCompound furnace = withItems(blockEntity("minecraft:furnace", 2, 64, 2), "minecraft:iron_ingot");
        assertEquals(PreflightRules.Decision.NOT_SYNCED,
                PreflightRules.classify("minecraft:furnace", furnace,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void contentFreeSignIsNotListed() {
        NbtCompound sign = blockEntity("minecraft:sign", 3, 64, 3);
        sign.put("Text1", new NbtString("{\"text\":\"hello\"}"));
        assertEquals(PreflightRules.Decision.NOT_CONTENT_BEARING,
                PreflightRules.classify("minecraft:sign", sign,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void unknownModdedBlockEntityIsUnverifiable() {
        NbtCompound modded = blockEntity("somemod:machine", 4, 64, 4);
        assertEquals(PreflightRules.Decision.UNVERIFIABLE,
                PreflightRules.classify("somemod:machine", modded,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void moddedBlockEntityWithItemListIsNotSyncedNotUnverifiable() {
        // observed item-shaped data makes the content verifiable, so it is a plain NOT_SYNCED
        NbtCompound modded = withItems(blockEntity("somemod:crate", 5, 64, 5), "minecraft:stone");
        assertEquals(PreflightRules.Decision.NOT_SYNCED,
                PreflightRules.classify("somemod:crate", modded,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void moddedBlockEntityWithRenamedItemListIsDetected() {
        // the item list uses a non-vanilla field name; the structural
        // id+Count shape must still be recognized
        NbtCompound modded = blockEntity("somemod:drawer", 6, 64, 6);
        NbtList internal = new NbtList();
        internal.add(item("minecraft:oak_log", 64));
        modded.put("InternalStacks", internal);

        assertEquals(PreflightRules.Decision.NOT_SYNCED,
                PreflightRules.classify("somemod:drawer", modded,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void entityListIsNotMistakenForAnItemList() {
        // beehives carry a Bees list whose compounds have an id but no Count
        NbtCompound beehive = blockEntity("minecraft:beehive", 7, 64, 7);
        NbtList bees = new NbtList();
        NbtCompound bee = new NbtCompound();
        bee.put("id", new NbtString("minecraft:bee"));
        NbtCompound entityData = new NbtCompound();
        entityData.put("id", new NbtString("minecraft:bee"));
        bee.put("EntityData", entityData);
        bees.add(bee);
        beehive.put("Bees", bees);

        assertEquals(PreflightRules.Decision.NOT_CONTENT_BEARING,
                PreflightRules.classify("minecraft:beehive", beehive,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void jukeboxWithRecordIsListedViaKnownItemField() {
        NbtCompound jukebox = blockEntity("somemod:jukebox_like", 8, 64, 8);
        jukebox.put("RecordItem", item("minecraft:music_disc_cat", 1));
        assertEquals(PreflightRules.Decision.NOT_SYNCED,
                PreflightRules.classify("somemod:jukebox_like", jukebox,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    @Test
    void blockEntityWithoutIdIsUnverifiable() {
        NbtCompound anonymous = blockEntity(null, 9, 64, 9);
        assertEquals(PreflightRules.Decision.UNVERIFIABLE,
                PreflightRules.classify(null, anonymous,
                        ContainerMarks.State.NOT_SYNCED, MENU_CAPABLE, CONTENT_FREE));
    }

    // ---------------------------------------------------------- listUnsynced

    @Test
    void chunkListingListsOnlyUnsyncedContentBearers() {
        ContainerMarks marks = new ContainerMarks();
        // opened and synced chest at (1,64,1)
        marks.record(ContainerSnapshot.at(SOURCE, 1, 64, 1, 3, 1000L, 2L, true,
                Collections.<ContainerSnapshot.SlotEntry>emptyList()));

        List<NbtCompound> blockEntities = Arrays.asList(
                withItems(blockEntity("minecraft:furnace", 2, 64, 2), "minecraft:iron_ingot"),
                blockEntity("minecraft:sign", 3, 64, 3),
                blockEntity("somemod:machine", 4, 64, 4),
                blockEntity("minecraft:chest", 1, 64, 1));

        List<PreflightRules.PreflightEntry> listed =
                PreflightRules.listUnsynced(SOURCE, blockEntities, marks, MENU_CAPABLE, CONTENT_FREE);

        assertEquals(2, listed.size());
        assertEquals(2, listed.get(0).x());
        assertEquals("minecraft:furnace", listed.get(0).blockEntityTypeId());
        assertEquals(PreflightRules.Decision.NOT_SYNCED, listed.get(0).decision());
        assertEquals("somemod:machine", listed.get(1).blockEntityTypeId());
        assertEquals(PreflightRules.Decision.UNVERIFIABLE, listed.get(1).decision());
        // the synced chest and the content-free sign are absent
    }

    @Test
    void chunkListingSkipsBlockEntitiesWithoutCoordinates() {
        NbtCompound noCoords = new NbtCompound();
        noCoords.put("id", new NbtString("minecraft:chest"));

        List<PreflightRules.PreflightEntry> listed = PreflightRules.listUnsynced(
                SOURCE, Collections.singletonList(noCoords),
                new ContainerMarks(), MENU_CAPABLE, CONTENT_FREE);

        assertTrue(listed.isEmpty());
    }

    @Test
    void chunkListingHandlesNullAndEmptyInput() {
        ContainerMarks marks = new ContainerMarks();
        assertTrue(PreflightRules.listUnsynced(SOURCE, null, marks, MENU_CAPABLE, CONTENT_FREE).isEmpty());
        assertTrue(PreflightRules.listUnsynced(SOURCE,
                Collections.<NbtCompound>emptyList(), marks, MENU_CAPABLE, CONTENT_FREE).isEmpty());
    }

    @Test
    void chunkListingCoordinatesSurviveNegativePositions() {
        ContainerMarks marks = new ContainerMarks();
        List<NbtCompound> blockEntities = Collections.singletonList(
                blockEntity("minecraft:barrel", -100, -32, -200));

        PreflightRules.PreflightEntry entry = PreflightRules.listUnsynced(
                SOURCE, blockEntities, marks, MENU_CAPABLE, CONTENT_FREE).get(0);

        assertEquals(-100, entry.x());
        assertEquals(-32, entry.y());
        assertEquals(-200, entry.z());

        // marks are per-source: an export under another source sees the same barrel as unsynced
        List<PreflightRules.PreflightEntry> otherSource = PreflightRules.listUnsynced(
                new CaptureSource("other:25565", "minecraft:overworld"),
                blockEntities, marks, MENU_CAPABLE, CONTENT_FREE);
        assertEquals(1, otherSource.size());
        assertEquals(-100, otherSource.get(0).x());
    }
}
