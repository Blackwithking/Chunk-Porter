package com.chunkporter.neoforge.world;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline verification of the T13 import engine: canonical {@code .cport} data is
 * written through the production {@link RegionWriterImpl} into real
 * {@code net.minecraft.world.level.chunk.storage.RegionFile} files and read back with
 * the same vanilla API plus the core NBT reader. No Minecraft bootstrap, client or
 * server is involved.
 *
 * <p>The round-trip report is written to {@code qa/T13/nbtdiff.txt}, the missing-biome
 * evidence to {@code qa/T13/missing-biome.txt} and the spawn evidence to
 * {@code qa/T13/spawn.txt}.</p>
 */
class RegionWriterIntegrationTest {

    @TempDir
    Path temp;

    // --------------------------------------------------------- canonical round trip

    @Test
    void offlineRoundTripMatchesCanonical() throws Exception {
        CportContainer source = T13Fixtures.baseContainer();
        boolean real = T13Fixtures.realContainer() != null;

        // Build a real .cport offline (cache -> canonical -> container -> gzip NBT),
        // then import from that file so the whole interchange round trip is covered.
        Path cport = qaDir().resolve("import-sample.cport");
        CportWriter.write(source, cport);
        CportContainer container = CportReader.read(cport);
        assertEquals(source.chunkCount(), container.chunkCount());

        Path regionDir = temp.resolve("region");
        Path entitiesDir = temp.resolve("entities");
        RegionWriterImpl writer = new RegionWriterImpl();
        List<ChunkPos> written = writer.writeChunks(container, regionDir, entitiesDir, 0, 0);
        assertEquals(container.chunkCount(), written.size());

        List<String> report = new ArrayList<String>();
        report.add("Chunk Porter T13 offline round trip");
        report.add("source: " + (real ? "real recording cache (" + T13Fixtures.cacheRoot() + ")"
                : "synthetic canonical chunks (no recording cache on this machine)"));
        report.add("interchange file: " + cport + " (" + Files.size(cport) + " bytes)");
        report.add("");
        List<String> diffs = new ArrayList<String>();
        for (ChunkEntry entry : container.chunks()) {
            NbtCompound canonical = entry.data();
            NbtCompound actual = readChunk(regionDir, entry.x(), entry.z());
            List<String> chunkDiffs = compare(entry.x(), entry.z(), canonical, actual);
            diffs.addAll(chunkDiffs);
            report.add("chunk (" + entry.x() + "," + entry.z() + "): "
                    + canonical.getList("sections").size() + " sections, "
                    + canonical.getList("block_entities").size() + " block entities, "
                    + canonical.get("Heightmaps") + " -> "
                    + (chunkDiffs.isEmpty() ? "OK" : chunkDiffs.size() + " difference(s)"));
            for (String diff : chunkDiffs) {
                report.add("  DIFF " + diff);
            }
        }
        report.add("");
        report.add("RESULT: " + (diffs.isEmpty() ? "PASS - 0 differences" : "FAIL - "
                + diffs.size() + " difference(s)"));
        writeQa("nbtdiff.txt", report);

        assertTrue(diffs.isEmpty(), "round trip differs: " + String.join("; ", diffs));
    }

