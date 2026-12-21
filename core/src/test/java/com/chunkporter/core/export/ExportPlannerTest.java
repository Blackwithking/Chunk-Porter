package com.chunkporter.core.export;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpecs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure planning rules: chunk lists, missing diff, naming, header, warnings. */
class ExportPlannerTest {

    private static final LocalDateTime STAMP = LocalDateTime.of(2026, 12, 16, 13, 45, 7);

    private static ExportRequest radiusRequest(int centerX, int centerZ, int r, boolean strict) {
        return new ExportRequest(RangeSpecs.radius(centerX, centerZ, r),
                "minecraft:overworld", null, strict);
    }

    // ------------------------------------------------------------- chunk list

    @Test
    void chunksFollowRangeEnumerationOrder() {
        List<ChunkPos> chunks = ExportPlanner.chunks(radiusRequest(5, -2, 1, false));

        assertEquals(9, chunks.size());
        // ascending z, then ascending x
        assertEquals(new ChunkPos(4, -3), chunks.get(0));
        assertEquals(new ChunkPos(6, -3), chunks.get(2));
        assertEquals(new ChunkPos(4, -1), chunks.get(6));
        assertEquals(new ChunkPos(6, -1), chunks.get(8));
    }

    @Test
    void rectChunksComeFromBlockCorners() {
        ExportRequest request = new ExportRequest(RangeSpecs.rect(0, 0, 64, 64),
                "minecraft:overworld", null, false);

        List<ChunkPos> chunks = ExportPlanner.chunks(request);

        assertEquals(25, chunks.size());
        assertEquals(new ChunkPos(0, 0), chunks.get(0));
        assertEquals(new ChunkPos(4, 4), chunks.get(24));
    }

    @Test
    void missingChunksAreRangeMinusAvailableInRangeOrder() {
        ExportRequest request = radiusRequest(0, 0, 1, false);
        Set<ChunkPos> available = new LinkedHashSet<ChunkPos>(Arrays.asList(
                new ChunkPos(0, 0), new ChunkPos(1, 0), new ChunkPos(-1, 1)));

        List<ChunkPos> missing = ExportPlanner.missingChunks(request, available);

        assertEquals(Arrays.asList(
                new ChunkPos(-1, -1), new ChunkPos(0, -1), new ChunkPos(1, -1),
                new ChunkPos(-1, 0), new ChunkPos(0, 1), new ChunkPos(1, 1)), missing);
    }

    @Test
    void missingChunksEmptyWhenEverythingAvailable() {
        ExportRequest request = radiusRequest(0, 0, 1, false);
        Set<ChunkPos> available = new LinkedHashSet<ChunkPos>(request.range().enumChunks());

        assertTrue(ExportPlanner.missingChunks(request, available).isEmpty());
    }

    // --------------------------------------------------------------- naming

    @Test
    void defaultFileNameEncodesDimensionAndTimestamp() {
        assertEquals("cport-minecraft_overworld-20261216-134507.cport",
                ExportPlanner.defaultFileName("minecraft:overworld", STAMP));
        assertEquals("cport-minecraft_the_nether-20261216-134507.cport",
                ExportPlanner.defaultFileName("minecraft:the_nether", STAMP));
    }

    @Test
    void overrideKeepsOrAddsTheCportSuffix() {
        assertEquals("my_base.cport",
                ExportPlanner.exportFileName("my_base", "minecraft:overworld", STAMP));
        assertEquals("my_base.cport",
                ExportPlanner.exportFileName("my_base.cport", "minecraft:overworld", STAMP));
        assertEquals("my_base.cport",
                ExportPlanner.exportFileName("my_base.CPORT", "minecraft:overworld", STAMP));
    }

    @Test
    void nullOverrideFallsBackToDefaultName() {
        assertEquals(ExportPlanner.defaultFileName("minecraft:overworld", STAMP),
                ExportPlanner.exportFileName(null, "minecraft:overworld", STAMP));
    }

    @Test
    void overrideIsSanitizedToASafeSegment() {
        // path separators cannot survive, so this is one flat file name
        assertEquals(".._a_b_c.cport",
                ExportPlanner.exportFileName("../a:b/c", "minecraft:overworld", STAMP));
        // "." and ".." can never name a directory
        assertEquals("_.cport",
                ExportPlanner.exportFileName("..", "minecraft:overworld", STAMP));
    }

    @Test
    void windowsSafeSegmentReplacesIllegalAndControlCharacters() {
        assertEquals("a_b_c___", ExportPlanner.windowsSafeSegment("a:b/c*?|"));
        assertEquals("save", ExportPlanner.windowsSafeSegment("save. . "));
        assertEquals("_", ExportPlanner.windowsSafeSegment(".."));
        assertEquals("_", ExportPlanner.windowsSafeSegment(""));
        assertEquals("\u4e16\u754c", ExportPlanner.windowsSafeSegment("\u4e16\u754c"));
    }

    // --------------------------------------------------------------- header

    @Test
    void radiusHeaderAssemblesSourceAndCoordinates() throws CportFormatException {
        CportHeader header = ExportPlanner.header(radiusRequest(12, -7, 4, false),
                "fingerprint");

        assertEquals(CportHeader.FORMAT_VERSION, header.formatVersion());
        assertEquals(CportHeader.RANGE_MODE_RADIUS, header.rangeMode());
        assertEquals("1.20.1", header.sourceMC());
        assertEquals("forge", header.sourceLoader());
        assertEquals("fingerprint", header.modFingerprint());
        assertEquals("minecraft:overworld", header.dim());
        assertEquals(CportHeader.COORD_MODE_ORIGINAL, header.coordMode());
        assertEquals(12, header.centerX());
        assertEquals(-7, header.centerZ());
        assertEquals(4, header.radius());
    }

