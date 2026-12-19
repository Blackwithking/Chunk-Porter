package com.chunkporter.core.nbt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** Unit tests for the semantic comparator behind {@code tools/nbtdiff}. */
class NbtDifferTest {

    @Test
    void compoundOrderAndWhitelistedFieldsDoNotMatter() {
        NbtCompound left = new NbtCompound();
        left.put("b", new NbtInt(2));
        left.put("a", new NbtInt(1));
        left.put("SkyLight", new NbtByteArray(new byte[] {1, 2}));
        left.put("LastUpdate", new NbtLong(100L));
        NbtCompound display = new NbtCompound();
        display.put("LastUpdateTime", new NbtLong(7L));
        left.put("display", display);

        NbtCompound right = new NbtCompound();
        right.put("a", new NbtInt(1));
        right.put("b", new NbtInt(2));
        right.put("SkyLight", new NbtByteArray(new byte[] {9, 9}));
        right.put("LastUpdate", new NbtLong(999L));
        NbtCompound displayRight = new NbtCompound();
        displayRight.put("LastUpdateTime", new NbtLong(8L));
        right.put("display", displayRight);

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertTrue(result.equal(), () -> "expected equal, got " + result.differences());
    }

    @Test
    void oneDifferentFieldIsReportedWithItsPath() {
        NbtCompound leftSection = new NbtCompound();
        leftSection.put("Y", new NbtByte((byte) 0));
        NbtCompound leftStates = new NbtCompound();
        NbtList leftPalette = new NbtList();
        NbtCompound stone = new NbtCompound();
        stone.put("Name", new NbtString("minecraft:stone"));
        leftPalette.add(stone);
        leftStates.put("palette", leftPalette);
        leftSection.put("block_states", leftStates);
        NbtList leftSections = new NbtList();
        leftSections.add(leftSection);
        NbtCompound left = new NbtCompound();
        left.put("sections", leftSections);

        NbtCompound rightSection = new NbtCompound();
        rightSection.put("Y", new NbtByte((byte) 0));
        NbtCompound rightStates = new NbtCompound();
        NbtList rightPalette = new NbtList();
        NbtCompound gold = new NbtCompound();
        gold.put("Name", new NbtString("minecraft:gold_block"));
        rightPalette.add(gold);
        rightStates.put("palette", rightPalette);
        rightSection.put("block_states", rightStates);
        NbtList rightSections = new NbtList();
        rightSections.add(rightSection);
        NbtCompound right = new NbtCompound();
        right.put("sections", rightSections);

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertFalse(result.equal());
        assertEquals(1, result.size());
        assertEquals("sections[0].block_states.palette[0].Name",
                result.differences().get(0).path());
        assertTrue(result.differences().get(0).detail().contains("minecraft:stone"));
        assertTrue(result.differences().get(0).detail().contains("minecraft:gold_block"));
    }

    @Test
    void orderedListsAreOrderSensitiveUnlessDeclaredUnordered() {
        NbtCompound left = new NbtCompound();
        NbtList leftData = new NbtList();
        leftData.add(new NbtInt(1));
        leftData.add(new NbtInt(2));
        left.put("Data", leftData);

        NbtCompound right = new NbtCompound();
        NbtList rightData = new NbtList();
        rightData.add(new NbtInt(2));
        rightData.add(new NbtInt(1));
        right.put("Data", rightData);

        assertFalse(NbtDiffer.diff(left, right).equal());

        NbtDiffer.Result unordered = NbtDiffer.diff(left, right,
                NbtDiffer.Options.defaults().withUnorderedLists("Data"));
        assertTrue(unordered.equal(), () -> "got " + unordered.differences());
    }

    @Test
    void tagTypesAreComparedExactly() {
        NbtCompound left = new NbtCompound();
        left.put("value", new NbtByte((byte) 1));
        NbtCompound right = new NbtCompound();
        right.put("value", new NbtInt(1));

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertFalse(result.equal());
        assertEquals("value", result.differences().get(0).path());
        assertTrue(result.differences().get(0).detail().contains("BYTE"));
        assertTrue(result.differences().get(0).detail().contains("INT"));
    }

    @Test
    void whitelistIgnoresLightButStillReportsContent() {
        NbtCompound left = new NbtCompound();
        left.put("SkyLight", new NbtByteArray(new byte[] {15, 15}));
        left.put("BlockLight", new NbtByteArray(new byte[] {0, 0}));
        left.put("isLightOn", new NbtByte((byte) 1));
        NbtCompound leftSection = new NbtCompound();
        leftSection.put("Name", new NbtString("minecraft:stone"));
        left.put("section", leftSection);

        NbtCompound right = new NbtCompound();
        right.put("SkyLight", new NbtByteArray(new byte[] {0, 1}));
        right.put("BlockLight", new NbtByteArray(new byte[] {4, 4}));
        right.put("isLightOn", new NbtByte((byte) 1));
        NbtCompound rightSection = new NbtCompound();
        rightSection.put("Name", new NbtString("minecraft:dirt"));
        right.put("section", rightSection);

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertFalse(result.equal());
        assertEquals(1, result.size());
        assertEquals("section.Name", result.differences().get(0).path());
    }

