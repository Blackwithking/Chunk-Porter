package com.chunkporter.core.legacyid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;

/**
 * Tests the 1.7.10 level.dat builder ({@code docs/era-1.7.10.md} §1/§7 — field
 * set verified against the real 1.7.10 client jar's {@code WorldInfo} constants):
 * era field set, gzip read-back equality, and the rejection contract for
 * wrong-era files.
 */
class Legacy7LevelDatTest {

    @Test
    void createValidateAndReadBack(@TempDir Path dir) throws Exception {
        NbtCompound root = Legacy7LevelDat.create("qa world", 42L,
                Legacy7LevelDat.GAME_TYPE_CREATIVE, 5, 64, -7, 1234567890L, null);
        Legacy7LevelDat.validate(root);
        Path file = dir.resolve("level.dat");
        Legacy7LevelDat.write(file, root);
        NbtCompound readBack = Legacy7LevelDat.read(file);
        assertEquals(root, readBack);
        NbtCompound data = readBack.getCompound("Data");
        assertEquals(19133, ((NbtInt) data.get("version")).value());
        assertEquals(42L, ((com.chunkporter.core.nbt.NbtLong) data.get("RandomSeed")).value());
        assertEquals("default", data.getString("generatorName"));
        assertTrue(data.contains("generatorOptions"));
        // era GameRules set: no post-1.7.10 rules
        NbtCompound rules = data.getCompound("GameRules");
        assertTrue(rules.contains("doDaylightCycle"));
        assertTrue(rules.contains("naturalRegeneration"));
        assertTrue(!rules.contains("doWeatherCycle"), "introduced after 1.7.10");
        assertTrue(!rules.contains("randomTickSpeed"), "introduced after 1.7.10");
        assertTrue(!data.contains("DataVersion"), "1.7.10 has no DataVersion");
    }

    @Test
    void dataVersionTagIsRejectedAsWrongEra() {
        NbtCompound root = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        root.getCompound("Data").put("DataVersion", new NbtInt(1343));
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> Legacy7LevelDat.validate(root));
        assertTrue(e.getMessage().contains("DataVersion"), e.getMessage());
        assertTrue(e.getMessage().contains("1.7.10"), e.getMessage());
    }

    @Test
    void wrongAnvilVersionIsRejected() {
        NbtCompound root = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        root.getCompound("Data").put("version", new NbtInt(19132));
        assertThrows(CportFormatException.class, () -> Legacy7LevelDat.validate(root));
    }

    @Test
    void emptyLevelNameIsRejected() {
        NbtCompound root = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        root.getCompound("Data").put("LevelName",
                new com.chunkporter.core.nbt.NbtString(""));
        assertThrows(CportFormatException.class, () -> Legacy7LevelDat.validate(root));
    }

    @Test
    void missingDataCompoundIsRejected() {
        NbtCompound root = new NbtCompound();
        assertThrows(CportFormatException.class, () -> Legacy7LevelDat.validate(root));
    }
}
