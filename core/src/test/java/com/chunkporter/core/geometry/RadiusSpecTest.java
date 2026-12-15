package com.chunkporter.core.geometry;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadiusSpecTest {

    @Test
    void zeroRadiusEnumeratesExactlyTheCenterChunk() {
        RadiusSpec spec = new RadiusSpec(5, -3, 0);
        List<ChunkPos> chunks = spec.enumChunks();

        assertEquals(1, chunks.size());
        assertEquals(new ChunkPos(5, -3), chunks.get(0));
        assertTrue(spec.contains(new ChunkPos(5, -3)));
        assertFalse(spec.contains(new ChunkPos(6, -3)));
        assertFalse(spec.contains(new ChunkPos(5, -4)));
    }

    @Test
    void radius8Enumerates289ChunksAllInBoundsNoDuplicates() {
        RadiusSpec spec = new RadiusSpec(0, 0, 8);
        List<ChunkPos> chunks = spec.enumChunks();

        assertEquals(289, chunks.size());
        Set<ChunkPos> unique = new HashSet<ChunkPos>(chunks);
        assertEquals(289, unique.size(), "duplicate chunks in enumeration");
        for (ChunkPos pos : chunks) {
            assertTrue(pos.chunkX() >= -8 && pos.chunkX() <= 8,
                    "x out of bounds: " + pos);
            assertTrue(pos.chunkZ() >= -8 && pos.chunkZ() <= 8,
                    "z out of bounds: " + pos);
            assertTrue(spec.contains(pos));
        }
    }

    @Test
    void enumerationOrderIsAscendingZThenAscendingX() {
        RadiusSpec spec = new RadiusSpec(0, 0, 8);
        List<ChunkPos> chunks = spec.enumChunks();

        // First element: smallest z, smallest x.
        assertEquals(new ChunkPos(-8, -8), chunks.get(0));
        // Row-major: 17 elements per z row, so index 17 starts row z=-7.
        assertEquals(new ChunkPos(-8, -7), chunks.get(17));
        // Last element: largest z, largest x.
        assertEquals(new ChunkPos(8, 8), chunks.get(chunks.size() - 1));

        // Full order check: stable across calls too.
        assertEquals(chunks, spec.enumChunks());
    }

    @Test
    void chunkPosValueSemantics() {
        ChunkPos a = new ChunkPos(3, -7);
        ChunkPos b = new ChunkPos(3, -7);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals("3,-7", a.toString());
        assertEquals(3, a.chunkX());
        assertEquals(-7, a.chunkZ());
    }
}
