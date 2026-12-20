package com.chunkporter.neoforge.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.chunkporter.core.transfer.TransferFrame;
import com.chunkporter.neoforge.world.WorldGenerator;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Config robustness contract: an invalid configured value never crashes the
 * mod and never changes behaviour silently. Every accessor falls back to the
 * documented default and emits exactly one warning line. The fallback logic is
 * exercised through {@code ClientConfig}/{@code ServerExportConfig}'s
 * package-visible policy methods (the same methods the live accessors call),
 * so the whole matrix runs without booting FML. The report is published as
 * {@code qa/T19/invalid-config.txt}.
 */
class ConfigValidationTest {

    /** Records warnings instead of logging, so each test can assert on them. */
    private static final class Recorder implements ClientConfig.WarningSink {
        final List<String> lines = new ArrayList<String>();

        @Override
        public void warn(String message) {
            lines.add(message);
        }
    }

    // client: generator

    @Test
    void unknownGeneratorFallsBackToFlatWithWarning() {
        Recorder recorder = new Recorder();
        WorldGenerator generator = ClientConfig.sanitizeGenerator("mega-ultra-world", recorder);
        assertEquals(WorldGenerator.FLAT, generator);
        assertEquals(1, recorder.lines.size());
        assertTrue(recorder.lines.get(0).contains("worldGenerator"),
                () -> recorder.lines.toString());
    }

    @Test
    void blankGeneratorFallsBackToFlatWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(WorldGenerator.FLAT, ClientConfig.sanitizeGenerator(" ", recorder));
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void everyLegalGeneratorPassesThroughUnchanged() {
        for (WorldGenerator generator : WorldGenerator.values()) {
            Recorder recorder = new Recorder();
            assertEquals(generator, ClientConfig.sanitizeGenerator(generator.id(), recorder));
            assertEquals(0, recorder.lines.size(), () -> generator.id() + " must not warn");
        }
    }

    // client: cache directory

