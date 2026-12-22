package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.DeltaKind;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;

/**
 * F6 regression coverage for the 1.14.4 / 1.15.2 chunk-packet wire format:
 * the pre-20w17a straddling bit stream, the capture layer's section-mask
 * prefix, the flat biome tail (256 per-column for 1.14.4, 1024 per-cell for
 * 1.15.2), air fill for sections the server omitted, malformed-input
 * rejection and delta replay on top of a legacy baseline.
 */
class LegacyWireChunkCodecTest {

    private static final int SECTIONS = 16;

    @Test
    void fullMaskParsesStraddlingSectionsAndColumnBiomeTail() throws Exception {
        byte[] raw = fullMaskLegacyChunk();
        List<ChunkSectionCodec> sections = LegacyWireChunkCodec.readAll(raw, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot());
        assertEquals(SECTIONS, sections.size());

        // Section 0: 7-bit indirect palette - indices straddle long boundaries.
        PalettedContainerCodec blocks0 = sections.get(0).blockStates();
        assertEquals(3, blocks0.paletteSize());
        int[] expectedPalette = {1, 2, 3};
        for (int cell : new int[] {0, 1, 2, 3, 9, 10, 63, 64, 4094, 4095}) {
            assertEquals(cell % 3, blocks0.indexAt(cell), "palette index at cell " + cell);
            assertEquals(expectedPalette[cell % 3],
                    blocks0.paletteId(blocks0.indexAt(cell)), "registry id at cell " + cell);
        }

        // Section 1: 12-bit direct (global) palette - bare registry ids,
        // first-encounter palette order.
        PalettedContainerCodec blocks1 = sections.get(1).blockStates();
        assertEquals(2, blocks1.paletteSize());
        assertEquals(4, blocks1.paletteId(0));
        assertEquals(5, blocks1.paletteId(1));
        assertEquals(0, blocks1.indexAt(0));
        assertEquals(1, blocks1.indexAt(1));

        // Section 2: 4-bit single-entry palette.
        PalettedContainerCodec blocks2 = sections.get(2).blockStates();
        assertEquals(1, blocks2.paletteSize());
        assertEquals(1, blocks2.paletteId(0));

        // 1.14.4 biome tail: per-column ids sampled at the middle of each 4x4.
        PalettedContainerCodec biomes0 = sections.get(0).biomes();
        for (int cell = 0; cell < 64; cell++) {
            int x = (cell & 3) * 4 + 2;
            int z = ((cell >> 2) & 3) * 4 + 2;
            assertEquals((z * 5 + x * 3) % 8, biomes0.paletteId(biomes0.indexAt(cell)),
                    "biome registry id at cell " + cell);
        }
    }

