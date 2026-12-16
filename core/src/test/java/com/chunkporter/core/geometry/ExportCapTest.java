package com.chunkporter.core.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ExportCapTest {

    @Test
    void defaultCeilingIs64x64Chunks() {
        ExportCap cap = new ExportCap(ExportCap.DEFAULT_MAX_CHUNKS);
        assertEquals(4096, cap.maxChunks());
        assertTrue(cap.allows(4096));
        assertFalse(cap.allows(4097));
    }

    @Test
    void radiusCountsAreExactSquares() {
        assertEquals(1, ExportCap.radiusChunkCount(0));
        assertEquals(9, ExportCap.radiusChunkCount(1));
        assertEquals(289, ExportCap.radiusChunkCount(8));
        assertEquals(3969, ExportCap.radiusChunkCount(31));
        assertEquals(4225, ExportCap.radiusChunkCount(32));
        assertEquals(4_198_401L, ExportCap.radiusChunkCount(1024));
    }

    @Test
    void rectCountsIgnoreCornerOrderAndUseLongMath() {
        assertEquals(256, ExportCap.rectChunkCount(0, 0, 15, 15));
        assertEquals(256, ExportCap.rectChunkCount(15, 15, 0, 0));
        assertEquals(16, ExportCap.rectChunkCount(-4, -8, -1, -5));
        // Full int span is 2^32 x 2^32 chunks: must saturate, never wrap to a small
        // number that would look allowed.
        long span = ExportCap.rectChunkCount(Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(Long.MAX_VALUE, span);
        assertEquals(Long.MAX_VALUE, ExportCap.radiusChunkCount(Integer.MAX_VALUE));
    }

    @Test
    void violationNamesCountLimitAndConfigKey() {
        ExportCap cap = new ExportCap(4096);
        String message = cap.violation(4225, "radius 32 around chunk 0,0");

        assertFalse(message == null, "expected a violation message");
        assertTrue(message.contains("4225"), message);
        assertTrue(message.contains("4096"), message);
        assertTrue(message.contains(ExportCap.CONFIG_KEY), message);
        assertTrue(message.contains("chunkporter-server.toml"), message);
    }

    @Test
    void withinCapHasNoViolation() {
        ExportCap cap = new ExportCap(64);
        assertNull(cap.violation(64, "a 8x8 rect"));
        assertNull(cap.violation(0, "an empty rect"));
    }

    @Test
    void invalidArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ExportCap(0));
        assertThrows(IllegalArgumentException.class, () -> ExportCap.radiusChunkCount(-1));
        assertThrows(IllegalArgumentException.class, () -> new ExportCap(10).violation(-1, "x"));
    }
}