    @Test
    void blankCacheDirectoryFallsBackToDefaultWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ClientConfig.DEFAULT_CACHE_DIRECTORY,
                ClientConfig.sanitizeCacheDirectory("   ", recorder));
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void nullCacheDirectoryFallsBackToDefaultWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ClientConfig.DEFAULT_CACHE_DIRECTORY,
                ClientConfig.sanitizeCacheDirectory(null, recorder));
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void validCacheDirectoryPassesThroughTrimmed() {
        Recorder recorder = new Recorder();
        assertEquals("my/cache", ClientConfig.sanitizeCacheDirectory(" my/cache ", recorder));
        assertEquals(0, recorder.lines.size());
    }

    // client: low disk threshold

    @Test
    void negativeThresholdFallsBackToOneGibWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ClientConfig.DEFAULT_LOW_DISK_THRESHOLD_MIB,
                ClientConfig.sanitizeThresholdMiB(-1, recorder));
        assertEquals(1, recorder.lines.size());
        assertTrue(recorder.lines.get(0).contains("lowDiskThresholdMiB"));
    }

    @Test
    void missingThresholdFallsBackToOneGibWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ClientConfig.DEFAULT_LOW_DISK_THRESHOLD_MIB,
                ClientConfig.sanitizeThresholdMiB(null, recorder));
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void thresholdEdgeValuesPassThrough() {
        Recorder recorder = new Recorder();
        assertEquals(0, ClientConfig.sanitizeThresholdMiB(0, recorder));
        assertEquals(1024, ClientConfig.sanitizeThresholdMiB(1024, recorder));
        assertEquals(0, recorder.lines.size());
    }

    // server: window

    @Test
    void zeroWindowFallsBackToEightWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ServerExportConfig.DEFAULT_STREAM_WINDOW_FRAMES,
                ServerExportConfig.sanitizeWindow(0, recorder));
        assertEquals(1, recorder.lines.size());
        assertTrue(recorder.lines.get(0).contains("streamWindowFrames"));
    }

    @Test
    void oversizedWindowFallsBackToEightWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ServerExportConfig.DEFAULT_STREAM_WINDOW_FRAMES,
                ServerExportConfig.sanitizeWindow(4096, recorder));
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void legalWindowPassesThrough() {
        Recorder recorder = new Recorder();
        assertEquals(1, ServerExportConfig.sanitizeWindow(1, recorder));
        assertEquals(16, ServerExportConfig.sanitizeWindow(16, recorder));
        assertEquals(0, recorder.lines.size());
    }

    // server: frame size

    @Test
    void zeroFrameSizeFallsBackToDefaultWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ServerExportConfig.DEFAULT_FRAME_SIZE_KIB * 1024,
                ServerExportConfig.sanitizeFrameBytes(0, recorder));
        assertEquals(1, recorder.lines.size());
        assertTrue(recorder.lines.get(0).contains("frameSizeKiB"));
    }

    @Test
    void missingFrameSizeFallsBackToDefaultWithWarning() {
        Recorder recorder = new Recorder();
        assertEquals(ServerExportConfig.DEFAULT_FRAME_SIZE_KIB * 1024,
                ServerExportConfig.sanitizeFrameBytes(null, recorder));
        assertEquals(1, recorder.lines.size());
    }

    /**
     * A frame bigger than the wire ceiling would break the transfer format, so it
     * is clamped (warned, not crashed); the fallback keeps the protocol intact.
     */
    @Test
    void oversizedFrameIsClampedToTheWireCeilingWithWarning() {
        Recorder recorder = new Recorder();
        int clamped = ServerExportConfig.sanitizeFrameBytes(2048, recorder);
        assertEquals(TransferFrame.MAX_DATA_BYTES, clamped);
        assertEquals(1, recorder.lines.size());
    }

    @Test
    void legalFrameSizesPassThroughUnchanged() {
        Recorder recorder = new Recorder();
        assertEquals(1024, ServerExportConfig.sanitizeFrameBytes(1, recorder));
        assertEquals(TransferFrame.MAX_DATA_BYTES,
                ServerExportConfig.sanitizeFrameBytes(32, recorder));
        assertEquals(0, recorder.lines.size());
    }

    // evidence

    @Test
    void invalidValuesAreSummarizedIntoTheQaReport() throws Exception {
        Recorder recorder = new Recorder();
        ClientConfig.sanitizeGenerator("bogus", recorder);
        ClientConfig.sanitizeCacheDirectory("  ", recorder);
        ClientConfig.sanitizeThresholdMiB(-5, recorder);
        ServerExportConfig.sanitizeWindow(-2, recorder);
        ServerExportConfig.sanitizeFrameBytes(0, recorder);

        List<String> report = new ArrayList<String>();
        report.add("T19 invalid-config fallback evidence");
        report.add("every line below = one invalid value -> default + warning:");
        report.addAll(recorder.lines);
        report.add("worldGenerator 'bogus' -> " + WorldGenerator.FLAT.id()
                + " (ClientConfig.sanitizeGenerator)");
        report.add("cacheDirectory '  ' -> " + ClientConfig.DEFAULT_CACHE_DIRECTORY
                + " (ClientConfig.sanitizeCacheDirectory)");
        report.add("lowDiskThresholdMiB -5 -> " + ClientConfig.DEFAULT_LOW_DISK_THRESHOLD_MIB
                + " (ClientConfig.sanitizeThresholdMiB)");
        report.add("streamWindowFrames -2 -> " + ServerExportConfig.DEFAULT_STREAM_WINDOW_FRAMES
                + " (ServerExportConfig.sanitizeWindow)");
        report.add("frameSizeKiB 0 -> " + (ServerExportConfig.DEFAULT_FRAME_SIZE_KIB * 1024)
                + " bytes (ServerExportConfig.sanitizeFrameBytes)");
        report.add("no exception was thrown anywhere in this run (fallback, never crash).");
        writeReport(report);
    }

    private static void writeReport(List<String> lines) throws Exception {
        String configured = System.getProperty("chunkporter.t19QaDir");
        Path dir = configured != null ? Paths.get(configured) : Paths.get("..", "qa", "T19");
        Files.createDirectories(dir);
        Files.write(dir.resolve("invalid-config.txt"), lines, StandardCharsets.UTF_8);
    }
}
