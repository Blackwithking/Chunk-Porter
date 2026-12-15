package com.chunkporter.core.entity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RangeSpecs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntitySnapshotRulesTest {

    /** Test-only stand-in for a platform entity. */
    private static class TestEntity {

        private final String name;
        private final int chunkX;
        private final int chunkZ;

        TestEntity(String name, int chunkX, int chunkZ) {
            this.name = name;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Test-only stand-in for the Minecraft player type test at the loader layer. */
    private static final class TestPlayer extends TestEntity {

        TestPlayer(int chunkX, int chunkZ) {
            super("player", chunkX, chunkZ);
        }
    }

    private static final EntitySnapshotRules.ChunkLocator<TestEntity> LOCATOR =
            new EntitySnapshotRules.ChunkLocator<TestEntity>() {
                @Override
                public int chunkX(TestEntity candidate) {
                    return candidate.chunkX;
                }

                @Override
                public int chunkZ(TestEntity candidate) {
                    return candidate.chunkZ;
                }
            };

    @Test
    void selectKeepsOnlyCandidatesInsideRangeInInputOrder() {
        EntitySnapshotRules rules = new EntitySnapshotRules(RangeSpecs.radius(0, 0, 1));
        TestEntity inside = new TestEntity("inside", 1, -1);
        TestEntity outsideX = new TestEntity("outsideX", 2, -1);
        TestEntity outsideZ = new TestEntity("outsideZ", 1, 2);
        TestEntity corner = new TestEntity("corner", -1, 1);

        List<TestEntity> selected = rules.selectInRange(
                Arrays.asList(inside, outsideX, outsideZ, corner), LOCATOR, null);

        assertEquals(Arrays.asList(inside, corner), selected);
    }

    @Test
    void chunkInRangeUsesInclusiveChunkBoundsOfRect() {
        // Chunk bounds -2..1 on both axes (blocks -20..20 -> chunks -2..1).
        RangeSpec range = RangeSpecs.rect(-20, -20, 20, 20);
        EntitySnapshotRules rules = new EntitySnapshotRules(range);

        assertTrue(rules.chunkInRange(-2, -2));
        assertTrue(rules.chunkInRange(-2, 1));
        assertTrue(rules.chunkInRange(1, -2));
        assertTrue(rules.chunkInRange(1, 1));
        assertFalse(rules.chunkInRange(-3, 0));
        assertFalse(rules.chunkInRange(0, 2));
    }

    @Test
    void exclusionPredicateDropsCandidatesEvenInsideRange() {
        EntitySnapshotRules rules = new EntitySnapshotRules(RangeSpecs.radius(0, 0, 2));
        TestPlayer player = new TestPlayer(0, 0);
        TestEntity mob = new TestEntity("mob", 0, 0);

        List<TestEntity> selected = rules.selectInRange(
                Arrays.asList(player, mob), LOCATOR,
                candidate -> candidate instanceof TestPlayer);

        assertEquals(Arrays.asList(mob), selected);
        assertFalse(selected.contains(player), "player must never be selected");
    }

    @Test
    void exclusionPredicateIsAppliedBeforeRangeSoNoFilterCanReincludeAPlayer() {
        // A wide "keep everything" style locator/range cannot rescue an excluded
        // candidate: the predicate runs first and short-circuits.
        EntitySnapshotRules rules = new EntitySnapshotRules(RangeSpecs.fromChunkBounds(-100, -100, 100, 100));
        TestPlayer player = new TestPlayer(0, 0);

        List<TestEntity> selected = rules.selectInRange(
                Arrays.asList(player), LOCATOR,
                candidate -> candidate instanceof TestPlayer);

        assertTrue(selected.isEmpty());
    }

    @Test
    void nullCandidatesAreSkipped() {
        EntitySnapshotRules rules = new EntitySnapshotRules(RangeSpecs.radius(0, 0, 0));
        List<TestEntity> input = new ArrayList<TestEntity>();
        input.add(null);
        input.add(new TestEntity("mob", 0, 0));

        List<TestEntity> selected = rules.selectInRange(input, LOCATOR, null);

        assertEquals(1, selected.size());
        assertEquals("mob", selected.get(0).toString());
    }

    @Test
    void passengerDepthGuardAllowsNestedLevelsAndRejectsTheRootAndTheCap() {
        assertFalse(EntitySnapshotRules.passengerDepthAllowed(0),
                "the root entity is not a passenger");
        assertTrue(EntitySnapshotRules.passengerDepthAllowed(1));
        assertTrue(EntitySnapshotRules.passengerDepthAllowed(
                EntitySnapshotRules.MAX_PASSENGER_DEPTH - 1));
        assertFalse(EntitySnapshotRules.passengerDepthAllowed(
                EntitySnapshotRules.MAX_PASSENGER_DEPTH));
        assertFalse(EntitySnapshotRules.passengerDepthAllowed(-1));
        assertFalse(EntitySnapshotRules.passengerDepthAllowed(Integer.MAX_VALUE));
    }

    @Test
    void nullRangeIsRejected() {
        assertThrows(NullPointerException.class, () -> new EntitySnapshotRules(null));
    }

    @Test
    void nullIterableIsRejected() {
        EntitySnapshotRules rules = new EntitySnapshotRules(RangeSpecs.radius(0, 0, 0));
        assertThrows(NullPointerException.class,
                () -> rules.selectInRange(null, LOCATOR, null));
    }
}
