package com.chunkporter.core.cport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The pure presentation half of {@code /chunkporter info}: a validated
 * {@link CportHeader} plus the container's actual chunk count becomes an ordered
 * list of chat lines, and the file's {@code ModFingerprint} is compared with the
 * running instance's fingerprint.
 *
 * <p>Everything here is deterministic and Minecraft-free so the output contract is
 * unit-testable; the Forge executor resolves the file, reads it with
 * {@link CportReader} and renders these lines into chat.</p>
 */
public final class CportSummary {

    /** Fingerprint hex characters shown in the summary before the ellipsis. */
    public static final int SHORT_FINGERPRINT_CHARS = 12;

    /**
     * Longest fingerprint worth printing in full on its own chat line. Chat has no
     * tooltip, so the full value is repeated as a second line only when it fits one
     * line comfortably (a SHA-256 is 64 hex characters).
     */
    public static final int MAX_FULL_FINGERPRINT_CHARS = 96;

    /** How the file's fingerprint relates to the running instance. */
    public enum FingerprintVerdict {
        /** Both fingerprints are known and equal. */
        MATCH,
        /** Both fingerprints are known and differ. */
        MISMATCH,
        /** The running instance's fingerprint could not be computed. */
        UNKNOWN
    }

    /** One labelled summary line (label without trailing colon). */
    public static final class Line {

        private final String label;
        private final String value;

        public Line(String label, String value) {
            this.label = Objects.requireNonNull(label, "label");
            this.value = Objects.requireNonNull(value, "value");
        }

        public String label() {
            return label;
        }

        public String value() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Line)) {
                return false;
            }
            Line other = (Line) o;
            return label.equals(other.label) && value.equals(other.value);
        }

        @Override
        public int hashCode() {
            return 31 * label.hashCode() + value.hashCode();
        }

        @Override
        public String toString() {
            return label + ": " + value;
        }
    }

    private CportSummary() {
    }

    /**
     * The header as ordered summary lines: format/source identity, the range
     * description, the real chunk count, coordinate mode and the fingerprint (short
     * form, then the full hash on its own line when it is short enough).
     *
     * @param header     the validated container header
     * @param chunkCount the container's actual entry count
     */
    public static List<Line> lines(CportHeader header, int chunkCount) {
        Objects.requireNonNull(header, "header");
        List<Line> lines = new ArrayList<Line>();
        lines.add(new Line("FormatVersion", Integer.toString(header.formatVersion())));
        lines.add(new Line("SourceMC", header.sourceMC()));
        lines.add(new Line("SourceLoader", header.sourceLoader()));
        lines.add(new Line("Dim", header.dim()));
        lines.add(new Line("Range", rangeDescription(header)));
        lines.add(new Line("Chunks", Integer.toString(chunkCount)));
        lines.add(new Line("CoordMode", header.coordMode()));

        String fingerprint = header.modFingerprint();
        lines.add(new Line("ModFingerprint", shortFingerprint(fingerprint)));
        if (fingerprint.length() > SHORT_FINGERPRINT_CHARS
                && fingerprint.length() <= MAX_FULL_FINGERPRINT_CHARS) {
            lines.add(new Line("Full fingerprint", fingerprint));
        }
        return Collections.unmodifiableList(lines);
    }

    /**
     * The range in words: {@code radius <r> around chunk (x, z)} for radius mode,
     * {@code rect chunks (x1, z1) to (x2, z2)} otherwise (the format does not
     * normalize rect corners, so they are shown exactly as stored).
     */
    public static String rangeDescription(CportHeader header) {
        Objects.requireNonNull(header, "header");
        if (CportHeader.RANGE_MODE_RADIUS.equals(header.rangeMode())) {
            return "radius " + header.radius() + " around chunk ("
                    + header.centerX() + ", " + header.centerZ() + ")";
        }
        return "rect chunks (" + header.x1() + ", " + header.z1() + ") to ("
                + header.x2() + ", " + header.z2() + ")";
    }

    /** The first {@link #SHORT_FINGERPRINT_CHARS} characters, with {@code ...} when cut. */
    public static String shortFingerprint(String fingerprint) {
        Objects.requireNonNull(fingerprint, "fingerprint");
        if (fingerprint.length() <= SHORT_FINGERPRINT_CHARS) {
            return fingerprint;
        }
        return fingerprint.substring(0, SHORT_FINGERPRINT_CHARS) + "...";
    }

    /**
     * Compares the file's fingerprint with the running instance's fingerprint.
     * Hex hashes are case-insensitive and surrounding whitespace is ignored.
     *
     * @param fileFingerprint    the header value (never null on a valid header)
     * @param currentFingerprint the running instance's value, or {@code null} when
     *                           it could not be computed
     */
    public static FingerprintVerdict fingerprintVerdict(String fileFingerprint,
                                                        String currentFingerprint) {
        Objects.requireNonNull(fileFingerprint, "fileFingerprint");
        if (currentFingerprint == null) {
            return FingerprintVerdict.UNKNOWN;
        }
        String file = fileFingerprint.trim().toLowerCase(Locale.ROOT);
        String current = currentFingerprint.trim().toLowerCase(Locale.ROOT);
        return file.equals(current) ? FingerprintVerdict.MATCH : FingerprintVerdict.MISMATCH;
    }
}