    /** Semantic compare of the canonical chunk and the chunk read back from the region. */
    private static List<String> compare(int chunkX, int chunkZ, NbtCompound canonical,
                                        NbtCompound actual) {
        List<String> diffs = new ArrayList<String>();
        String where = "chunk " + chunkX + "," + chunkZ + ": ";

        // 26.3 target chunks carry the 26.3 DataVersion (5023), while canonical stays 3465.
        if (intOf(actual, "DataVersion") != ChunkNbtComposer.DATA_VERSION) {
            diffs.add(where + "DataVersion is " + intOf(actual, "DataVersion") + ", expected "
                    + ChunkNbtComposer.DATA_VERSION);
        }
        assertField(diffs, where, "Status", canonical.get("Status"), actual.get("Status"));
        assertField(diffs, where, "Heightmaps", canonical.get("Heightmaps"), actual.get("Heightmaps"));
        assertField(diffs, where, "block_entities", canonical.getList("block_entities"),
                actual.getList("block_entities"));

        if (!actual.contains("xPos") || intOf(actual, "xPos") != chunkX) {
            diffs.add(where + "xPos is " + intOf(actual, "xPos") + ", expected " + chunkX);
        }
        if (!actual.contains("zPos") || intOf(actual, "zPos") != chunkZ) {
            diffs.add(where + "zPos is " + intOf(actual, "zPos") + ", expected " + chunkZ);
        }
        NbtList sections = canonical.getList("sections");
        int expectedMin = ChunkNbtComposer.minSectionY(sections);
        if (intOf(actual, "yPos") != expectedMin) {
            diffs.add(where + "yPos is " + intOf(actual, "yPos") + ", expected " + expectedMin);
        }
        if (actual.get("isLightOn") == null || ((NbtByte) actual.get("isLightOn")).value() != 0) {
            diffs.add(where + "isLightOn must be false");
        }
        if (actual.get("Entities") != null) {
            diffs.add(where + "legacy Entities list must not be written into the chunk");
        }

        NbtList actualSections = actual.getList("sections");
        if (actualSections == null || actualSections.size() != sections.size()) {
            diffs.add(where + "section count " + (actualSections == null ? -1
                    : actualSections.size()) + ", expected " + sections.size());
            return diffs;
        }
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound expected = (NbtCompound) sections.get(i);
            NbtCompound got = (NbtCompound) actualSections.get(i);
            int y = ((NbtByte) expected.get("Y")).value();
            if (!expected.get("Y").equals(got.get("Y"))) {
                diffs.add(where + "section " + i + " Y " + got.get("Y") + ", expected " + y);
                continue;
            }
            NbtCompound expectedBlocks = expected.getCompound("block_states");
            NbtCompound gotBlocks = got.getCompound("block_states");
            if (!Objects.equals(expectedBlocks.getList("palette"),
                    toCanonicalPalette(gotBlocks.getList("palette")))) {
                diffs.add(where + "section " + y + " block palette differs");
            }
            if (!Objects.equals(expectedBlocks.get("data"), gotBlocks.get("data"))) {
                diffs.add(where + "section " + y + " block data differs");
            }
            NbtCompound expectedBiomes = expected.getCompound("biomes");
            NbtCompound gotBiomes = got.getCompound("biomes");
            if (!Objects.equals(expectedBiomes.getList("palette"), gotBiomes.getList("palette"))) {
                diffs.add(where + "section " + y + " biome palette differs");
            }
            if (!Objects.equals(expectedBiomes.get("data"), gotBiomes.get("data"))) {
                diffs.add(where + "section " + y + " biome data differs");
            }
        }
        return diffs;
    }

    /** Maps a 26.3 block-state palette (string / {id, properties}) back to canonical form. */
    private static NbtList toCanonicalPalette(NbtList palette) {
        NbtList out = new NbtList();
        for (NbtTag tag : palette) {
            if (tag instanceof NbtString) {
                out.add(new NbtCompound().put("Name", tag));
            } else if (tag instanceof NbtCompound) {
                NbtCompound entry = (NbtCompound) tag;
                NbtCompound canonical = new NbtCompound();
                canonical.put("Name", new NbtString(entry.getString("id")));
                NbtCompound properties = entry.getCompound("properties");
                if (properties != null) {
                    canonical.put("Properties", properties);
                }
                out.add(canonical);
            } else {
                out.add(tag);
            }
        }
        return out;
    }

    private static void assertField(List<String> diffs, String where, String name,
                                    NbtTag expected, NbtTag actual) {
        if (!Objects.equals(expected, actual)) {
            diffs.add(where + name + " differs");
        }
    }

    // ------------------------------------------------------------------- entities

    @Test
    void entitiesGoToTheEntitiesRegionAndNotIntoTheChunk() throws Exception {
        CportContainer container = T13Fixtures.withEntity(T13Fixtures.syntheticContainer(),
                0, 0, 1.5D, -62.0D, 2.5D);
        NbtCompound canonicalEntity = (NbtCompound) container.chunks().get(0)
                .data().getList("Entities").get(0);

        Path regionDir = temp.resolve("region");
        Path entitiesDir = temp.resolve("entities");
        new RegionWriterImpl().writeChunks(container, regionDir, entitiesDir, 0, 0);

        NbtCompound chunk = readChunk(regionDir, 0, 0);
        assertNull(chunk.get("Entities"), "chunk NBT must not carry entities in 1.17+");

        NbtCompound entityChunk = readChunk(entitiesDir, 0, 0);
        assertEquals(ChunkNbtComposer.DATA_VERSION, intOf(entityChunk, "DataVersion"));
        assertArrayEquals(new int[] {0, 0},
                ((NbtIntArray) entityChunk.get("Position")).value());
        NbtList entities = entityChunk.getList("Entities");
        assertNotNull(entities);
        assertEquals(1, entities.size());
        assertEquals(canonicalEntity, entities.get(0),
                "entity NBT must round-trip byte-for-byte semantically");
    }

    @Test
    void entityMergeKeepsExistingAndSkipsDuplicateUuids() throws Exception {
        Path entitiesDir = temp.resolve("entities");
        RegionWriterImpl writer = new RegionWriterImpl();
        NbtCompound first = T13Fixtures.entity("11111111-1111-1111-1111-111111111111",
                1.5D, 10.0D, 2.5D);
        NbtCompound second = T13Fixtures.entity("33333333-3333-3333-3333-333333333333",
                4.5D, 10.0D, 5.5D);

        writer.writeEntityChunk(entitiesDir, 3, -2, single(first));
        writer.writeEntityChunk(entitiesDir, 3, -2, single(second));
        NbtList merged = readChunk(entitiesDir, 3, -2).getList("Entities");
        assertEquals(2, merged.size(), "a new UUID is appended");

        writer.writeEntityChunk(entitiesDir, 3, -2, single(first));
        merged = readChunk(entitiesDir, 3, -2).getList("Entities");
        assertEquals(2, merged.size(), "re-importing the same UUID must not duplicate it");
        assertArrayEquals(new int[] {3, -2},
                ((NbtIntArray) readChunk(entitiesDir, 3, -2).get("Position")).value());
    }

    // --------------------------------------------------------------------- spawn

    @Test
    void spawnSitsOnTopOfTheHighestBlockAboveTheRangeCentre() throws Exception {
        CportContainer container = T13Fixtures.baseContainer();
        int[] centre = RegionWriterImpl.rangeCentre(container);
        NbtCompound centreData = null;
        for (ChunkEntry entry : container.chunks()) {
            int[] absolute = RegionWriterImpl.absoluteChunk(entry, container.header());
            if (absolute[0] == centre[0] && absolute[1] == centre[1]) {
                centreData = entry.data();
            }
        }
        assertNotNull(centreData, "the range centre chunk must be part of the export");

        int expectedY = independentHighestBlock(centreData, 8, 8) + 1;
        BlockPos spawn = SpawnFinder.find(centreData, centre[0], centre[1]);
        assertEquals(new BlockPos(centre[0] * 16 + 8, expectedY, centre[1] * 16 + 8), spawn);

        List<String> evidence = new ArrayList<String>();
        evidence.add("Chunk Porter T13 spawn placement");
        evidence.add("source: " + (T13Fixtures.realContainer() != null
                ? "real recording cache" : "synthetic canonical chunks"));
        evidence.add("range centre chunk: " + centre[0] + "," + centre[1]);
        evidence.add("centre column local (8,8) highest non-air Y: " + (expectedY - 1));
        evidence.add("spawn: " + spawn.getX() + "," + spawn.getY() + "," + spawn.getZ());
        writeQa("spawn.txt", evidence);
    }

    /** Independent decode of the highest non-air block in one column (no production code). */
    private static int independentHighestBlock(NbtCompound chunkData, int localX, int localZ) {
        NbtList sections = chunkData.getList("sections");
        for (int i = sections.size() - 1; i >= 0; i--) {
            NbtCompound section = (NbtCompound) sections.get(i);
            int sectionY = ((NbtByte) section.get("Y")).value();
            NbtCompound blockStates = section.getCompound("block_states");
            NbtList palette = blockStates.getList("palette");
            long[] data = blockStates.get("data") == null
                    ? null : ((NbtLongArray) blockStates.get("data")).value();
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.size() - 1)));
            int perLong = 64 / bits;
            for (int localY = 15; localY >= 0; localY--) {
                int cell = (localY << 8) | (localZ << 4) | localX;
                int index = data == null ? 0
                        : (int) ((data[cell / perLong] >>> ((cell % perLong) * bits))
                                & ((1L << bits) - 1));
                NbtTag entry = palette.get(index);
                String name;
                if (entry instanceof NbtString) {
                    name = ((NbtString) entry).value();
                } else {
                    NbtCompound entryCompound = (NbtCompound) entry;
                    name = entryCompound.getString("Name");
                    if (name == null) {
                        name = entryCompound.getString("id");
                    }
                }
                if (!"minecraft:air".equals(name) && !"minecraft:cave_air".equals(name)
                        && !"minecraft:void_air".equals(name)) {
                    return sectionY * 16 + localY;
                }
            }
        }
        return -65;
    }

    // -------------------------------------------------------------- missing biome

    @Test
    void missingBiomeFailsWithNamesAndWritesNothing() throws Exception {
        CportContainer container = T13Fixtures.baseContainer();
        Set<String> known = new TreeSet<String>(RegionWriterImpl.biomeNames(container));
        assertFalse(known.isEmpty(), "canonical chunks must carry biome names");
        List<String> missing = new ArrayList<String>();
        missing.add(known.iterator().next());
        known.removeAll(missing);

        Path regionDir = temp.resolve("region");
        Path entitiesDir = temp.resolve("entities");
        RegionWriterImpl.MissingBiomesException failure = assertThrows(
                RegionWriterImpl.MissingBiomesException.class,
                () -> new RegionWriterImpl().importChunks(container, regionDir, entitiesDir,
                        known, 0, 0));

        assertEquals(missing, failure.missingBiomes());
        assertTrue(failure.getMessage().contains(missing.get(0)),
                "the error must name the missing biome: " + failure.getMessage());
        assertFalse(Files.exists(regionDir), "no region directory may be created");
        assertFalse(Files.exists(entitiesDir), "no entities directory may be created");

        List<String> evidence = new ArrayList<String>();
        evidence.add("Chunk Porter T13 missing-biome failure path");
        evidence.add("missing biome: " + missing.get(0));
        evidence.add("exception: " + failure.getClass().getName());
        evidence.add("message: " + failure.getMessage());
        evidence.add("region dir exists: " + Files.exists(regionDir));
        evidence.add("entities dir exists: " + Files.exists(entitiesDir));
        evidence.add("RESULT: PASS - explicit error, no partial world written");
        writeQa("missing-biome.txt", evidence);
    }

    // ------------------------------------------------------------------ to-origin

    @Test
    void toOriginTranslatesChunksBlockEntitiesEntitiesAndTicks() throws Exception {
        CportContainer container = T13Fixtures.shiftingContainer();
        int[] shift = RegionWriterImpl.shiftChunks(container, 0, 0, true);
        assertArrayEquals(new int[] {-5, -7}, shift,
                "the single chunk at (5,7) must land on the origin");

        Path regionDir = temp.resolve("region");
        Path entitiesDir = temp.resolve("entities");
        List<ChunkPos> written = new RegionWriterImpl()
                .writeChunks(container, regionDir, entitiesDir, shift[0], shift[1]);
        assertEquals(List.of(new ChunkPos(0, 0)), written);

        NbtCompound chunk = readChunk(regionDir, 0, 0);
        assertEquals(0, intOf(chunk, "xPos"));
        assertEquals(0, intOf(chunk, "zPos"));

        NbtCompound blockEntity = (NbtCompound) chunk.getList("block_entities").get(0);
        assertEquals(3, intOf(blockEntity, "x"));
        assertEquals(10, intOf(blockEntity, "y"));
        assertEquals(4, intOf(blockEntity, "z"));
        assertEquals("minecraft:chest", blockEntity.getString("id"));

        NbtCompound blockTick = (NbtCompound) chunk.getList("block_ticks").get(0);
        assertEquals(2, intOf(blockTick, "x"));
        assertEquals(3, intOf(blockTick, "z"));
        NbtCompound fluidTick = (NbtCompound) chunk.getList("fluid_ticks").get(0);
        assertEquals(5, intOf(fluidTick, "x"));
        assertEquals(6, intOf(fluidTick, "z"));

        NbtCompound entityChunk = readChunk(entitiesDir, 0, 0);
        NbtCompound entity = (NbtCompound) entityChunk.getList("Entities").get(0);
        NbtList pos = entity.getList("Pos");
        assertEquals(1.5D, ((NbtDouble) pos.get(0)).value(), 1.0E-9);
        assertEquals(11.0D, ((NbtDouble) pos.get(1)).value(), 1.0E-9);
        assertEquals(2.5D, ((NbtDouble) pos.get(2)).value(), 1.0E-9);
        assertEquals("minecraft:zombie", entity.getString("id"));
    }

    @Test
    void atFlagMovesTheRangeCentreToTheGivenColumn() throws Exception {
        CportContainer container = T13Fixtures.shiftingContainer();
        assertArrayEquals(new int[] {5, -15},
                RegionWriterImpl.shiftChunks(container, 160, -128, false));
        assertArrayEquals(new int[] {0, 0},
                RegionWriterImpl.shiftChunks(container, 0, 0, false));
    }

    // -------------------------------------------------------------------- helpers

    private static NbtList single(NbtCompound tag) {
        NbtList list = new NbtList();
        list.add(tag);
        return list;
    }

    private static NbtCompound readChunk(Path regionDir, int chunkX, int chunkZ) throws Exception {
        Path file = regionDir.resolve("r." + (chunkX >> 5) + "." + (chunkZ >> 5) + ".mca");
        assertTrue(Files.isRegularFile(file), "region file missing: " + file);
        try (RegionFile region = new RegionFile(
                new RegionStorageInfo("chunkporter", Level.OVERWORLD, "chunk"), file, regionDir, false)) {
            ChunkPos pos = new ChunkPos(chunkX, chunkZ);
            assertTrue(region.doesChunkExist(pos), "chunk not present in " + file);
            try (DataInputStream in = region.getChunkDataInputStream(pos)) {
                assertNotNull(in, "no chunk stream for " + pos);
                return NbtReader.readRoot(in).compound();
            }
        }
    }

    private static int intOf(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtInt ? ((NbtInt) tag).value() : Integer.MIN_VALUE;
    }

    private static Path qaDir() throws IOException {
        String configured = System.getProperty("chunkporter.qaDir");
        Path dir = configured != null ? Paths.get(configured) : Paths.get("..", "qa", "T13");
        Files.createDirectories(dir);
        return dir;
    }

    private static void writeQa(String name, List<String> lines) throws IOException {
        Files.write(qaDir().resolve(name), lines, StandardCharsets.UTF_8);
    }
}
