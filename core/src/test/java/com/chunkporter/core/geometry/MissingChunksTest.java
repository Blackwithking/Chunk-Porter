package com.chunkporter.core.geometry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MissingChunksTest {

    private static Set<ChunkPos> setOf(List<ChunkPos> positions) {
        return new HashSet<ChunkPos>(positions);
    }

    @Test
    void emptyLoadedSetReturnsAllCoveredChunks() {
        RangeSpec radius = RangeSpecs.radius(0, 0, 1); // 3x3 = 9
        Set<ChunkPos> missing = radius.missingChunks(new HashSet<ChunkPos>());
        assertEquals(9, missing.size());
        assertEquals(setOf(radius.enumChunks()), missing);

        RangeSpec rect = RangeSpecs.rect(-20, -20, 20, 20); // 4x4 = 16
        Set<ChunkPos> missingRect = rect.missingChunks(new HashSet<ChunkPos>());
        assertEquals(16, missingRect.size());
        assertEquals(setOf(rect.enumChunks()), missingRect);
    }

    @Test
    void fullyLoadedSetReturnsEmptySetNotNull() {
        RangeSpec radius = RangeSpecs.radius(4, 4, 2); // 5x5 = 25
        Set<ChunkPos> all = setOf(radius.enumChunks());

        Set<ChunkPos> missing = radius.missingChunks(all);
        assertNotNull(missing);
        assertTrue(missing.isEmpty(), "nothing should be missing");
    }

    @Test
    void halfLoadedReturnsExactlyTheComplement() {
        RangeSpec radius = RangeSpecs.radius(0, 0, 1); // 9 chunks
        List<ChunkPos> covered = radius.enumChunks();

        // Load the first 4 (first row z=-1, plus first chunk of z=0).
        Set<ChunkPos> loaded = new HashSet<ChunkPos>(
                covered.subList(0, 4));
        Set<ChunkPos> missing = radius.missingChunks(loaded);

        assertEquals(5, missing.size());
        // Disjoint from loaded, union equals the full coverage.
        for (ChunkPos pos : loaded) {
            assertTrue(!missing.contains(pos),
                    "loaded chunk must not be reported missing: " + pos);
        }
        Set<ChunkPos> union = new HashSet<ChunkPos>(loaded);
        union.addAll(missing);
        assertEquals(setOf(covered), union);

        // Same contract on a rectangle.
        RangeSpec rect = RangeSpecs.rect(0, 0, 31, 31); // 2x2 = 4 chunks
        List<ChunkPos> rectCovered = rect.enumChunks();
        Set<ChunkPos> rectLoaded = new HashSet<ChunkPos>(
                rectCovered.subList(0, 2));
        Set<ChunkPos> rectMissing = rect.missingChunks(rectLoaded);
        assertEquals(2, rectMissing.size());
        assertFalse(rectLoaded.isEmpty());
        for (ChunkPos pos : rectLoaded) {
            assertFalse(rectMissing.contains(pos));
        }
    }
}
