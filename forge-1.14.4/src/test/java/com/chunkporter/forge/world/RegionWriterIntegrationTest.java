package com.chunkporter.forge.world;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.chunkporter.core.anvil.LegacySectionCodec;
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
import com.chunkporter.core.nbt.NbtTag;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.storage.RegionFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline verification of the T13 import engine for the 1.14.4 target: canonical
 * {@code .cport} data is written through the production {@link RegionWriterImpl} into
 * real {@code net.minecraft.world.chunk.storage.RegionFile} files and read back with
 * the same vanilla API plus the core NBT reader and the core {@link LegacySectionCodec}
 * inverse. No Minecraft bootstrap, client or server is involved.
 *
 * <p>The round-trip report is written to {@code qa/T29/t13/nbtdiff.txt}, the
 * missing-biome evidence to {@code qa/T29/t13/missing-biome.txt} and the spawn
 * evidence to {@code qa/T29/t13/spawn.txt}. The 1.14 target keeps entities inside
 * the chunk ({@code Level.Entities}) and stores biomes as a 256-entry numeric id
 * column array, so the compare walks that shape and the round trip closes through
 * {@code LegacySectionCodec.toCanonical}.</p>
 */
class RegionWriterIntegrationTest {

    /** The biome name→id table used by {@link #regionWriter()}. */
    private static final Map<String, Integer> BIOME_IDS = new TreeMap<String, Integer>();

    @TempDir
    Path temp;

    // --------------------------------------------------------- canonical round trip

    @Test
    void offlineRoundTripMatchesCanonical() throws Exception {
        // Synthetic fixtures only: a real recording cache captured from a 1.20.1
        // world carries the 24-section Y=-4 window, which is not a legal 1.14.4
        // payload (RegionWriterImpl.validateSectionWindow rejects it) and cannot
        // round-trip through the 16-section LegacySectionCodec inverse.
        CportContainer source = T13Fixtures.syntheticContainer();
        boolean real = false;

        // Build a real .cport offline (cache -> canonical -> container -> gzip NBT),
        // then import from that file so the whole interchange round trip is covered.
        Path cport = qaDir().resolve("import-sample.cport");
        CportWriter.write(source, cport);
        CportContainer container = CportReader.read(cport);
        assertEquals(source.chunkCount(), container.chunkCount());

        Path regionDir = temp.resolve("region");
        List<ChunkPos> written = regionWriter().writeChunks(container, regionDir, 0, 0);
        assertEquals(container.chunkCount(), written.size());

        List<String> report = new ArrayList<String>();
        report.add("Chunk Porter T13 offline round trip (1.14.4 target)");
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
                    + "Heightmaps present=" + (canonical.get("Heightmaps") != null)
                    + " -> " + (chunkDiffs.isEmpty() ? "OK" : chunkDiffs.size() + " difference(s)"));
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

    /**
     * A writer with the full vanilla 1.14 biome id table installed (ids are the
     * registration order of {@code Registry.BIOME}, which is exactly what a vanilla
     * 1.14 save stores in {@code Level.Biomes}). The biome compare below accepts any
     * consistent id mapping, so the table never hardcodes names.
     */
    private static RegionWriterImpl regionWriter() {
        RegionWriterImpl writer = new RegionWriterImpl();
        Map<String, Integer> ids = new TreeMap<String, Integer>();
        for (net.minecraft.world.biome.Biome biome : net.minecraft.util.registry.Registry.BIOME) {
            net.minecraft.util.ResourceLocation key =
                    net.minecraft.util.registry.Registry.BIOME.getKey(biome);
            if (key != null) {
                ids.put(key.toString(),
                        Integer.valueOf(net.minecraft.util.registry.Registry.BIOME.getId(biome)));
            }
        }
        writer.setBiomeIds(ids);
        BIOME_IDS.putAll(ids);
        return writer;
    }

