package com.chunkporter.core.export;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RadiusSpec;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RectSpec;

/**
 * The pure planning half of the export pipeline: which chunks an
 * {@link ExportRequest} covers, what is missing from the available set, what the
 * output file is called, what the {@link CportHeader} says, and the historical
 * range warning predicate.
 *
 * <p>Everything here is deterministic and Minecraft-free so it is unit-testable;
 * the Forge module supplies the cache contents, the live level and the mod list
 * and performs the actual I/O.</p>
 */
public final class ExportPlanner {

    /** The source Minecraft version of the 1.20.1 adapter. */
    public static final String SOURCE_MC = "1.20.1";

    /** The source loader id recorded in every 1.20.1 export. */
    public static final String SOURCE_LOADER = "forge";

    private static final DateTimeFormatter FILE_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String CONTAINER_SUFFIX = ".cport";
    private static final String DEFAULT_PREFIX = "cport-";

    private ExportPlanner() {
    }

    /** The chunk columns the request covers, in {@link RangeSpec#enumChunks()} order. */
    public static List<ChunkPos> chunks(ExportRequest request) {
        Objects.requireNonNull(request, "request");
        return request.range().enumChunks();
    }

    /**
     * The requested chunks that are not present in {@code available}, in range
     * order (the missing-chunk warning list).
     */
    public static List<ChunkPos> missingChunks(ExportRequest request, Set<ChunkPos> available) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(available, "available");
        return new java.util.ArrayList<ChunkPos>(request.range().missingChunks(available));
    }

    /**
     * The default output name: {@code cport-<windows-safe dimension>-<yyyyMMdd-HHmmss>.cport}.
     * Colons and every other Windows-illegal character in the dimension id are
     * replaced, so {@code minecraft:overworld} becomes {@code minecraft_overworld}.
     */
    public static String defaultFileName(String dimensionId, LocalDateTime timestamp) {
        Objects.requireNonNull(dimensionId, "dimensionId");
        Objects.requireNonNull(timestamp, "timestamp");
        return DEFAULT_PREFIX + windowsSafeSegment(dimensionId) + "-"
                + FILE_TIMESTAMP.format(timestamp) + CONTAINER_SUFFIX;
    }

    /**
     * The file name to write: the {@code --name} override when present, otherwise
     * {@link #defaultFileName}. The result is always one safe path segment ending
     * in {@code .cport} (the suffix is appended when the override omits it).
     */
    public static String exportFileName(String fileNameOverride, String dimensionId,
                                        LocalDateTime timestamp) {
        if (fileNameOverride == null || fileNameOverride.isEmpty()) {
            return defaultFileName(dimensionId, timestamp);
        }
        String safe = windowsSafeSegment(fileNameOverride);
        if (!safe.toLowerCase(java.util.Locale.ROOT).endsWith(CONTAINER_SUFFIX)) {
            safe = safe + CONTAINER_SUFFIX;
        } else {
            // normalize an uppercase/mixed-case suffix so exported names are stable
            safe = safe.substring(0, safe.length() - CONTAINER_SUFFIX.length())
                    + CONTAINER_SUFFIX;
        }
        return safe;
    }

    /**
     * Turns an arbitrary string into one legal, non-traversal Windows path
     * segment: every {@code \ / : * ? " < > |}, every ISO control character,
     * and a trailing dot or space become {@code _}. An empty result becomes
     * {@code _} (so {@code "."} and {@code ".."} can never name a directory).
     */
    public static String windowsSafeSegment(String value) {
        Objects.requireNonNull(value, "value");
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (mustReplace(c)) {
                out.append('_');
            } else {
                out.append(c);
            }
        }
        while (out.length() > 0
                && (out.charAt(out.length() - 1) == '.'
                    || out.charAt(out.length() - 1) == ' ')) {
            out.setLength(out.length() - 1);
        }
        return out.length() == 0 ? "_" : out.toString();
    }

    /**
     * Assembles the container header for the request: source {@code 1.20.1} on
     * {@code forge}, absolute chunk coordinates ({@code CoordMode = original}),
     * and the request's range fields.
     *
     * <p>Rect corners are written in <b>chunk</b> coordinates as the format
     * requires; a block-coordinate request ({@link RectSpec}) is normalized to the
     * inclusive chunk bounds it covers.</p>
     */
    public static CportHeader header(ExportRequest request, String modFingerprint)
            throws CportFormatException {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(modFingerprint, "modFingerprint");
        RangeSpec range = request.range();
        if (range instanceof RadiusSpec) {
            RadiusSpec radius = (RadiusSpec) range;
            return CportHeader.radius(SOURCE_MC, SOURCE_LOADER, modFingerprint,
                    request.dimension(), radius.centerChunkX(), radius.centerChunkZ(),
                    radius.r(), CportHeader.COORD_MODE_ORIGINAL);
        }
        if (range instanceof RectSpec) {
            RectSpec rect = (RectSpec) range;
            return CportHeader.rect(SOURCE_MC, SOURCE_LOADER, modFingerprint,
                    request.dimension(), rect.minChunkX(), rect.minChunkZ(),
                    rect.maxChunkX(), rect.maxChunkZ(), CportHeader.COORD_MODE_ORIGINAL);
        }
        throw new IllegalArgumentException("unsupported RangeSpec type: "
                + range.getClass().getName());
    }

    /** The {@code ModFingerprint} header value for a list of {@code modid@version} lines. */
    public static String modFingerprint(List<String> modidAtVersion) {
        return ModFingerprint.of(modidAtVersion);
    }

    /**
     * The historical-range warning predicate: true when at least one exported
     * chunk is <em>not</em> loaded in the live level, i.e. it is available only
     * from the persistent cache.
     *
     * @param exported chunk columns written to the container
     * @param live     chunk columns the current client level has loaded
     */
    public static boolean hasHistoricalChunks(Collection<ChunkPos> exported,
                                              Set<ChunkPos> live) {
        Objects.requireNonNull(exported, "exported");
        Objects.requireNonNull(live, "live");
        for (ChunkPos pos : exported) {
            if (!live.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean mustReplace(char c) {
        if (Character.isISOControl(c)) {
            return true;
        }
        switch (c) {
            case '\\': case '/': case ':': case '*': case '?': case '"':
            case '<': case '>': case '|':
                return true;
            default:
                return false;
        }
    }
}
