package com.chunkporter.core.cport;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CportRoundtripTest {

    @Test
    void fullContainerRoundtripsWithDeepEquality(@TempDir Path dir) throws Exception {
        CportContainer original = CportTestFixtures.sampleContainer();
        Path file = dir.resolve("sample.cport");
        CportWriter.write(original, file);

        CportContainer reread = CportReader.read(file);

        assertEquals(original.header(), reread.header());
        assertEquals(3, reread.chunkCount());
        // List.equals is element-wise; ChunkEntry.equals is deep on the Data compound
        assertEquals(original.chunks(), reread.chunks());
    }

    @Test
    void everyHeaderFieldSurvives(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sample.cport");
        CportWriter.write(CportTestFixtures.sampleContainer(), file);

        CportHeader h = CportReader.read(file).header();
        assertEquals(1, h.formatVersion());
        assertEquals(CportTestFixtures.SOURCE_MC, h.sourceMC());
        assertEquals(CportTestFixtures.SOURCE_LOADER, h.sourceLoader());
        assertEquals(CportTestFixtures.fingerprint("chunkporter@1.0.0-alpha.1", "jei@15.2.0.27"),
                h.modFingerprint());
        assertEquals(CportTestFixtures.DIM, h.dim());
        assertEquals("radius", h.rangeMode());
        assertEquals(10, h.centerX());
        assertEquals(-5, h.centerZ());
        assertEquals(8, h.radius());
        assertEquals("original", h.coordMode());
    }

    @Test
    void rectModeHeaderRoundtrips(@TempDir Path dir) throws Exception {
        CportHeader header = CportHeader.rect("1.7.10", "forge-10.13.4.1614",
                CportTestFixtures.fingerprint("chunkporter@1.0.0-alpha.1"),
                CportTestFixtures.DIM, -3, 7, 12, 20, CportHeader.COORD_MODE_ORIGIN);
        CportContainer container = new CportContainer(header);
        container.add(new ChunkEntry(-3, 7, CportTestFixtures.canonicalChunk(-3, 7)));

        Path file = dir.resolve("rect.cport");
        CportWriter.write(container, file);

        CportContainer reread = CportReader.read(file);
        assertEquals(header, reread.header());
        assertEquals("rect", reread.header().rangeMode());
        assertEquals(-3, reread.header().x1());
        assertEquals(7, reread.header().z1());
        assertEquals(12, reread.header().x2());
        assertEquals(20, reread.header().z2());
        assertEquals(container.chunks(), reread.chunks());
    }

    @Test
    void emptyContainerRoundtrips(@TempDir Path dir) throws Exception {
        CportContainer container = new CportContainer(CportTestFixtures.radiusHeader());
        Path file = dir.resolve("empty.cport");
        CportWriter.write(container, file);

        CportContainer reread = CportReader.read(file);
        assertEquals(container.header(), reread.header());
        assertEquals(0, reread.chunkCount());
        assertTrue(reread.chunks().isEmpty());
    }

    @Test
    void chunksViewIsUnmodifiable() throws Exception {
        CportContainer container = CportTestFixtures.sampleContainer();
        assertThrows(UnsupportedOperationException.class, () -> container.chunks().clear());
    }
}
