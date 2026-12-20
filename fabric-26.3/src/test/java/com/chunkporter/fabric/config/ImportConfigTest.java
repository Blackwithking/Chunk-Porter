package com.chunkporter.fabric.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.chunkporter.fabric.world.WorldGenerator;
import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;

/**
 * Import-config robustness contract (Fabric 26.3): a missing/unreadable config
 * file and an unknown configured value never crash the mod; the generator
 * falls back to {@link WorldGenerator#FLAT}. The TOML-free properties file and
 * the fallback are the same logic the entrypoint runs, exercised here without
 * booting the Fabric loader (the {@code worldGenerator} field is written
 * reflectively to simulate a loaded config).
 */
class ImportConfigTest {

    private static void setConfigured(String value) throws Exception {
        Field field = ImportConfig.class.getDeclaredField("worldGenerator");
        field.setAccessible(true);
        field.set(null, value);
    }

    @Test
    void defaultGeneratorIsFlat() {
        assertEquals("minecraft:flat", WorldGenerator.FLAT.id());
        // WorldGenerator.parse(null) is the "unset" path used before any load.
        assertSame(WorldGenerator.FLAT, WorldGenerator.parse(null));
    }

    @Test
    void unknownConfiguredValueFallsBackToFlat() throws Exception {
        setConfigured("minecraft:amplified-with-mods");
        assertSame(WorldGenerator.FLAT, ImportConfig.generator());
    }

    @Test
    void voidGeneratorIsAccepted() throws Exception {
        setConfigured(WorldGenerator.THE_VOID.id());
        assertSame(WorldGenerator.THE_VOID, ImportConfig.generator());
    }

    @Test
    void parseReturnsNullForUnknown() {
        assertNull(WorldGenerator.parse(""));
        assertNull(WorldGenerator.parse("not-a-generator"));
        // null means "unset" in WorldGenerator.parse and falls back to flat.
        assertSame(WorldGenerator.FLAT, WorldGenerator.parse(null));
    }
}
