package com.chunkporter.core.geometry;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RectSpecTest {

    @Test
    void negativeCoordinateRectangleUsesFloorDivision() {
        // floorDiv(-100,16) = -7, floorDiv(-50,16) = -4 -> 4x4 chunks.
        RectSpec spec = RangeSpecs.rect(-100, -100, -50, -50);

        assertEquals(-7, spec.minChunkX());
        assertEquals(-7, spec.minChunkZ());
        assertEquals(-4, spec.maxChunkX());
        assertEquals(-4, spec.maxChunkZ());
        assertEquals(-100, spec.minX());
        assertEquals(-100, spec.minZ());
        assertEquals(-50, spec.maxX());
        assertEquals(-50, spec.maxZ());
        assertEquals(16, spec.enumChunks().size());
        assertTrue(spec.contains(new ChunkPos(-7, -7)));
        assertTrue(spec.contains(new ChunkPos(-4, -4)));
        assertFalse(spec.contains(new ChunkPos(-8, -7)));
        assertFalse(spec.contains(new ChunkPos(-3, -4)));
    }

    @Test
    void crossQuadrantRectangleCoversMinus2To1OnBothAxes() {
        // floorDiv(-20,16) = -2, floorDiv(20,16) = 1 -> 4x4 = 16 chunks.
        RectSpec spec = RangeSpecs.rect(-20, -20, 20, 20);

        assertEquals(-2, spec.minChunkX());
        assertEquals(-2, spec.minChunkZ());
        assertEquals(1, spec.maxChunkX());
        assertEquals(1, spec.maxChunkZ());
        List<ChunkPos> chunks = spec.enumChunks();
        assertEquals(16, chunks.size());
        assertEquals(new ChunkPos(-2, -2), chunks.get(0));
        assertEquals(new ChunkPos(1, 1), chunks.get(chunks.size() - 1));
    }

    @Test
    void cornerOrderDoesNotMatter() {
        RectSpec a = RangeSpecs.rect(10, 20, -30, -5);
        RectSpec b = RangeSpecs.rect(-30, -5, 10, 20);

        assertEquals(a.minX(), b.minX());
        assertEquals(a.minZ(), b.minZ());
        assertEquals(a.maxX(), b.maxX());
        assertEquals(a.maxZ(), b.maxZ());
        assertEquals(a.minChunkX(), b.minChunkX());
        assertEquals(a.minChunkZ(), b.minChunkZ());
        assertEquals(a.maxChunkX(), b.maxChunkX());
        assertEquals(a.maxChunkZ(), b.maxChunkZ());
        assertEquals(a.enumChunks(), b.enumChunks());
    }

    @Test
    void blockOnChunkBoundaryIsIncluded() {
        // Block 16 is the first block of chunk 1.
        List<ChunkPos> atBoundary = RangeSpecs.rect(16, 16, 16, 16).enumChunks();
        assertEquals(1, atBoundary.size());
        assertEquals(new ChunkPos(1, 1), atBoundary.get(0));

        // Blocks 0..15 are exactly chunk 0.
        List<ChunkPos> originChunk = RangeSpecs.rect(0, 0, 15, 15).enumChunks();
        assertEquals(1, originChunk.size());
        assertEquals(new ChunkPos(0, 0), originChunk.get(0));

        // Block -1 is the last block of chunk -1.
        List<ChunkPos> negative = RangeSpecs.rect(-1, -1, -1, -1).enumChunks();
        assertEquals(1, negative.size());
        assertEquals(new ChunkPos(-1, -1), negative.get(0));
    }

    @Test
    void fromChunkBoundsMatchesEquivalentRectangle() {
        RectSpec direct = RangeSpecs.fromChunkBounds(-7, -7, -4, -4);
        RectSpec viaBlocks = RangeSpecs.rect(-100, -100, -50, -50);

        assertEquals(-7, direct.minChunkX());
        assertEquals(-4, direct.maxChunkX());
        assertEquals(viaBlocks.enumChunks(), direct.enumChunks());
    }

    @Test
    void enumerationOrderIsAscendingZThenAscendingX() {
        RectSpec spec = RangeSpecs.rect(-20, -20, 20, 20);
        List<ChunkPos> chunks = spec.enumChunks();

        assertEquals(new ChunkPos(-2, -2), chunks.get(0));
        // 4 chunks per z row -> index 4 starts the second row.
        assertEquals(new ChunkPos(-2, -1), chunks.get(4));
        assertEquals(new ChunkPos(1, 1), chunks.get(chunks.size() - 1));
        assertEquals(chunks, spec.enumChunks());
    }
}