    @Test
    void legacyParseProducesSixteenCanonicalSections() throws Exception {
        NbtCompound data = CanonicalChunkParser.toCanonicalLegacy(
                chunk(fullMaskLegacyChunk()), 0, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256);
        NbtList sectionList = data.getList("sections");
        assertEquals(SECTIONS, sectionList.size());
        for (int i = 0; i < SECTIONS; i++) {
            NbtCompound section = (NbtCompound) sectionList.get(i);
            assertEquals((byte) i, ((NbtByte) section.get("Y")).value(), "section Y");
        }

        // The straddling wire stream is re-packed to the canonical non-straddling
        // layout: 3-entry palette -> 4 bits -> 4096 * 4 / 64 = 256 longs.
        NbtCompound blocks0 = GoldenDumpFixture.section(data, 0).getCompound("block_states");
        assertEquals(256, ((NbtLongArray) blocks0.get("data")).value().length);
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 0, 0, 0));
        assertEquals("minecraft:state_2", GoldenDumpFixture.blockStateName(data, 1, 0, 0));
        assertEquals("minecraft:state_3", GoldenDumpFixture.blockStateName(data, 2, 0, 0));
        // Cell 9 starts at bit 63 of the 7-bit stream and straddles into long 1.
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 9, 0, 0));
        // Section 1 decoded its direct palette into first-encounter order.
        assertEquals("minecraft:state_4", GoldenDumpFixture.blockStateName(data, 0, 16, 0));
        assertEquals("minecraft:state_5", GoldenDumpFixture.blockStateName(data, 1, 16, 0));
        // A single-entry palette omits the canonical data array.
        NbtCompound blocks2 = GoldenDumpFixture.section(data, 2).getCompound("block_states");
        assertNull(blocks2.get("data"), "single-entry palette carries no data array");
        assertEquals(1, blocks2.getList("palette").size());
    }

    @Test
    void sparseMaskFillsMissingSectionsWithAir() throws Exception {
        WireBytes body = new WireBytes();
        for (int s = 0; s < SECTIONS; s += 2) {
            addLegacySection(body, 0, 4, new int[] {1}, new int[4096]);
        }
        byte[] raw = concat(new WireBytes().i32(0x5555).bytes(), body.bytes(),
                uniformBiomeTail(256, 1));
        List<ChunkSectionCodec> sections = LegacyWireChunkCodec.readAll(raw, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot());
        assertEquals(SECTIONS, sections.size());
        for (int s = 0; s < SECTIONS; s += 2) {
            assertEquals(1, sections.get(s).blockStates().paletteId(0),
                    "present section " + s + " keeps its wire palette");
        }
        for (int s = 1; s < SECTIONS; s += 2) {
            PalettedContainerCodec blocks = sections.get(s).blockStates();
            assertTrue(blocks.isSingleValued(), "missing section " + s + " is single-valued");
            assertEquals(0, blocks.paletteId(0), "missing section " + s + " is air");
            assertNull(blocks.canonicalData(), "air section carries no data array");
        }
        // Biomes still cover every section, air ones included.
        assertEquals(1, sections.get(3).biomes().paletteId(0));
    }

    @Test
    void cell1024BiomeTailMapsSectionCellsDirectly() throws Exception {
        WireBytes body = new WireBytes();
        // Only section 5 is on the wire; every other section is air.
        addLegacySection(body, 0, 4, new int[] {1}, new int[4096]);
        // Tail ids are i % 8, so section 5's cells hold (5 * 64 + cell) % 8 = cell % 8.
        WireBytes tail = new WireBytes();
        for (int i = 0; i < 1024; i++) {
            tail.i32(i % 8);
        }
        byte[] raw = concat(new WireBytes().i32(1 << 5).bytes(), body.bytes(), tail.bytes());
        List<ChunkSectionCodec> sections = LegacyWireChunkCodec.readAll(raw, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.CELL_1024, snapshot());
        assertEquals(1, sections.get(5).blockStates().paletteId(0));
        for (int cell = 0; cell < 64; cell++) {
            assertEquals(cell % 8, sections.get(5).biomes().paletteId(
                    sections.get(5).biomes().indexAt(cell)), "biome cell " + cell);
            assertEquals(cell % 8, sections.get(0).biomes().paletteId(
                    sections.get(0).biomes().indexAt(cell)), "air-section biome cell " + cell);
        }
        assertEquals(0, sections.get(0).blockStates().paletteId(0), "section 0 is air");
    }

    @Test
    void blockUpdateDeltaReplaysOntoLegacySections() throws Exception {
        CapturedChunk chunk = chunk(fullMaskLegacyChunk());
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(3)).put("Y", new NbtInt(0)).put("Z", new NbtInt(4))
                .put("StateId", new NbtInt(7));
        chunk.appendDelta(new ChunkDelta(1L, DeltaKind.BLOCK_UPDATE, payload));
        NbtCompound data = CanonicalChunkParser.toCanonicalLegacy(chunk, 0, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256);
        assertEquals("minecraft:state_7", GoldenDumpFixture.blockStateName(data, 3, 0, 4));
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 0, 0, 0));
    }

    @Test
    void modernMaskedSectionsAndCell1024TailParse() throws Exception {
        // 1.16.5 / 1.17.1 wire: one block container per section in the plain
        // 1.16+ non-straddling VARINT_LENGTH form (no bits == 0 encoding).
        WireBytes body = new WireBytes();
        int[] pattern = new int[4096];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = i % 2;
        }
        addModernSection(body, 4096, 5, new int[] {1, 2}, pattern);
        addModernSection(body, 0, 4, new int[] {3}, new int[4096]);
        // Tail id at i is (i + i / 64) % 8, so section s cell c holds (c + s) % 8.
        WireBytes tail = new WireBytes();
        for (int i = 0; i < 1024; i++) {
            tail.i32((i + i / 64) % 8);
        }
        byte[] raw = concat(new WireBytes().i32(1 | (1 << 7)).bytes(), body.bytes(), tail.bytes());
        List<ChunkSectionCodec> sections = LegacyWireChunkCodec.readAll(raw, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.CELL_1024, snapshot(),
                LegacyWireChunkCodec.SectionFormat.VARINT_1_16);
        assertEquals(SECTIONS, sections.size());

        PalettedContainerCodec blocks0 = sections.get(0).blockStates();
        assertEquals(2, blocks0.paletteSize());
        for (int cell : new int[] {0, 1, 12, 13, 4095}) {
            assertEquals(cell % 2, blocks0.indexAt(cell), "palette index at cell " + cell);
        }
        assertEquals(3, sections.get(7).blockStates().paletteId(0));
        assertEquals(0, sections.get(1).blockStates().paletteId(0), "missing section is air");
        for (int cell = 0; cell < 64; cell++) {
            assertEquals((cell + 7) % 8, sections.get(7).biomes().paletteId(
                    sections.get(7).biomes().indexAt(cell)), "biome cell " + cell);
        }

        NbtCompound data = CanonicalChunkParser.toCanonicalLegacy(chunk(raw), 0, SECTIONS,
                LegacyWireChunkCodec.BiomeTail.CELL_1024,
                LegacyWireChunkCodec.SectionFormat.VARINT_1_16);
        assertEquals(SECTIONS, data.getList("sections").size());
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 0, 0, 0));
        assertEquals("minecraft:state_2", GoldenDumpFixture.blockStateName(data, 1, 0, 0));
        assertEquals("minecraft:state_3", GoldenDumpFixture.blockStateName(data, 0, 7 * 16, 0));
        assertEquals("minecraft:air", GoldenDumpFixture.blockStateName(data, 0, 16, 0));
    }

    @Test
    void malformedLegacyPayloadsAreRejected() throws Exception {
        byte[] good = fullMaskLegacyChunk();
        int sectionsEnd = good.length - 1024;

        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                Arrays.copyOf(good, sectionsEnd - 50), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "truncated section body");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                Arrays.copyOf(good, good.length - 500), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "truncated biome tail");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                concat(new WireBytes().i32(0x10000).bytes(), bodyOfOneSection(),
                        uniformBiomeTail(256, 0)), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "mask naming a section beyond the count");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                concat(new WireBytes().i32(1).bytes(),
                        wrongLongCountSection(), uniformBiomeTail(256, 0)), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "wrong long count");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                concat(new WireBytes().i32(1).bytes(), outOfRangePaletteSection(),
                        uniformBiomeTail(256, 0)), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "palette index out of range");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                concat(new WireBytes().i32(1).bytes(), bodyOfOneSection(), new byte[0]),
                SECTIONS, LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "missing biome tail");
        assertThrows(IllegalArgumentException.class, () -> LegacyWireChunkCodec.readAll(
                good, 17, LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshot()),
                "section count above the legacy maximum");
        assertThrows(CportFormatException.class, () -> LegacyWireChunkCodec.readAll(
                concat(new WireBytes().i32(0xFFFE).bytes(), bodyOfOneSection(),
                        uniformBiomeTail(256, 0)), SECTIONS,
                LegacyWireChunkCodec.BiomeTail.COLUMN_256, snapshotNoAir()),
                "snapshot without an air block state");
    }

    // ------------------------------------------------------------------ fixtures

    /** A valid 1.14.4-style full-chunk payload: mask 0xFFFF, 16 sections, 256-int tail. */
    private static byte[] fullMaskLegacyChunk() {
        WireBytes body = new WireBytes();
        int[] pattern = new int[4096];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = i % 3;
        }
        addLegacySection(body, 4096, 7, new int[] {1, 2, 3}, pattern);
        int[] direct = new int[4096];
        for (int i = 0; i < direct.length; i++) {
            direct[i] = (i % 2 == 0) ? 4 : 5;
        }
        addLegacySection(body, 4096, 12, null, direct);
        addLegacySection(body, 0, 4, new int[] {1}, new int[4096]);
        for (int s = 3; s < SECTIONS; s++) {
            addLegacySection(body, 0, 5, new int[] {2}, new int[4096]);
        }
        WireBytes tail = new WireBytes();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tail.i32((z * 5 + x * 3) % 8);
            }
        }
        return concat(new WireBytes().i32(0xFFFF).bytes(), body.bytes(), tail.bytes());
    }

    private static byte[] bodyOfOneSection() {
        WireBytes body = new WireBytes();
        addLegacySection(body, 0, 4, new int[] {1}, new int[4096]);
        return body.bytes();
    }

    private static byte[] wrongLongCountSection() {
        WireBytes body = new WireBytes();
        body.u16(0).u8(4).varInt(1).varInt(1).varInt(255).longs(new long[256]);
        return body.bytes();
    }

    private static byte[] outOfRangePaletteSection() {
        int[] indices = new int[4096];
        Arrays.fill(indices, 3);
        WireBytes body = new WireBytes();
        addLegacySection(body, 0, 4, new int[] {1, 2}, indices);
        return body.bytes();
    }

    private static byte[] uniformBiomeTail(int count, int id) {
        WireBytes tail = new WireBytes();
        for (int i = 0; i < count; i++) {
            tail.i32(id);
        }
        return tail.bytes();
    }

    /** Appends one legacy section: short count, bit byte, optional palette, straddling data. */
    private static void addLegacySection(WireBytes bytes, int blockCount, int wireBits,
                                         int[] palette, int[] indices) {
        bytes.u16(blockCount);
        bytes.u8(wireBits);
        int bits = wireBits <= 4 ? 4 : wireBits;
        if (wireBits <= 8) {
            bytes.varInt(palette.length);
            for (int id : palette) {
                bytes.varInt(id);
            }
        }
        long[] packed = packStraddling(indices, bits);
        bytes.varInt(packed.length);
        bytes.longs(packed);
    }

    /** Appends one 1.16.5 / 1.17.1 section: short count, bit byte, palette, non-straddling data. */
    private static void addModernSection(WireBytes bytes, int blockCount, int wireBits,
                                         int[] palette, int[] indices) {
        bytes.u16(blockCount);
        bytes.u8(wireBits);
        bytes.varInt(palette.length);
        for (int id : palette) {
            bytes.varInt(id);
        }
        long[] packed = packNonStraddling(indices, wireBits);
        bytes.varInt(packed.length);
        bytes.longs(packed);
    }

    /** Packs indices so that every cell stays inside a single long (the 1.16+ rule). */
    private static long[] packNonStraddling(int[] indices, int bits) {
        int perLong = 64 / bits;
        long[] data = new long[(indices.length + perLong - 1) / perLong];
        long mask = (1L << bits) - 1L;
        for (int i = 0; i < indices.length; i++) {
            data[i / perLong] |= (((long) indices[i]) & mask) << ((i % perLong) * bits);
        }
        return data;
    }

    /** Packs indices as one contiguous bit stream that may straddle long boundaries. */
    private static long[] packStraddling(int[] indices, int bits) {
        long[] data = new long[(indices.length * bits + 63) >>> 6];
        long mask = (1L << bits) - 1L;
        for (int i = 0; i < indices.length; i++) {
            long bit = (long) i * (long) bits;
            int longIndex = (int) (bit >>> 6);
            int offset = (int) (bit & 63L);
            long value = ((long) indices[i]) & mask;
            data[longIndex] |= value << offset;
            if (offset + bits > 64) {
                data[longIndex + 1] |= value >>> (64 - offset);
            }
        }
        return data;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    private static CapturedChunk chunk(byte[] raw) {
        ChunkBaseline baseline = new ChunkBaseline(0, 0, 1L, raw, new NbtCompound(),
                Collections.<NbtCompound>emptyList(), snapshot(), 1L);
        return new CapturedChunk(baseline);
    }

    private static RegistrySnapshot snapshot() {
        String[] names = new String[64];
        names[0] = "minecraft:air";
        for (int i = 1; i < names.length; i++) {
            names[i] = "minecraft:state_" + i;
        }
        return RegistrySnapshot.of(names, new NbtCompound[names.length], biomeNames());
    }

    private static RegistrySnapshot snapshotNoAir() {
        String[] names = new String[64];
        for (int i = 0; i < names.length; i++) {
            names[i] = "minecraft:state_" + i;
        }
        return RegistrySnapshot.of(names, new NbtCompound[names.length], biomeNames());
    }

    private static String[] biomeNames() {
        String[] biomes = new String[8];
        for (int i = 0; i < biomes.length; i++) {
            biomes[i] = "minecraft:biome_" + i;
        }
        return biomes;
    }
}