    @Test
    void rectHeaderWritesChunkCoordinates() throws CportFormatException {
        ExportRequest request = new ExportRequest(RangeSpecs.rect(64, 0, 0, 64),
                "minecraft:overworld", null, false);

        CportHeader header = ExportPlanner.header(request, "fingerprint");

        assertEquals(CportHeader.RANGE_MODE_RECT, header.rangeMode());
        assertEquals(0, header.x1());
        assertEquals(0, header.z1());
        assertEquals(4, header.x2());
        assertEquals(4, header.z2());
        assertEquals(CportHeader.COORD_MODE_ORIGINAL, header.coordMode());
    }

    // --------------------------------------------------------- fingerprint

    @Test
    void emptyModListFingerprintIsTheKnownSha256OfTheEmptyString() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                ExportPlanner.modFingerprint(Collections.<String>emptyList()));
    }

    @Test
    void modFingerprintIsOrderIndependent() {
        String a = ExportPlanner.modFingerprint(Arrays.asList(
                "jei@15.2.0.27", "chunkporter@1.0.0-alpha.1"));
        String b = ExportPlanner.modFingerprint(Arrays.asList(
                "chunkporter@1.0.0-alpha.1", "jei@15.2.0.27"));
        assertEquals(a, b);
        assertEquals(64, a.length());
        assertTrue(a.matches("[0-9a-f]{64}"));
    }

    // ---------------------------------------------------- historical warning

    @Test
    void historicalWhenAnyExportedChunkIsNotLive() {
        List<ChunkPos> exported = Arrays.asList(new ChunkPos(0, 0), new ChunkPos(1, 0));
        Set<ChunkPos> live = new LinkedHashSet<ChunkPos>(Collections.singletonList(
                new ChunkPos(0, 0)));

        assertTrue(ExportPlanner.hasHistoricalChunks(exported, live));
    }

    @Test
    void notHistoricalWhenEveryExportedChunkIsLive() {
        List<ChunkPos> exported = Arrays.asList(new ChunkPos(0, 0), new ChunkPos(1, 0));
        Set<ChunkPos> live = new LinkedHashSet<ChunkPos>(exported);

        assertFalse(ExportPlanner.hasHistoricalChunks(exported, live));
        assertFalse(ExportPlanner.hasHistoricalChunks(Collections.<ChunkPos>emptyList(), live));
    }

    // ------------------------------------------------------- dimension window

    @Test
    void overworldUsesThe384BlockWindow() {
        assertSame(DimensionWindow.OVERWORLD, DimensionWindow.of("minecraft:overworld"));
        assertEquals(-4, DimensionWindow.of("minecraft:overworld").minSectionY());
        assertEquals(24, DimensionWindow.of("minecraft:overworld").sectionCount());
    }

    @Test
    void liveWindowUsesReportedMinSectionAndCount() {
        DimensionWindow tall = DimensionWindow.of(-4, 44);
        assertEquals(-4, tall.minSectionY());
        assertEquals(44, tall.sectionCount());
        assertThrows(IllegalArgumentException.class, () -> DimensionWindow.of(0, 0));
    }

    @Test
    void netherEndAndModdedUseThe256BlockWindow() {
        for (String dim : Arrays.asList("minecraft:the_nether", "minecraft:the_end",
                "somemod:custom")) {
            DimensionWindow window = DimensionWindow.of(dim);
            assertSame(DimensionWindow.STANDARD, window);
            assertEquals(0, window.minSectionY());
            assertEquals(16, window.sectionCount());
        }
    }

    // ------------------------------------------------------------ result VO

    @Test
    void resultIsAnImmutableSnapshot() {
        List<ChunkPos> missing = new ArrayList<ChunkPos>();
        missing.add(new ChunkPos(3, 4));
        Path path = Paths.get("cport-test.cport");

        ExportResult result = new ExportResult(7, missing,
                Collections.<PreflightRules.PreflightEntry>emptyList(), path, 123L,
                Collections.singletonList("warning"), true);
        missing.add(new ChunkPos(5, 6));

        assertEquals(7, result.chunkCount());
        assertEquals(1, result.missingChunks().size());
        assertEquals(path, result.writtenPath());
        assertEquals(123L, result.byteSize());
        assertEquals(1, result.warnings().size());
        assertTrue(result.historical());
        assertTrue(result.written());
        assertThrows(UnsupportedOperationException.class,
                () -> result.missingChunks().add(new ChunkPos(0, 0)));
    }

    @Test
    void resultWithoutFileIsNotWritten() {
        ExportResult result = new ExportResult(0,
                Collections.<ChunkPos>emptyList(),
                Collections.<PreflightRules.PreflightEntry>emptyList(),
                null, 0L, Collections.singletonList("empty cache"), false);

        assertNull(result.writtenPath());
        assertFalse(result.written());
        assertEquals(0, result.chunkCount());
    }

    @Test
    void resultRejectsNegativeCounts() {
        assertThrows(IllegalArgumentException.class,
                () -> new ExportResult(-1, Collections.<ChunkPos>emptyList(),
                        Collections.<PreflightRules.PreflightEntry>emptyList(),
                        null, 0L, Collections.<String>emptyList(), false));
        assertThrows(IllegalArgumentException.class,
                () -> new ExportResult(0, Collections.<ChunkPos>emptyList(),
                        Collections.<PreflightRules.PreflightEntry>emptyList(),
                        null, -1L, Collections.<String>emptyList(), false));
    }
}
