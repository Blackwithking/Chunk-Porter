package com.chunkporter.core.geometry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure-path tests: invalid arguments must fail fast with messages naming
 * the offending value, while valid-but-unusual inputs (reversed corners) must
 * not throw.
 */
class RangeSpecFailurePathTest {

    @Test
    void negativeRadiusThrowsIllegalArgumentNamingTheValue() {
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> RangeSpecs.radius(0, 0, -1));
        assertNotNull(ex.getMessage());
        assertTrue(ex.getMessage().contains("-1"),
                "message must name the offending value, got: "
                        + ex.getMessage());
        assertTrue(ex.getMessage().contains("r"),
                "message must name the parameter, got: " + ex.getMessage());
        System.out.println("[evidence] radius(0,0,-1) -> IllegalArgumentException: "
                + ex.getMessage());
    }

    @Test
    void negativeRadiusOnConstructorThrowsToo() {
        assertThrows(IllegalArgumentException.class,
                () -> new RadiusSpec(1, 1, -5));
    }

    @Test
    void reversedButValidRectDoesNotThrow() {
        assertDoesNotThrow(() -> RangeSpecs.rect(31, 31, 0, 0));
        assertDoesNotThrow(() -> RangeSpecs.rect(-50, -50, -100, -100));

        // ...and normalization gives the identical spec.
        RectSpec reversed = RangeSpecs.rect(31, 31, 0, 0);
        RectSpec normal = RangeSpecs.rect(0, 0, 31, 31);
        assertEquals(normal.minChunkX(), reversed.minChunkX());
        assertEquals(normal.maxChunkZ(), reversed.maxChunkZ());
        assertEquals(normal.enumChunks(), reversed.enumChunks());
    }

    @Test
    void oversizedRadiusThrowsIllegalStateExceptionOnEnumeration() {
        // r=1024 -> (2*1024+1)^2 = 2049^2 = 4,198,401 chunks > 4,000,000 cap.
        // Long intermediate math detects this without any int overflow.
        RadiusSpec spec = RangeSpecs.radius(0, 0, 1024);
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> spec.enumChunks());
        assertNotNull(ex.getMessage());
        assertTrue(ex.getMessage().contains("4000000"),
                "message must name the cap, got: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("4198401"),
                "message must name the requested count, got: "
                        + ex.getMessage());
        System.out.println("[evidence] radius(0,0,1024).enumChunks() -> IllegalStateException: "
                + ex.getMessage());
    }

    @Test
    void oversizedRectThrowsIllegalStateExceptionOnEnumeration() {
        // Blocks spanning 2500x2500 chunks = 6,250,000 chunks > cap.
        RectSpec spec = RangeSpecs.rect(0, 0, 2500 * 16 - 1, 2500 * 16 - 1);
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> spec.enumChunks());
        assertTrue(ex.getMessage().contains("4000000"));
        System.out.println("[evidence] rect(0,0,39999,39999).enumChunks() -> IllegalStateException: "
                + ex.getMessage());
    }

    @Test
    void sizeGuardAllowsAtCapAndRejectsAboveCap() {
        // Direct guard check: exactly at the cap passes, one above throws.
        // (Avoids allocating 4M ChunkPos objects just to test the boundary.)
        assertDoesNotThrow(() -> RangeSpecs.requireEnumSize(4_000_000L));
        assertThrows(IllegalStateException.class,
                () -> RangeSpecs.requireEnumSize(4_000_001L));
    }
}
