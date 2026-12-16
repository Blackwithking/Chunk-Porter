package com.chunkporter.core.cport;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportSummary.FingerprintVerdict;
import com.chunkporter.core.cport.CportSummary.Line;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code /chunkporter info} output contract: field lines in a stable order,
 * the range description for both modes, the short/full fingerprint split, and the
 * match/mismatch/unknown verdict. Pure header data only - no file I/O here.
 */
class CportSummaryTest {

    private static final String FINGERPRINT = ModFingerprint.of(
            java.util.Arrays.asList("chunkporter@1.0.0-alpha.1", "jei@15.2.0.27"));

    @Test
    void radiusHeaderPrintsEveryFieldInOrder() throws CportFormatException {
        CportHeader header = CportHeader.radius("1.20.1", "forge", FINGERPRINT,
                "minecraft:overworld", 10, -5, 4, CportHeader.COORD_MODE_ORIGINAL);

        List<Line> lines = CportSummary.lines(header, 81);

        assertEquals(java.util.Arrays.asList(
                "FormatVersion", "SourceMC", "SourceLoader", "Dim", "Range",
                "Chunks", "CoordMode", "ModFingerprint", "Full fingerprint"),
                labels(lines));
        assertEquals("1", value(lines, "FormatVersion"));
        assertEquals("1.20.1", value(lines, "SourceMC"));
        assertEquals("forge", value(lines, "SourceLoader"));
        assertEquals("minecraft:overworld", value(lines, "Dim"));
        assertEquals("radius 4 around chunk (10, -5)", value(lines, "Range"));
        assertEquals("81", value(lines, "Chunks"));
        assertEquals("original", value(lines, "CoordMode"));
        assertEquals(FINGERPRINT.substring(0, 12) + "...", value(lines, "ModFingerprint"));
        assertEquals(FINGERPRINT, value(lines, "Full fingerprint"));
    }

    @Test
    void rectHeaderShowsStoredCorners() throws CportFormatException {
        CportHeader header = CportHeader.rect("1.20.1", "forge", FINGERPRINT,
                "minecraft:the_nether", 15, -2, -3, 4, CportHeader.COORD_MODE_ORIGIN);

        assertEquals("rect chunks (15, -2) to (-3, 4)",
                CportSummary.rangeDescription(header));

        List<Line> lines = CportSummary.lines(header, 0);
        assertEquals("rect chunks (15, -2) to (-3, 4)", value(lines, "Range"));
        assertEquals("0", value(lines, "Chunks"));
        assertEquals("origin", value(lines, "CoordMode"));
    }

    @Test
    void veryLongFingerprintIsShortenedAndHasNoFullLine() throws CportFormatException {
        StringBuilder longValue = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            longValue.append('a');
        }
        CportHeader header = CportHeader.radius("1.20.1", "forge", longValue.toString(),
                "minecraft:overworld", 0, 0, 0, CportHeader.COORD_MODE_ORIGINAL);

        List<Line> lines = CportSummary.lines(header, 1);

        assertEquals(longValue.substring(0, 12) + "...", value(lines, "ModFingerprint"));
        assertFalse(labels(lines).contains("Full fingerprint"));
    }

    @Test
    void shortFingerprintKeepsShortValuesWhole() {
        assertEquals("abc123", CportSummary.shortFingerprint("abc123"));
        assertEquals("abcdefghijkl", CportSummary.shortFingerprint("abcdefghijkl"));
        assertEquals("abcdefghijkl...", CportSummary.shortFingerprint("abcdefghijklm"));
    }

    @Test
    void verdictComparesHashesCaseInsensitively() {
        assertEquals(FingerprintVerdict.MATCH,
                CportSummary.fingerprintVerdict(FINGERPRINT, FINGERPRINT.toUpperCase()));
        assertEquals(FingerprintVerdict.MATCH,
                CportSummary.fingerprintVerdict("  " + FINGERPRINT + "  ", FINGERPRINT));
        assertEquals(FingerprintVerdict.MISMATCH,
                CportSummary.fingerprintVerdict(FINGERPRINT,
                        ModFingerprint.of(java.util.Collections.<String>emptyList())));
    }

    @Test
    void verdictIsUnknownWithoutACurrentFingerprint() {
        assertEquals(FingerprintVerdict.UNKNOWN,
                CportSummary.fingerprintVerdict(FINGERPRINT, null));
    }

    @Test
    void linesAreUnmodifiable() throws CportFormatException {
        List<Line> lines = CportSummary.lines(CportHeader.radius("1.20.1", "forge",
                FINGERPRINT, "minecraft:overworld", 0, 0, 0,
                CportHeader.COORD_MODE_ORIGINAL), 0);

        assertTrue(throwsUnsupported(() -> lines.add(new Line("x", "y"))));
    }

    private static boolean throwsUnsupported(Runnable action) {
        try {
            action.run();
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        }
    }

    private static List<String> labels(List<Line> lines) {
        List<String> labels = new ArrayList<String>();
        for (Line line : lines) {
            labels.add(line.label());
        }
        return labels;
    }

    private static String value(List<Line> lines, String label) {
        for (Line line : lines) {
            if (line.label().equals(label)) {
                return line.value();
            }
        }
        throw new AssertionError("no line labelled " + label + " in " + lines);
    }
}
