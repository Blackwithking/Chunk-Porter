package com.chunkporter.core.cache;

import java.util.Objects;

import com.chunkporter.core.capture.CaptureSource;

/**
 * One cache bucket: every chunk recorded from one {@code (sourceId, dimensionId)}
 * pair lives in one directory of the cache root, and that directory's name is the
 * pair's reversible encoding.
 *
 * <p>Encoding rule (Windows-safe and reversible): every character in
 * {@code [ \ / : * ? " < > | % ]} and every ISO control character is replaced by
 * {@code %XX} — an uppercase two-digit hex escape; everything else (including CJK
 * save names) stays literal. Because {@code %} is itself escaped, two adjacent
 * {@code %} can never occur inside an encoded field, so
 * {@link #encodedName()} is {@code encode(sourceId) + "%%" + encode(dimensionId)}
 * and the {@code %%} separator is unambiguous. A trailing space or dot of the final
 * name is escaped as well, because Windows silently strips those from path
 * segments, which would break reversibility.</p>
 */
public final class CacheBucket {

    /** The field separator in {@link #encodedName()}; never valid inside a field. */
    static final String SEPARATOR = "%%";

    private static final String HEX = "0123456789ABCDEF";

    private final String sourceId;
    private final String dimensionId;

    public CacheBucket(String sourceId, String dimensionId) {
        this.sourceId = requireText("sourceId", sourceId);
        this.dimensionId = requireText("dimensionId", dimensionId);
    }

    public static CacheBucket of(CaptureSource source) {
        return new CacheBucket(source.sourceId(), source.dimensionId());
    }

    public String sourceId() {
        return sourceId;
    }

    public String dimensionId() {
        return dimensionId;
    }

    /** The bucket's directory name; reversible via {@link #fromEncodedName(String)}. */
    public String encodedName() {
        return encodeName(sourceId) + SEPARATOR + encodeName(dimensionId);
    }

    /**
     * Rebuilds the bucket from a directory name written by {@link #encodedName()}.
     *
     * @throws IllegalArgumentException when the name is not an encoded bucket name
     */
    public static CacheBucket fromEncodedName(String name) {
        Objects.requireNonNull(name, "name");
        int separator = name.indexOf(SEPARATOR);
        if (separator < 0) {
            throw new IllegalArgumentException("not an encoded bucket name: " + name);
        }
        return new CacheBucket(
                decodeName(name.substring(0, separator)),
                decodeName(name.substring(separator + SEPARATOR.length())));
    }

    /**
     * Encodes one field (a source id or a dimension id) so it is a legal, unambiguous
     * Windows path segment.
     */
    public static String encodeName(String value) {
        Objects.requireNonNull(value, "value");
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (mustEscape(c)) {
                appendEscape(out, c);
            } else {
                out.append(c);
            }
        }
        // Windows strips trailing dots and spaces from path segments; escaping them
        // keeps the encoded name byte-stable on disk.
        while (out.length() > 0 && (out.charAt(out.length() - 1) == ' '
                || out.charAt(out.length() - 1) == '.')) {
            char c = out.charAt(out.length() - 1);
            out.setLength(out.length() - 1);
            appendEscape(out, c);
        }
        return out.toString();
    }

    /** The inverse of {@link #encodeName(String)}.
     *
     * @throws IllegalArgumentException on a malformed {@code %XX} escape
     */
    public static String decodeName(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        StringBuilder out = new StringBuilder(encoded.length());
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c != '%') {
                out.append(c);
                continue;
            }
            if (i + 3 > encoded.length()) {
                throw malformed(encoded, i);
            }
            int hi = hexValue(encoded.charAt(i + 1));
            int lo = hexValue(encoded.charAt(i + 2));
            if (hi < 0 || lo < 0) {
                throw malformed(encoded, i);
            }
            out.append((char) ((hi << 4) | lo));
            i += 2;
        }
        return out.toString();
    }

    private static boolean mustEscape(char c) {
        if (Character.isISOControl(c)) {
            return true;
        }
        switch (c) {
            case '\\': case '/': case ':': case '*': case '?': case '"':
            case '<': case '>': case '|': case '%':
                return true;
            default:
                return false;
        }
    }

    private static void appendEscape(StringBuilder out, char c) {
        out.append('%')
                .append(HEX.charAt((c >>> 4) & 0xF))
                .append(HEX.charAt(c & 0xF));
    }

    private static int hexValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static IllegalArgumentException malformed(String encoded, int at) {
        return new IllegalArgumentException("malformed %XX escape at index " + at + " in " + encoded);
    }

    private static String requireText(String field, String value) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CacheBucket)) {
            return false;
        }
        CacheBucket other = (CacheBucket) o;
        return sourceId.equals(other.sourceId) && dimensionId.equals(other.dimensionId);
    }

    @Override
    public int hashCode() {
        return 31 * sourceId.hashCode() + dimensionId.hashCode();
    }

    @Override
    public String toString() {
        return "CacheBucket(" + sourceId + ", " + dimensionId + ")";
    }
}
