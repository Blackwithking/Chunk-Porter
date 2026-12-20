package com.chunkporter.forge.config;

import com.chunkporter.forge.world.WorldGenerator;
import java.util.function.Predicate;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Client config for the import flow.
 *
 * <p>Only the world generator is configurable in v1. The value is read when an
 * import creates a world, so changing it does not require a restart.</p>
 */
public final class ImportConfig {

    public static final ForgeConfigSpec SPEC;

    /** {@code minecraft:flat} (default), {@code minecraft:the_void} or {@code minecraft:normal}. */
    public static final ForgeConfigSpec.ConfigValue<String> WORLD_GENERATOR;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        WORLD_GENERATOR = builder
                .comment("Overworld generator for worlds created by /chunkporter import.",
                        "Allowed values: minecraft:flat (default), minecraft:the_void, minecraft:normal.")
                .define("worldGenerator", "minecraft:flat", validGenerator());
        SPEC = builder.build();
    }

    private ImportConfig() {
    }

    /** The configured generator; an unknown value falls back to {@link WorldGenerator#FLAT}. */
    public static WorldGenerator generator() {
        WorldGenerator parsed = WorldGenerator.parse(WORLD_GENERATOR.get());
        return parsed == null ? WorldGenerator.FLAT : parsed;
    }

    private static Predicate<Object> validGenerator() {
        return value -> value instanceof String && WorldGenerator.parse((String) value) != null;
    }
}
