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
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;

/** Tests the 1.12.2 level.dat builder: shape, write/read round trip, validation. */
class LegacyLevelDatTest {

    @TempDir
    Path dir;

    @Test
    void createProducesValidRootAndRoundTrips() throws Exception {
        NbtCompound root = LegacyLevelDat.create("chunk_porter test 0,0 20261220", 12345L,
                LegacyLevelDat.GAME_TYPE_CREATIVE, 16, 64, -32, 1000L, null);
        LegacyLevelDat.validate(root);
        NbtCompound data = root.getCompound("Data");
        assertEquals(19133, ((NbtInt) data.get("version")).value());
        assertEquals(1343, ((NbtInt) data.get("DataVersion")).value());
        assertEquals("chunk_porter test 0,0 20261220", data.getString("LevelName"));
        assertEquals(12345L, ((NbtLong) data.get("RandomSeed")).value());
        assertEquals("default", data.getString("generatorName"));
        assertEquals(16, ((NbtInt) data.get("SpawnX")).value());
        assertEquals(-32, ((NbtInt) data.get("SpawnZ")).value());
        assertEquals(1, ((NbtInt) data.get("GameType")).value());

        Path file = dir.resolve("level.dat");
        LegacyLevelDat.write(file, root);
        NbtCompound read = LegacyLevelDat.read(file);
        assertEquals(root, read);
        LegacyLevelDat.validate(read);
    }

    @Test
    void extrasAreStoredAndSurviveRoundTrip() throws Exception {
        NbtCompound extras = new NbtCompound();
        NbtCompound mark = new NbtCompound();
        mark.put("Kind", new NbtString("server"));
        mark.put("Name", new NbtString("survival.example.net"));
        extras.put("ChunkPorterSource", mark);
        NbtCompound root = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, extras);
        Path file = dir.resolve("level.dat");
        LegacyLevelDat.write(file, root);
        NbtCompound read = LegacyLevelDat.read(file).getCompound("Data")
                .getCompound("ChunkPorterSource");
        assertEquals("server", read.getString("Kind"));
    }

    @Test
    void wrongVersionIsRejectedLikeTheSaveLoaderWould() {
        NbtCompound root = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        root.getCompound("Data").put("version", new NbtInt(19132)); // pre-Anvil McRegion
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyLevelDat.validate(root));
        assertTrue(e.getMessage().contains("19133"), e.getMessage());

        NbtCompound noName = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        noName.getCompound("Data").put("LevelName", new NbtString(""));
        assertThrows(CportFormatException.class, () -> LegacyLevelDat.validate(noName));

        NbtCompound noData = new NbtCompound();
        assertThrows(CportFormatException.class, () -> LegacyLevelDat.validate(noData));
    }

    @Test
    void missingFileFailsCleanly() {
        assertThrows(java.io.IOException.class,
                () -> LegacyLevelDat.read(dir.resolve("absent.dat")));
        assertTrue(!Files.exists(dir.resolve("absent.dat")));
    }
}
