package com.chunkporter.core.world;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * D21 world-name rule for imported worlds, kept free of Minecraft so it can be
 * unit-tested.
 *
 * <p>The generated name is</p>
 *
 * <pre>{@code chunk_porter <source> <x>,<z> <yyyyMMdd-HHmm>}</pre>
 *
 * <p>where {@code <source>} is the server name (multiplayer) or the source save
 * directory name (singleplayer), {@code <x>,<z>} is the range-centre block
 * coordinate, and the stamp is the local creation time. The {@code chunk_porter}
 * prefix is the mod id: language-neutral and recognisable in the world list.</p>
 *
 * <p>The same string is both the world's display name and its save-directory id,
 * so every character Windows forbids in a path segment ({@code \ / : * ? " < > |})
 * plus every ISO control character is replaced with {@code _}. A name clash with
 * an existing save directory never overwrites: {@link #resolveClash} appends
 * {@code -2}, {@code -3}, ... until free (comparison is case-insensitive because
 * Windows file systems are).</p>
 *
 * <p>{@code --name <value>} replaces the generated name entirely; the value only
 * goes through the same illegal-character sanitisation and blank rejection so a
 * folder can actually be created.</p>
 */
public final class WorldNaming {

    /** Mod-id prefix that marks every world created by the import flow. */
    public static final String PREFIX = "chunk_porter";

    /** Fallback source segment when the source name is blank. */
    public static final String UNKNOWN_SOURCE = "unknown";

    /** Upper bound for the source segment, so the assembled name stays path-safe. */
    public static final int MAX_SOURCE_CHARS = 64;

    /** Upper bound for the whole name (a Windows path segment allows 255). */
    public static final int MAX_NAME_CHARS = 128;

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT);

    private static final int MAX_CLASH_SUFFIX = 9999;

    private WorldNaming() {
    }

    /**
     * Builds the D21 name.
     *
     * @param source     server name or source save-directory name; may be blank
     * @param centerX    range-centre block X
     * @param centerZ    range-centre block Z
     * @param capturedAt local creation time
     */
    public static String name(String source, int centerX, int centerZ, LocalDateTime capturedAt) {
        Objects.requireNonNull(capturedAt, "capturedAt");
        return PREFIX + ' ' + sourceSegment(source) + ' ' + centerX + ',' + centerZ
                + ' ' + STAMP.format(capturedAt);
    }

    /**
     * Sanitises and caps the source segment. A blank source becomes
     * {@link #UNKNOWN_SOURCE}; trailing dots and spaces are dropped so the last
     * path segment stays valid on Windows.
     */
    public static String sourceSegment(String source) {
        String segment = sanitize(source);
        segment = trimEdges(segment);
        if (segment.isEmpty()) {
            return UNKNOWN_SOURCE;
        }
        if (segment.length() > MAX_SOURCE_CHARS) {
            segment = segment.substring(0, MAX_SOURCE_CHARS);
            segment = trimTrailingInvalid(segment);
        }
        if (segment.isEmpty()) {
            return UNKNOWN_SOURCE;
        }
        return segment;
    }

    /**
     * Replaces every Windows-illegal character and every ISO control character
     * with {@code _}. Does not trim; {@link #sourceSegment} and {@link #override}
     * handle edge cases.
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            out.append(isForbidden(c) ? '_' : c);
        }
        return out.toString();
    }

    /**
     * Validates and sanitises a {@code --name} override.
     *
     * @throws IllegalArgumentException when the value is null, blank, or blank
     *         after sanitisation
     */
    public static String override(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("world name override must not be null");
        }
        String cleaned = trimEdges(sanitize(raw));
        if (cleaned.length() > MAX_NAME_CHARS) {
            cleaned = trimEdges(cleaned.substring(0, MAX_NAME_CHARS));
        }
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("world name override must not be blank");
        }
        return cleaned;
    }

    /**
     * Returns {@code name} when free, otherwise the first free {@code name-2},
     * {@code name-3}, ... Comparison is case-insensitive because the save
     * directory lives on a Windows file system.
     *
     * @throws IllegalStateException when 9999 suffixed candidates are also taken
     */
    public static String resolveClash(Collection<String> existingNames, String name) {
        Objects.requireNonNull(existingNames, "existingNames");
        Objects.requireNonNull(name, "name");
        Set<String> taken = new HashSet<String>(existingNames.size() * 2);
        for (String existing : existingNames) {
            if (existing != null) {
                taken.add(existing.toLowerCase(Locale.ROOT));
            }
        }
        if (!taken.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        for (int suffix = 2; suffix <= MAX_CLASH_SUFFIX; suffix++) {
            String candidate = name + '-' + suffix;
            if (!taken.contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
        throw new IllegalStateException("no free world name for '" + name
                + "' after " + MAX_CLASH_SUFFIX + " suffixes");
    }

    private static boolean isForbidden(char c) {
        if (c < 0x20 || c == 0x7F) {
            return true;
        }
        switch (c) {
            case '\\':
            case '/':
            case ':':
            case '*':
            case '?':
            case '"':
            case '<':
            case '>':
            case '|':
                return true;
            default:
                return false;
        }
    }

    /** Trims leading/trailing spaces plus trailing dots (invalid folder endings). */
    private static String trimEdges(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == ' ') {
            start++;
        }
        while (end > start && (value.charAt(end - 1) == ' ' || value.charAt(end - 1) == '.')) {
            end--;
        }
        return value.substring(start, end);
    }

    private static String trimTrailingInvalid(String value) {
        int end = value.length();
        while (end > 0 && (value.charAt(end - 1) == ' ' || value.charAt(end - 1) == '.')) {
            end--;
        }
        return value.substring(0, end);
    }
}