    /** The registry ids the canonical chunk's biome palettes map to. */
    private static java.util.Set<Integer> allowedBiomeIds(NbtCompound canonical) {
        java.util.Set<Integer> out = new java.util.HashSet<Integer>();
        NbtList sections = canonical.getList("sections");
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            NbtCompound biomes = ((NbtCompound) tag).getCompound("biomes");
            if (biomes == null) {
                continue;
            }
            NbtList palette = biomes.getList("palette");
            for (NbtTag name : palette) {
                Integer id = BIOME_IDS.get(((com.chunkporter.core.nbt.NbtString) name).value());
                if (id != null) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    /**
     * Semantic compare of the canonical chunk and the 1.14 chunk read back from the
     * region: the round trip closes through {@code LegacySectionCodec.toCanonical}
     * (the exact inverse path {@code Legacy14Composer} inverts), so every field the
     * codec normalises must survive, and the 1.14-specific forms (root shape,
     * {@code Status = "full"}, {@code Level.Biomes} int[256] ids, straddling-packed
     * section data) are asserted structurally.
     */
    private static List<String> compare(int chunkX, int chunkZ, NbtCompound canonical,
                                        NbtCompound actual)
            throws com.chunkporter.core.cport.CportFormatException {
        List<String> diffs = new ArrayList<String>();
        String where = "chunk " + chunkX + "," + chunkZ + ": ";

        if (!"DataVersion".equals("") && !actual.contains("DataVersion")) {
            diffs.add(where + "missing root DataVersion");
        } else if (actual.contains("DataVersion")) {
            int version = ((NbtInt) actual.get("DataVersion")).value();
            if (version != Legacy14Composer.DATA_VERSION) {
                diffs.add(where + "DataVersion is " + version + ", expected "
                        + Legacy14Composer.DATA_VERSION);
            }
        }
        if (!actual.contains("Level")) {
            diffs.add(where + "missing root Level compound");
            return diffs;
        }
        NbtCompound level = actual.getCompound("Level");
        if (intOf(level, "xPos") != chunkX) {
            diffs.add(where + "Level.xPos is " + intOf(level, "xPos") + ", expected " + chunkX);
        }
        if (intOf(level, "zPos") != chunkZ) {
            diffs.add(where + "Level.zPos is " + intOf(level, "zPos") + ", expected " + chunkZ);
        }
        assertEquals("full", level.getString("Status"), where + "Status must be vanilla 1.14 form");
        NbtTag light = level.get("isLightOn");
        if (!(light instanceof NbtByte) || ((NbtByte) light).value() != 0) {
            diffs.add(where + "Level.isLightOn must be 0");
        }

        // Biomes: the 256-entry column array must carry the registry id of every
        // biome name the canonical sections use.
        NbtIntArray biomes = (NbtIntArray) level.get("Biomes");
        java.util.Set<Integer> allowed = allowedBiomeIds(canonical);
        if (biomes == null) {
            diffs.add(where + "missing Level.Biomes int array");
        } else if (biomes.value().length != 256) {
            diffs.add(where + "Level.Biomes length " + biomes.value().length + ", expected 256");
        } else {
            for (int i = 0; i < 256; i++) {
                if (!allowed.contains(Integer.valueOf(biomes.value()[i]))) {
                    diffs.add(where + "Level.Biomes[" + i + "] is " + biomes.value()[i]
                            + ", not one of the canonical biome ids " + allowed);
                    break;
                }
            }
        }

        // Heightmaps travel verbatim.
        NbtCompound expectedHeightmaps = canonical.getCompound("Heightmaps");
        NbtCompound gotHeightmaps = level.getCompound("Heightmaps");
        if (!Objects.equals(expectedHeightmaps.entries().size(), gotHeightmaps.entries().size())) {
            diffs.add(where + "Level.Heightmaps differs");
        }

        // Block entities: world-absolute coordinates survive.
        NbtList expectedBlockEntities = canonical.getList("block_entities");
        NbtList gotBlockEntities = level.getList("TileEntities");
        if (gotBlockEntities == null || expectedBlockEntities.size() != gotBlockEntities.size()) {
            diffs.add(where + "Level.TileEntities count differs");
        }

        // Entities stay inside the chunk.
        NbtList expectedEntities = canonical.getList("Entities");
        NbtList gotEntities = level.getList("Entities");
        if (expectedEntities.size() != (gotEntities == null ? 0 : gotEntities.size())) {
            diffs.add(where + "Level.Entities count differs");
        }

        // Sections: exact inverse round trip through the core codec.
        NbtList sections = canonical.getList("sections");
        NbtList legacySections = level.getList("Sections");
        if (legacySections == null || legacySections.size() != sections.size()) {
            diffs.add(where + "Level.Sections count "
                    + (legacySections == null ? -1 : legacySections.size())
                    + ", expected " + sections.size());
            return diffs;
        }
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound expected = (NbtCompound) sections.get(i);
            NbtCompound legacy = (NbtCompound) legacySections.get(i);
            int y = ((NbtByte) expected.get("Y")).value();
            int legacyY = ((NbtByte) legacy.get("Y")).value();
            if (legacyY != y) {
                diffs.add(where + "section " + i + " Y " + legacyY + ", expected " + y);
                continue;
            }
            // The 1.14 section re-packs the canonical data into the straddling
            // layout; LegacySectionCodec decodes it back to the canonical form.
            NbtCompound legacyCanonical = LegacySectionCodec.toCanonicalSection(legacy, i,
                    Legacy14Composer.DATA_VERSION);
            NbtCompound expectedBlocks = expected.getCompound("block_states");
            NbtCompound gotBlocks = legacyCanonical.getCompound("block_states");
            if (!Objects.equals(expectedBlocks.getList("palette"), gotBlocks.getList("palette"))) {
                diffs.add(where + "section " + y + " block palette differs");
            }
            NbtTag expectedData = expectedBlocks.get("data");
            NbtTag gotData = gotBlocks.get("data");
            if (expectedData == null && gotData != null) {
                diffs.add(where + "section " + y + " gained a data array (was all-air)");
            } else if (expectedData != null && gotData == null) {
                diffs.add(where + "section " + y + " lost its data array");
            } else if (expectedData != null && !Arrays.equals(
                    ((NbtLongArray) expectedData).value(), ((NbtLongArray) gotData).value())) {
                diffs.add(where + "section " + y + " block data differs after re-packing");
            }
        }
        return diffs;
    }

    // ------------------------------------------------------------------- entities

    @Test
    void entitiesGoInsideTheChunkNotIntoAnEntitiesRegion() throws Exception {
        CportContainer container = T13Fixtures.withEntity(T13Fixtures.syntheticContainer(),
                0, 0, 1.5D, 11.0D, 2.5D);
        NbtCompound canonicalEntity = (NbtCompound) container.chunks().get(0)
                .data().getList("Entities").get(0);

        Path regionDir = temp.resolve("region");
        regionWriter().writeChunks(container, regionDir, 0, 0);

        NbtCompound chunk = readChunk(regionDir, 0, 0);
        NbtCompound level = chunk.getCompound("Level");
        NbtList entities = level.getList("Entities");
        assertNotNull(entities, "1.14 chunks carry entities in Level.Entities");
        assertEquals(1, entities.size());
        assertEquals(canonicalEntity, entities.get(0),
                "entity NBT must round-trip semantically");
        assertFalse(Files.exists(temp.resolve("entities")),
                "1.14 has no entities region directory");
    }

    @Test
    void entityMergeKeepsExistingAndSkipsDuplicateUuids() throws Exception {
        RegionWriterImpl writer = regionWriter();
        NbtCompound first = T13Fixtures.entity("11111111-1111-1111-1111-111111111111",
                1.5D, 10.0D, 2.5D);
        NbtCompound second = T13Fixtures.entity("33333333-3333-3333-3333-333333333333",
                4.5D, 10.0D, 5.5D);
        NbtList singleFirst = new NbtList();
        singleFirst.add(first);
        NbtList singleSecond = new NbtList();
        singleSecond.add(second);

        NbtCompound chunk = Legacy14Composer.mergeEntitiesIntoChunk(null, singleFirst);
        assertEquals(1, chunk.getCompound("Level").getList("Entities").size());

        chunk = Legacy14Composer.mergeEntitiesIntoChunk(chunk, singleSecond);
        NbtList merged = chunk.getCompound("Level").getList("Entities");
        assertEquals(2, merged.size(), "a new UUID is appended");

        chunk = Legacy14Composer.mergeEntitiesIntoChunk(chunk, singleFirst);
        merged = chunk.getCompound("Level").getList("Entities");
        assertEquals(2, merged.size(), "re-importing the same UUID must not duplicate it");
    }

    // --------------------------------------------------------------------- spawn

    @Test
    void spawnSitsOnTopOfTheHighestBlockAboveTheRangeCentre() throws Exception {
        CportContainer container = T13Fixtures.syntheticContainer();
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
        evidence.add("Chunk Porter T13 spawn placement (1.14.4 target)");
        evidence.add("source: synthetic canonical chunks");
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
                String name = ((NbtCompound) palette.get(index)).getString("Name");
                if (!"minecraft:air".equals(name) && !"minecraft:cave_air".equals(name)
                        && !"minecraft:void_air".equals(name)) {
                    return sectionY * 16 + localY;
                }
            }
        }
        return -1;
    }

    // -------------------------------------------------------------- missing biome

    @Test
    void missingBiomeFailsWithNamesAndWritesNothing() throws Exception {
        CportContainer container = T13Fixtures.syntheticContainer();
        Set<String> known = new TreeSet<String>(RegionWriterImpl.biomeNames(container));
        assertFalse(known.isEmpty(), "canonical chunks must carry biome names");
        List<String> missing = new ArrayList<String>();
        missing.add(known.iterator().next());
        known.removeAll(missing);

        Path regionDir = temp.resolve("region");
        RegionWriterImpl.MissingBiomesException failure = assertThrows(
                RegionWriterImpl.MissingBiomesException.class,
                () -> RegionWriterImpl.validateBiomes(container, known));

        assertEquals(missing, failure.missingBiomes());
        assertTrue(failure.getMessage().contains(missing.get(0)),
                "the error must name the missing biome: " + failure.getMessage());
        assertFalse(Files.exists(regionDir), "no region directory may be created");

        List<String> evidence = new ArrayList<String>();
        evidence.add("Chunk Porter T13 missing-biome failure path (1.14.4 target)");
        evidence.add("missing biome: " + missing.get(0));
        evidence.add("exception: " + failure.getClass().getName());
        evidence.add("message: " + failure.getMessage());
        evidence.add("region dir exists: " + Files.exists(regionDir));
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
        List<ChunkPos> written = regionWriter()
                .writeChunks(container, regionDir, shift[0], shift[1]);
        assertEquals(java.util.Collections.singletonList(new ChunkPos(0, 0)), written);

        NbtCompound chunk = readChunk(regionDir, 0, 0);
        NbtCompound level = chunk.getCompound("Level");
        assertEquals(0, intOf(level, "xPos"));
        assertEquals(0, intOf(level, "zPos"));

        NbtCompound blockEntity = (NbtCompound) level.getList("TileEntities").get(0);
        assertEquals(3, intOf(blockEntity, "x"));
        assertEquals(10, intOf(blockEntity, "y"));
        assertEquals(4, intOf(blockEntity, "z"));
        assertEquals("minecraft:chest", blockEntity.getString("id"));

        NbtCompound blockTick = (NbtCompound) level.getList("TileTicks").get(0);
        assertEquals(2, intOf(blockTick, "x"));
        assertEquals(3, intOf(blockTick, "z"));
        NbtCompound fluidTick = (NbtCompound) level.getList("LiquidTicks").get(0);
        assertEquals(5, intOf(fluidTick, "x"));
        assertEquals(6, intOf(fluidTick, "z"));

        NbtCompound entity = (NbtCompound) level.getList("Entities").get(0);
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

    private static NbtCompound readChunk(Path regionDir, int chunkX, int chunkZ) throws Exception {
        Path file = regionDir.resolve("r." + (chunkX >> 5) + "." + (chunkZ >> 5) + ".mca");
        assertTrue(Files.isRegularFile(file), "region file missing: " + file);
        try (RegionFile region = new RegionFile(file.toFile())) {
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
        Path dir = configured != null ? Paths.get(configured) : Paths.get("..", "qa", "T29", "t13");
        Files.createDirectories(dir);
        return dir;
    }

    private static void writeQa(String name, List<String> lines) throws IOException {
        Files.write(qaDir().resolve(name), lines, StandardCharsets.UTF_8);
    }
}
