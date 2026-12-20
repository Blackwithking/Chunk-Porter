package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;

/**
 * 26.3 paletted-container wire format: the packed data array is fixed-size (no
 * VarInt long count) and a single-valued container has no trailing data array.
 */
class ModernSectionWireTest {

    @Test
    void singleValuedContainerHasNoTrailingDataArray() throws Exception {
        byte[] raw = new WireBytes().u8(0).varInt(42).bytes();
        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(
                new WireReader(raw), PalettedContainerCodec.DataArrayFormat.FIXED_SIZE);
        assertEquals(1, container.paletteSize());
        assertEquals(42, container.paletteId(0));
        assertTrue(container.isSingleValued());

        // The legacy format expects a zero VarInt after the value; 26.3 omits it.
        assertThrows(CportFormatException.class, () -> PalettedContainerCodec.readBlocks(
                new WireReader(raw), PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH));
    }

    @Test
    void indirectContainerReadsFixedSizeLongsWithoutLengthPrefix() throws Exception {
        long[] data = new long[256];
        data[0] = 1L | (2L << 4);
        data[255] = 2L << 60;
        WireBytes bytes = new WireBytes()
                .u8(4)
                .varInt(3)
                .varInt(10).varInt(11).varInt(12)
                .longs(data);

        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(
                new WireReader(bytes.bytes()), PalettedContainerCodec.DataArrayFormat.FIXED_SIZE);

        assertEquals(3, container.paletteSize());
        assertEquals(11, container.paletteId(1));
        assertEquals(1, container.indexAt(0));
        assertEquals(2, container.indexAt(1));
        assertEquals(2, container.indexAt(4095));
        assertArrayEquals(data, container.canonicalData());
    }

    @Test
    void directContainerReadsFixedSizeLongsWithoutPaletteOrLength() throws Exception {
        int entries = PalettedContainerCodec.BIOME_ENTRIES;
        int[] ids = new int[entries];
        for (int i = 0; i < entries; i++) {
            ids[i] = i % 2 == 0 ? 9 : 5;
        }
        long[] packed = PalettedContainerCodec.pack(ids, 6, entries);
        WireBytes bytes = new WireBytes().u8(6).longs(packed);

        PalettedContainerCodec container = PalettedContainerCodec.readBiomes(
                new WireReader(bytes.bytes()), PalettedContainerCodec.DataArrayFormat.FIXED_SIZE);

        assertEquals(2, container.paletteSize());
        assertEquals(9, container.paletteId(0));
        assertEquals(5, container.paletteId(1));
        assertEquals(0, container.indexAt(0));
        assertEquals(1, container.indexAt(1));
        assertTrue(container.isDirty(), "direct palettes are re-packed into canonical form");
    }

    @Test
    void chunkSectionListUsesFixedSizeContainers() throws Exception {
        long[] blocks = new long[256];
        blocks[0] = 1L;
        long[] biomes = new long[1];
        biomes[0] = 1L;
        WireBytes bytes = new WireBytes()
                .u16(1)                       // non-empty block count
                .u8(4).varInt(2).varInt(1).varInt(2).longs(blocks)
                .u8(1).varInt(2).varInt(3).varInt(4).longs(biomes)
                .u16(0)
                .u8(0).varInt(7)
                .u8(0).varInt(8);

        java.util.List<ChunkSectionCodec> sections = ChunkSectionCodec.readAll(bytes.bytes(), 2,
                PalettedContainerCodec.DataArrayFormat.FIXED_SIZE);

        assertEquals(2, sections.size());
        assertEquals(1, sections.get(0).nonEmptyBlockCount());
        assertEquals(2, sections.get(0).blockStates().paletteSize());
        assertEquals(2, sections.get(0).biomes().paletteSize());
        assertEquals(7, sections.get(1).blockStates().paletteId(0));
        assertEquals(8, sections.get(1).biomes().paletteId(0));
    }
}
