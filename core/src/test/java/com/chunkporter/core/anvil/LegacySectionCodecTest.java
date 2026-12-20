package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LegacySectionCodecTest {
    private static final String[] BIOMES = {"minecraft:plains", "minecraft:desert", "minecraft:forest"};

    // ---------------------------------------------------------------- golden fixtures

    @ParameterizedTest
    @ValueSource(strings = {"1.14.4", "1.16.5", "1.17.1"})
    void goldenRoundtrip(String label) throws Exception {
        NbtCompound input = fixture(label);
        NbtCompound level = input.getCompound("Level");
        int version = ((NbtInt) input.get("DataVersion")).value();
        boolean straddling = LegacySectionCodec.usesStraddlingPacking(version);

        NbtCompound canonical = LegacySectionCodec.toCanonical(input, BIOMES);
        assertEquals(input, fixture(label), "conversion must not mutate the input");

        NbtList sections = canonical.getList("sections");
        assertNotNull(sections);
        assertEquals(16, sections.size(), "16 sections, 256-height layout");
        for (int y = 0; y < 16; y++) {
            assertEquals((byte) y, ((NbtByte) ((NbtCompound) sections.get(y)).get("Y")).value(),
                    "sections are emitted in Y order");
        }
        assertEquals(input.get("DataVersion"), canonical.get("DataVersion"));
        assertEquals("minecraft:full", canonical.getString("Status"));
        assertFalse(canonical.contains("Level"));
        assertFalse(canonical.contains("isLightOn"));

        NbtDiffer.Result heightmaps = NbtDiffer.diff(level.getCompound("Heightmaps"),
                canonical.getCompound("Heightmaps"));
        assertTrue(heightmaps.equal(), heightmaps.toString());
        assertEquals(level.get("TileEntities"), canonical.getList("block_entities"));
        if (version == 2730) {
            assertTrue(canonical.getList("Entities").isEmpty(), "1.17 entities live elsewhere");
        } else {
            assertEquals(level.get("Entities"), canonical.getList("Entities"));
        }
        assertEquals(level.getList("TileTicks"), canonical.getList("block_ticks"));
        assertEquals(level.getList("LiquidTicks"), canonical.getList("fluid_ticks"));
        assertEquals(level.get("ToBeTicked"), canonical.get("ToBeTicked"));
        assertEquals(level.get("CustomMod"), canonical.get("CustomMod"));
        assertEquals(987654321L, ((NbtLong) canonical.get("InhabitedTime")).value());
        assertEquals(level.getCompound("Structures").get("Starts"),
                canonical.getCompound("structures").getCompound("starts"));
        assertEquals(level.getCompound("Structures").get("References"),
                canonical.getCompound("structures").get("References"));

        checkSection(sections, 0, 1, null, "air-only");
        checkSection(sections, 1, 3, 256, "3-entry palette");
        checkSection(sections, 2, 17, 342, "17-entry palette");
        checkSection(sections, 3, 300, 586, "300-entry palette (> 256 / direct boundary)");
        for (int y = 4; y < 16; y++) {
            checkSection(sections, y, 1, null, "empty Y=" + y);
        }
        NbtCompound oak = (NbtCompound) ((NbtCompound) sections.get(1))
                .getCompound("block_states").getList("palette").get(2);
        assertEquals("minecraft:oak_log", oak.getString("Name"));
        assertEquals("x", oak.getCompound("Properties").getString("axis"));
        assertFalse(((NbtCompound) sections.get(1)).contains("BlockLight"));
        assertFalse(((NbtCompound) sections.get(1)).contains("SkyLight"));

        boolean perColumn = ((NbtIntArray) level.get("Biomes")).length() == 256;
        for (int y = 0; y < 16; y++) {
            NbtCompound biomes = ((NbtCompound) sections.get(y)).getCompound("biomes");
            for (int cell = 0; cell < 64; cell++) {
                String expected = BIOMES[perColumn ? columnBiomeId(cell) : cellBiomeId(y, cell)];
                assertEquals(expected, biomeName(biomes, cell),
                        "biome cell " + y + "/" + cell);
            }
        }

        NbtCompound binary = binaryRoundtrip(canonical);
        NbtDiffer.Result diff = NbtDiffer.diff(canonical, binary);
        assertTrue(diff.equal(), diff.toString());
        System.out.println("PASS legacy " + label + " straddling=" + straddling
                + " biomes=" + (perColumn ? 256 : 1024)
                + " sections=16 blockLongs=" + ((NbtLongArray) ((NbtCompound) sections.get(3))
                        .getCompound("block_states").get("data")).length());
    }

    // ---------------------------------------------------------------- era packing

    @Test
    void straddlingVersusNonStraddling() throws Exception {
        NbtCompound one16 = section(1, 17, 1976);
        assertEquals(320, sourceLongs(one16));
        NbtCompound canonical = LegacySectionCodec.toCanonicalSection(one16, 0, 1976);
        assertEquals(342, longs(canonical));
        assertRamp(canonical, 17);
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(one16, 0, 2730)).getMessage()
                .contains("expected 342"));

        NbtCompound one17 = section(1, 17, 2730);
        assertEquals(342, sourceLongs(one17));
        assertEquals(342, longs(LegacySectionCodec.toCanonicalSection(one17, 0, 2730)));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(one17, 0, 1976)).getMessage()
                .contains("expected 320"));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 16, 17, 256, 257, 300, 4096})
    void directPaletteBoundary(int paletteSize) throws Exception {
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        int canonicalLongs = (4096 + (64 / bits) - 1) / (64 / bits);
        for (int version : new int[] {1976, 2730}) {
            NbtCompound canonical = LegacySectionCodec.toCanonicalSection(
                    section(3, paletteSize, version), 0, version);
            NbtCompound blocks = canonical.getCompound("block_states");
            assertEquals(paletteSize, blocks.getList("palette").size());
            if (paletteSize == 1) {
                assertFalse(blocks.contains("data"));
            } else {
                assertEquals(canonicalLongs, longs(canonical));
                assertRamp(canonical, paletteSize);
            }
        }
        NbtCompound bad = section(3, 17, 2730);
        long[] raw = ((NbtLongArray) bad.get("BlockStates")).value();
        raw[0] = (raw[0] & ~31L) | 17L;
        bad.put("BlockStates", new NbtLongArray(raw));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(bad, 0, 2730)).getMessage()
                .contains("out of range"), "palette index outside the palette");
        NbtCompound shortArray = section(3, 17, 2730);
        shortArray.put("BlockStates", new NbtLongArray(new long[341]));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(shortArray, 0, 2730)).getMessage()
                .contains("expected 342"), "wrong long-array length");
    }

    // ---------------------------------------------------------------- sections

    @Test
    void missingDuplicateAndOutOfRangeSections() throws Exception {
        NbtCompound input = fixture("1.16.5");
        NbtList original = input.getCompound("Level").getList("Sections");

        NbtList fewer = new NbtList();
        for (int i = 0; i < original.size(); i++) {
            if (((NbtByte) ((NbtCompound) original.get(i)).get("Y")).value() != 5) {
                fewer.add(original.get(i));
            }
        }
        input.getCompound("Level").put("Sections", fewer);
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonical(input, BIOMES)).getMessage()
                .contains("missing section Y=5"));

        NbtList duplicate = new NbtList();
        for (int i = 0; i < original.size(); i++) {
            duplicate.add(original.get(i));
        }
        duplicate.add(original.get(0));
        input.getCompound("Level").put("Sections", duplicate);
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonical(input, BIOMES)).getMessage()
                .contains("duplicate section Y=0"));

        input.getCompound("Level").put("Sections", original);
        ((NbtCompound) original.get(0)).put("Y", new NbtByte((byte) 16));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonical(input, BIOMES)).getMessage()
                .contains("out of range"));
    }

    @Test
    void paletteLessSectionIsEmptyAir() throws Exception {
        NbtCompound input = fixture("1.17.1");
        NbtCompound level = input.getCompound("Level");
        NbtList sections = level.getList("Sections");
        for (int i = 0; i < sections.size(); i++) {
            if (((NbtByte) ((NbtCompound) sections.get(i)).get("Y")).value() == 5) {
                ((NbtCompound) sections.get(i)).remove("Palette");
                ((NbtCompound) sections.get(i)).remove("BlockStates");
                ((NbtCompound) sections.get(i)).remove("BlockLight");
                ((NbtCompound) sections.get(i)).remove("SkyLight");
            }
        }
        NbtCompound canonical = LegacySectionCodec.toCanonical(input, BIOMES);
        NbtCompound empty = (NbtCompound) canonical.getList("sections").get(5);
        NbtCompound blocks = empty.getCompound("block_states");
        assertEquals(1, blocks.getList("palette").size());
        assertEquals("minecraft:air",
                ((NbtCompound) blocks.getList("palette").get(0)).getString("Name"));
        assertFalse(blocks.contains("data"));

        NbtCompound single = new NbtCompound();
        single.put("Y", new NbtByte((byte) 1));
        NbtList stone = new NbtList();
        stone.add(new NbtCompound().put("Name", new NbtString("minecraft:stone")));
        single.put("Palette", stone);
        single.put("BlockStates", new NbtLongArray(new long[256]));
        NbtCompound out = LegacySectionCodec.toCanonicalSection(single, 0, 2586);
        assertEquals(1, out.getCompound("block_states").getList("palette").size());
        assertFalse(out.getCompound("block_states").contains("data"));

        NbtLongArray nonzero = new NbtLongArray(new long[256]);
        long[] raw = nonzero.value();
        raw[0] = 1L;
        single.put("BlockStates", new NbtLongArray(raw));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(single, 0, 2586)).getMessage()
                .contains("index 0"));
    }

    // ---------------------------------------------------------------- biomes

    @Test
    void biomeLayoutsAndFailures() throws Exception {
        int[] columns = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                columns[z * 16 + x] = ((x >> 3) + (z >> 3)) % 3;
            }
        }
        NbtCompound first = LegacySectionCodec.biomeSection(columns, 0,
                LegacySectionCodecTest::resolver);
        NbtCompound last = LegacySectionCodec.biomeSection(columns, 15,
                LegacySectionCodecTest::resolver);
        assertTrue(NbtDiffer.diff(first, last).equal(),
                "1.14 columns repeat for every section");
        for (int cell = 0; cell < 64; cell++) {
            assertEquals(BIOMES[columnBiomeId(cell)], biomeName(first, cell));
        }

        int[] cells = new int[1024];
        for (int y = 0; y < 16; y++) {
            for (int cell = 0; cell < 64; cell++) {
                cells[y * 64 + cell] = (y * 7 + cell) % 3;
            }
        }
        NbtCompound layered = LegacySectionCodec.biomeSection(cells, 9,
                LegacySectionCodecTest::resolver);
        for (int cell = 0; cell < 64; cell++) {
            assertEquals(BIOMES[cellBiomeId(9, cell)], biomeName(layered, cell));
        }

        assertTrue(assertThrows(CportFormatException.class, () -> LegacySectionCodec.biomeSection(
                new int[10], 0, LegacySectionCodecTest::resolver)).getMessage()
                .contains("256 or 1024"));
        int[] unknown = new int[256];
        for (int i = 0; i < unknown.length; i++) {
            unknown[i] = 3;
        }
        assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.biomeSection(unknown, 0, LegacySectionCodecTest::resolver));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.biomeSection(columns, 0, id -> "")).getMessage()
                .contains("returned no name"));
    }

    // ---------------------------------------------------------------- guards

    @Test
    void statusAndVersionGuards() throws Exception {
        NbtCompound input = fixture("1.16.5");
        input.getCompound("Level").put("Status", new NbtString("features"));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonical(input, BIOMES)).getMessage()
                .contains("not fully generated"));

        NbtCompound absent = fixture("1.16.5");
        absent.getCompound("Level").remove("Status");
        assertEquals("minecraft:full",
                LegacySectionCodec.toCanonical(absent, BIOMES).getString("Status"));

        for (int version : new int[] {1631, 2400, 2860}) {
            NbtCompound bad = fixture("1.16.5");
            bad.put("DataVersion", new NbtInt(version));
            assertTrue(assertThrows(CportFormatException.class,
                    () -> LegacySectionCodec.toCanonical(bad, BIOMES)).getMessage()
                    .contains("unsupported legacy chunk DataVersion"));
        }
        assertTrue(LegacySectionCodec.isSupportedDataVersion(1952));
        assertTrue(LegacySectionCodec.isSupportedDataVersion(2230));
        assertTrue(LegacySectionCodec.isSupportedDataVersion(2529));
        assertTrue(LegacySectionCodec.isSupportedDataVersion(2730));
        assertFalse(LegacySectionCodec.isSupportedDataVersion(2231));
        assertFalse(LegacySectionCodec.isSupportedDataVersion(2528));
        assertTrue(LegacySectionCodec.usesStraddlingPacking(1976));
        assertTrue(LegacySectionCodec.usesStraddlingPacking(2230));
        assertFalse(LegacySectionCodec.usesStraddlingPacking(2586));
        assertFalse(LegacySectionCodec.usesStraddlingPacking(2730));
    }

    @Test
    void paletteEntryValidation() throws Exception {
        NbtCompound missingName = section(1, 3, 2586);
        ((NbtCompound) missingName.getList("Palette").get(0)).remove("Name");
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(missingName, 0, 2586)).getMessage()
                .contains("non-empty string 'Name'"));

        NbtCompound emptyName = section(1, 3, 2586);
        ((NbtCompound) emptyName.getList("Palette").get(0)).put("Name", new NbtString(""));
        assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(emptyName, 0, 2586));

        NbtCompound nonCompound = new NbtCompound().put("Y", new NbtByte((byte) 1))
                .put("Palette", new NbtList().add(new NbtString("not-a-compound")))
                .put("BlockStates", new NbtLongArray(new long[256]));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(nonCompound, 0, 2586)).getMessage()
                .contains("must be a compound"));

        NbtCompound badProperties = section(1, 3, 2586);
        ((NbtCompound) badProperties.getList("Palette").get(0))
                .put("Properties", new NbtInt(5));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(badProperties, 0, 2586)).getMessage()
                .contains("Properties must be a compound"));

        NbtCompound badY = section(1, 3, 2586);
        badY.remove("Y");
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(badY, 0, 2586)).getMessage()
                .contains("TAG_Byte 'Y'"));

        NbtCompound emptyPalette = new NbtCompound().put("Y", new NbtByte((byte) 1))
                .put("Palette", new NbtList());
        assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(emptyPalette, 0, 2586));

        NbtCompound orphanStates = new NbtCompound().put("Y", new NbtByte((byte) 1))
                .put("BlockStates", new NbtLongArray(new long[256]));
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(orphanStates, 0, 2586)).getMessage()
                .contains("without a Palette"));

        NbtCompound huge = section(1, 4096, 2586);
        NbtList big = new NbtList();
        for (int i = 0; i <= 4096; i++) {
            big.add(new NbtCompound().put("Name", new NbtString("t28:b" + i)));
        }
        huge.put("Palette", big);
        assertTrue(assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonicalSection(huge, 0, 2586)).getMessage()
                .contains("at most 4096"));
    }

    @Test
    void noPartialOutputOnFailure() throws Exception {
        NbtCompound input = fixture("1.14.4");
        NbtList sections = input.getCompound("Level").getList("Sections");
        for (int i = 0; i < sections.size(); i++) {
            if (((NbtByte) ((NbtCompound) sections.get(i)).get("Y")).value() == 3) {
                ((NbtCompound) sections.get(i)).put("BlockStates",
                        new NbtLongArray(new long[10]));
            }
        }
        NbtCompound before = binaryRoundtrip(input);
        assertThrows(CportFormatException.class,
                () -> LegacySectionCodec.toCanonical(input, BIOMES));
        NbtCompound after = binaryRoundtrip(input);
        NbtDiffer.Result diff = NbtDiffer.diff(before, after);
        assertTrue(diff.equal(), "a failed conversion must not mutate its input: " + diff);
    }

    // ---------------------------------------------------------------- helpers

    private static void checkSection(NbtList sections, int y, int paletteSize,
            Integer dataLength, String what) throws Exception {
        NbtCompound section = (NbtCompound) sections.get(y);
        NbtCompound blocks = section.getCompound("block_states");
        assertEquals(paletteSize, blocks.getList("palette").size(), what + " palette");
        if (dataLength == null) {
            assertFalse(blocks.contains("data"), what + " omits data");
        } else {
            assertEquals(dataLength, longs(section), what + " long count");
            assertRamp(section, paletteSize);
        }
    }

    private static void assertRamp(NbtCompound section, int paletteSize) {
        int[] cells = unpack(section.getCompound("block_states"), 4096);
        for (int cell = 0; cell < 4096; cell++) {
            assertEquals(cell % paletteSize, cells[cell], "cell " + cell);
        }
    }

    private static int longs(NbtCompound section) {
        return ((NbtLongArray) section.getCompound("block_states").get("data")).length();
    }

    private static int sourceLongs(NbtCompound section) {
        return ((NbtLongArray) section.get("BlockStates")).length();
    }

    private static NbtCompound section(int y, int paletteSize, int dataVersion) {
        NbtList palette = new NbtList();
        for (int i = 0; i < paletteSize; i++) {
            palette.add(new NbtCompound().put("Name", new NbtString("t28:block_" + i)));
        }
        int[] indices = new int[4096];
        for (int cell = 0; cell < indices.length; cell++) {
            indices[cell] = cell % paletteSize;
        }
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        long[] packed = LegacySectionCodec.usesStraddlingPacking(dataVersion)
                ? packStraddling(indices, bits)
                : PalettedContainerCodec.pack(indices, bits, 4096);
        return new NbtCompound().put("Y", new NbtByte((byte) y)).put("Palette", palette)
                .put("BlockStates", new NbtLongArray(packed));
    }

    static long[] packStraddling(int[] indices, int bits) {
        long[] out = new long[(indices.length * bits + 63) / 64];
        for (int cell = 0; cell < indices.length; cell++) {
            long bit = (long) cell * bits;
            int longIndex = (int) (bit >>> 6);
            int offset = (int) (bit & 63L);
            out[longIndex] |= ((long) indices[cell]) << offset;
            if (offset + bits > 64) {
                out[longIndex + 1] |= ((long) indices[cell]) >>> (64 - offset);
            }
        }
        return out;
    }

    private static int[] unpack(NbtCompound container, int cells) {
        NbtList palette = container.getList("palette");
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        long[] data = ((NbtLongArray) container.get("data")).value();
        int perLong = 64 / bits;
        int[] out = new int[cells];
        for (int i = 0; i < cells; i++) {
            out[i] = (int) ((data[i / perLong] >>> ((i % perLong) * bits))
                    & ((1L << bits) - 1L));
        }
        return out;
    }

    private static String biomeName(NbtCompound biome, int cell) {
        NbtList palette = biome.getList("palette");
        if (palette.size() == 1) {
            return ((NbtString) palette.get(0)).value();
        }
        long[] data = ((NbtLongArray) biome.get("data")).value();
        int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        int perLong = 64 / bits;
        int index = (int) ((data[cell / perLong] >>> ((cell % perLong) * bits))
                & ((1L << bits) - 1L));
        return ((NbtString) palette.get(index)).value();
    }

    static int columnBiomeId(int cell) {
        int x = (cell & 3) * 4 + 2;
        int z = ((cell >> 2) & 3) * 4 + 2;
        return ((x >> 3) + (z >> 3)) % 3;
    }

    static int cellBiomeId(int sectionY, int cell) {
        return (sectionY * 7 + cell) % 3;
    }

    private static String resolver(int id) throws CportFormatException {
        if (id < 0 || id >= BIOMES.length) {
            throw new CportFormatException("unknown legacy biome ID " + id);
        }
        return BIOMES[id];
    }

    private static NbtCompound fixture(String label) throws Exception {
        String path = "/golden/legacy-" + label + ".nbt";
        InputStream raw = LegacySectionCodecTest.class.getResourceAsStream(path);
        if (raw == null) {
            throw new IOException("missing resource " + path);
        }
        try (InputStream in = raw) {
            return NbtReader.readRoot(in).compound();
        }
    }

    private static NbtCompound binaryRoundtrip(NbtCompound input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtWriter.writeRoot(out, "", input);
        return NbtReader.readRoot(new ByteArrayInputStream(out.toByteArray())).compound();
    }
}