package com.chunkporter.forge.config;

import com.chunkporter.forge.world.WorldGenerator;
import java.util.function.Predicate;
import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.logging.log4j.Logger;

/**
 * The single client config ({@code config/chunkporter-client.toml}).
 *
 * <p>Keys:</p>
 * <ul>
 *   <li>{@code worldGenerator} - overworld preset for worlds created by
 *       {@code /chunkporter import} ({@code minecraft:flat} default).</li>
 *   <li>{@code cacheDirectory} - where the recording cache lives. Relative
 *       values resolve against the game directory ({@code .minecraft}), so the
 *       default {@code chunkporter/cache} means {@code .minecraft/chunkporter/cache}.
 *       The {@code -Dchunkporter.cache.dir} system property keeps precedence
 *       over this key so tests can relocate the cache without editing TOML.</li>
 *   <li>{@code lowDiskThresholdMiB} - usable-space threshold (MiB) below which
 *       the cache warns that the disk is running low (default 1024 = 1 GiB).</li>
 *   <li>{@code preflightStrictDefault} - what {@code /chunkporter export} and
 *       {@code preflight} assume when the {@code --strict} flag is absent
 *       (default {@code false}: an explicit {@code --strict} still forces it on).</li>
 * </ul>
 *
 * <p><b>Invalid values never crash the mod.</b> Forge corrects out-of-range
 * values back to the default while loading the TOML (and logs the correction);
 * on top of that every accessor sanitises the stored value through a
 * package-visible policy method that falls back to the default and emits one
 * warning line. The policy methods are pure functions so
 * {@code ConfigValidationTest} can prove the fallback without booting FML.</p>
 */
public final class ClientConfig {

    private static final Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger();

    public static final ForgeConfigSpec SPEC;

    /** {@code minecraft:flat} (default), {@code minecraft:the_void} or {@code minecraft:normal}. */
    public static final ForgeConfigSpec.ConfigValue<String> WORLD_GENERATOR;

    /** Cache root; relative values resolve against the game directory. */
    public static final ForgeConfigSpec.ConfigValue<String> CACHE_DIRECTORY;

    /** Usable-space threshold (MiB) for the low-disk warning. */
    public static final ForgeConfigSpec.IntValue LOW_DISK_THRESHOLD_MIB;

    /** Strict default for export/preflight when {@code --strict} is absent. */
    public static final ForgeConfigSpec.BooleanValue PREFLIGHT_STRICT_DEFAULT;

    /** One warning line (one per bad value, not one per read). */
    interface WarningSink {
        void warn(String message);
    }

    /** Default cache root relative to the game directory. */
    static final String DEFAULT_CACHE_DIRECTORY = "chunkporter/cache";

    /** Default low-disk threshold: 1024 MiB = 1 GiB. */
    static final int DEFAULT_LOW_DISK_THRESHOLD_MIB = 1024;

    /** Upper sanity bound for the threshold: 1 TiB in MiB. */
    private static final int MAX_LOW_DISK_THRESHOLD_MIB = 1024 * 1024;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        WORLD_GENERATOR = builder
                .comment("Overworld generator for worlds created by /chunkporter import.",
                        "Allowed values: minecraft:flat (default), minecraft:the_void, minecraft:normal.")
                .define("worldGenerator", "minecraft:flat", validGenerator());
        CACHE_DIRECTORY = builder
                .comment("Directory holding the persistent recording cache.",
                        "Relative paths resolve against the game directory; the default",
                        "'chunkporter/cache' is <gameDir>/chunkporter/cache.",
                        "-Dchunkporter.cache.dir overrides this key.")
                .define("cacheDirectory", DEFAULT_CACHE_DIRECTORY, nonBlank());
        LOW_DISK_THRESHOLD_MIB = builder
                .comment("Usable space (MiB) at the cache root below which the",
                        "low-disk warning fires. Default 1024 (1 GiB); 0 disables the warning.")
                .defineInRange("lowDiskThresholdMiB", DEFAULT_LOW_DISK_THRESHOLD_MIB,
                        0, MAX_LOW_DISK_THRESHOLD_MIB);
        PREFLIGHT_STRICT_DEFAULT = builder
                .comment("Default strictness for /chunkporter export and preflight when",
                        "the --strict flag is absent. Default false; --strict always forces it on.")
                .define("preflightStrictDefault", false);
        SPEC = builder.build();
    }

    private ClientConfig() {
    }

    /** The configured generator; an unknown value falls back to {@link WorldGenerator#FLAT}. */
    public static WorldGenerator generator() {
        return sanitizeGenerator(safe(WORLD_GENERATOR), LOGGER::warn);
    }

    /** The configured cache root, resolved the way {@code -Dchunkporter.cache.dir} is. */
    public static String cacheDirectory() {
        return sanitizeCacheDirectory(safe(CACHE_DIRECTORY), LOGGER::warn);
    }

    /** The low-disk threshold in MiB. */
    public static int lowDiskThresholdMiB() {
        return sanitizeThresholdMiB(safeInt(LOW_DISK_THRESHOLD_MIB), LOGGER::warn);
    }

    /** The strict default for export/preflight. */
    public static boolean preflightStrictDefault() {
        Boolean value = safeBool(PREFLIGHT_STRICT_DEFAULT);
        return value == null ? false : value;
    }

    // ---------------------------------------------------------------- policy
    // Pure, package-visible policy methods: ConfigValidationTest drives them with
    // invalid input and proves the default + warning without booting FML.

    static WorldGenerator sanitizeGenerator(String raw, WarningSink warnings) {
        WorldGenerator parsed = WorldGenerator.parse(raw);
        if (parsed == null) {
            warnings.warn("Chunk Porter: invalid client config value worldGenerator='" + raw
                    + "'; falling back to '" + WorldGenerator.FLAT.id() + "'");
            return WorldGenerator.FLAT;
        }
        return parsed;
    }

    static String sanitizeCacheDirectory(String raw, WarningSink warnings) {
        if (raw == null || raw.trim().isEmpty()) {
            warnings.warn("Chunk Porter: invalid client config value cacheDirectory='" + raw
                    + "'; falling back to '" + DEFAULT_CACHE_DIRECTORY + "'");
            return DEFAULT_CACHE_DIRECTORY;
        }
        return raw.trim();
    }

    static int sanitizeThresholdMiB(Integer raw, WarningSink warnings) {
        if (raw == null || raw < 0 || raw > MAX_LOW_DISK_THRESHOLD_MIB) {
            warnings.warn("Chunk Porter: invalid client config value lowDiskThresholdMiB=" + raw
                    + "; falling back to " + DEFAULT_LOW_DISK_THRESHOLD_MIB);
            return DEFAULT_LOW_DISK_THRESHOLD_MIB;
        }
        return raw;
    }

    private static Predicate<Object> validGenerator() {
        return value -> value instanceof String && WorldGenerator.parse((String) value) != null;
    }

    private static Predicate<Object> nonBlank() {
        return value -> value instanceof String && !((String) value).trim().isEmpty();
    }

    /** Reads a config value that may not be loaded yet without crashing. */
    private static String safe(ForgeConfigSpec.ConfigValue<String> value) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return null;
        }
    }

    private static Integer safeInt(ForgeConfigSpec.IntValue value) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return null;
        }
    }

    private static Boolean safeBool(ForgeConfigSpec.BooleanValue value) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return null;
        }
    }
}