    @Test
    void unorderedListReportsUnmatchedElements() {
        NbtCompound leftEntity = new NbtCompound();
        leftEntity.put("id", new NbtString("minecraft:pig"));
        NbtCompound rightEntity = new NbtCompound();
        rightEntity.put("id", new NbtString("minecraft:pig"));
        NbtCompound extra = new NbtCompound();
        extra.put("id", new NbtString("minecraft:armor_stand"));

        NbtCompound left = new NbtCompound();
        NbtList leftEntities = new NbtList();
        leftEntities.add(leftEntity);
        leftEntities.add(extra);
        left.put("Entities", leftEntities);

        NbtCompound right = new NbtCompound();
        NbtList rightEntities = new NbtList();
        rightEntities.add(rightEntity);
        right.put("Entities", rightEntities);

        NbtDiffer.Result result = NbtDiffer.diff(left, right,
                NbtDiffer.Options.defaults().withUnorderedLists("Entities"));

        assertFalse(result.equal());
        assertEquals(1, result.size());
        assertTrue(result.differences().get(0).detail().contains("unmatched left element"));
        assertTrue(result.differences().get(0).detail().contains("armor_stand"));
    }

    @Test
    void differenceReportIsCapped() {
        NbtCompound left = new NbtCompound();
        NbtCompound right = new NbtCompound();
        for (int i = 0; i < 10; i++) {
            left.put("k" + i, new NbtInt(i));
            right.put("k" + i, new NbtInt(i + 1));
        }
        NbtDiffer.Result result = NbtDiffer.diff(left, right,
                NbtDiffer.Options.defaults().withMaxDifferences(3));

        assertEquals(3, result.size());
        assertTrue(result.truncated());
        // Sorted key order keeps the cap deterministic.
        assertEquals(Arrays.asList("k0", "k1", "k2"),
                Arrays.asList(result.differences().get(0).path(),
                        result.differences().get(1).path(),
                        result.differences().get(2).path()));
    }

    @Test
    void timestampAndBookkeepingKeysAreWhitelistedAtDepth() {
        NbtCompound left = new NbtCompound();
        NbtCompound leftInner = new NbtCompound();
        leftInner.put("LastPulse", new NbtLong(11L));
        leftInner.put("last_update", new NbtLong(12L));
        leftInner.put("keepPacked", new NbtByte((byte) 0));
        leftInner.put("payload", new NbtInt(7));
        left.put("block_entity", leftInner);

        NbtCompound right = new NbtCompound();
        NbtCompound rightInner = new NbtCompound();
        rightInner.put("LastPulse", new NbtLong(900L));
        rightInner.put("last_update", new NbtLong(901L));
        rightInner.put("keepPacked", new NbtByte((byte) 1));
        rightInner.put("payload", new NbtInt(7));
        right.put("block_entity", rightInner);

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertTrue(result.equal(), () -> "expected equal, got " + result.differences());
    }

    @Test
    void absentItemsEqualsEmptyListButOnlyForListMembers() {
        NbtCompound left = new NbtCompound();
        NbtCompound leftContainer = new NbtCompound();
        leftContainer.put("id", new NbtString("minecraft:chest"));
        left.put("container", leftContainer);

        NbtCompound right = new NbtCompound();
        NbtCompound rightContainer = new NbtCompound();
        rightContainer.put("id", new NbtString("minecraft:chest"));
        rightContainer.put("Items", new NbtList());
        right.put("container", rightContainer);

        assertTrue(NbtDiffer.diff(left, right).equal(),
                () -> "absent Items vs empty Items list must be equal");

        NbtCompound rightWithItems = new NbtCompound();
        NbtList nonEmpty = new NbtList();
        nonEmpty.add(new NbtInt(1));
        rightWithItems.put("Items", nonEmpty);
        assertFalse(NbtDiffer.diff(left, rightWithItems).equal(),
                "absent vs non-empty Items is a real difference");
    }

    @Test
    void absentNonWhitelistedMemberIsStillReported() {
        NbtCompound left = new NbtCompound();
        NbtCompound right = new NbtCompound();
        right.put("Fuel", new NbtList());

        NbtDiffer.Result result = NbtDiffer.diff(left, right);

        assertFalse(result.equal());
        assertEquals("Fuel", result.differences().get(0).path());
        assertTrue(result.differences().get(0).detail().contains("missing on left"));
    }

    @Test
    void callerIgnoredKeysAreMergedWithTheDefaults() {
        NbtCompound left = new NbtCompound();
        left.put("TickingBlocks", new NbtInt(3));
        left.put("content", new NbtInt(1));
        NbtCompound right = new NbtCompound();
        right.put("TickingBlocks", new NbtInt(9));
        right.put("content", new NbtInt(1));

        assertFalse(NbtDiffer.diff(left, right).equal());

        NbtDiffer.Options options = NbtDiffer.Options.defaults()
                .withIgnoredKeys("TickingBlocks");
        assertTrue(options.ignoredKeys().contains("SkyLight"),
                "caller keys must not replace the default whitelist");
        assertTrue(NbtDiffer.diff(left, right, options).equal());
    }

    @Test
    void whitelistAndOptionsAreImmutable() {
        assertThrows(UnsupportedOperationException.class,
                () -> NbtDiffer.DEFAULT_IGNORED_KEYS.add("custom"));
        assertThrows(UnsupportedOperationException.class,
                () -> NbtDiffer.Options.defaults().ignoredKeys().add("custom"));
        assertThrows(IllegalArgumentException.class,
                () -> NbtDiffer.Options.defaults().withMaxDifferences(0));
    }
}
