package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;

/**
 * Unit coverage for the 1.20.1 paletted-container codec: the single-valued wire form,
 * the indirect palette, packed-index order (LSB first, no long spanning), pass-through
 * of untouched data, direct-palette conversion, and malformed payload rejection.
 */
class PalettedContainerCodecTest {

    @Test
    void singleValuedContainerReadsValueAndZeroLengthArray() throws Exception {
        byte[] raw = new WireBytes().u8(0).varInt(42).varInt(0).bytes();
        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(new WireReader(raw));

        assertEquals(PalettedContainerCodec.BLOCK_ENTRIES, container.entryCount());
        assertEquals(1, container.paletteSize());
        assertEquals(42, container.paletteId(0));
        assertTrue(container.isSingleValued());
        for (int cell = 0; cell < PalettedContainerCodec.BLOCK_ENTRIES; cell++) {
            assertEquals(0, container.indexAt(cell));
        }
        assertNull(container.canonicalData(), "single-valued palettes omit the data array");
    }

    @Test
    void multiValuedContainerReadsPaletteAndPacking() throws Exception {
        long[] data = new long[256];
        data[0] = 1L;                 // cell 0 -> palette 1
        data[0] |= 1L << 60;          // cell 15 -> palette 1 (last nibble of long 0)
        data[1] = 1L;                 // cell 16 -> palette 1 (first nibble of long 1)
        WireBytes bytes = new WireBytes()
                .u8(4)                // bits per entry
                .varInt(2)            // palette length
                .varInt(3).varInt(7)  // registry ids
                .varInt(data.length)
                .longs(data);
        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(
                new WireReader(bytes.bytes()));

        assertEquals(2, container.paletteSize());
        assertEquals(3, container.paletteId(0));
        assertEquals(7, container.paletteId(1));
        assertEquals(1, container.indexAt(0));
        assertEquals(0, container.indexAt(1));
        assertEquals(1, container.indexAt(15));
        assertEquals(1, container.indexAt(16));
        assertEquals(4, container.canonicalBits());
        // Untouched container: the original packed longs are passed through verbatim.
        assertArrayEquals(data, container.canonicalData());
        assertFalse(container.isDirty());
    }

    @Test
    void packAndUnpackRoundTripAtFiveBits() throws Exception {
        int entries = PalettedContainerCodec.BLOCK_ENTRIES;
        int paletteSize = 21;
        int[] indices = new int[entries];
        for (int i = 0; i < entries; i++) {
            indices[i] = i % paletteSize;
        }
        long[] packed = PalettedContainerCodec.pack(indices, 5, entries);

        WireBytes bytes = new WireBytes().u8(5).varInt(paletteSize);
        for (int i = 0; i < paletteSize; i++) {
            bytes.varInt(100 + i);
        }
        bytes.varInt(packed.length).longs(packed);

        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(
                new WireReader(bytes.bytes()));
        for (int i = 0; i < entries; i++) {
            assertEquals(indices[i], container.indexAt(i), "cell " + i);
        }
        assertEquals(5, container.canonicalBits());
        assertArrayEquals(packed, container.canonicalData());
    }

    @Test
    void directBiomePaletteIsConvertedToCanonicalPalette() throws Exception {
        // Biome direct palette: bits 6, no palette on the wire, registry ids as values.
        int entries = PalettedContainerCodec.BIOME_ENTRIES;
        int[] ids = new int[entries];
        for (int i = 0; i < entries; i++) {
            ids[i] = i == 0 ? 9 : 5;
        }
        long[] packed = PalettedContainerCodec.pack(ids, 6, entries);
        WireBytes bytes = new WireBytes().u8(6).varInt(packed.length).longs(packed);

        PalettedContainerCodec container = PalettedContainerCodec.readBiomes(
                new WireReader(bytes.bytes()));

        assertEquals(2, container.paletteSize());
        assertEquals(9, container.paletteId(0));
        assertEquals(5, container.paletteId(1));
        assertEquals(0, container.indexAt(0));
        assertEquals(1, container.indexAt(1));
        assertTrue(container.isDirty(), "direct palettes are re-packed into canonical form");

        long[] canonical = container.canonicalData();
        // Canonical biome width for a 2-entry palette is 1 bit: 64 cells, one long.
        assertEquals(1, canonical.length);
        assertEquals(0L, canonical[0] & 1L);
        for (int cell = 1; cell < entries; cell++) {
            assertEquals(1L, (canonical[0] >>> cell) & 1L, "cell " + cell);
        }
    }

    @Test
    void newPaletteEntryGrowsAndRePacks() throws Exception {
        WireBytes bytes = new WireBytes()
                .u8(4).varInt(2).varInt(0).varInt(1)
                .varInt(256).longs(new long[256]);
        PalettedContainerCodec container = PalettedContainerCodec.readBlocks(
                new WireReader(bytes.bytes()));

        assertEquals(2, container.paletteSize());
        int newIndex = container.addPaletteId(99);
        assertEquals(2, newIndex);
        container.setIndex(0, newIndex);

        assertEquals(3, container.paletteSize());
        assertTrue(container.isDirty());
        long[] packed = container.canonicalData();
        assertEquals(256, packed.length);
        assertEquals(2L, packed[0] & 0xFL);
    }

    @Test
    void paletteIndexOutOfRangeIsRejected() {
        long[] data = new long[256];
        data[0] = 2L; // palette index 2, but the palette has one entry
        WireBytes bytes = new WireBytes()
                .u8(4).varInt(1).varInt(0)
                .varInt(data.length).longs(data);
        CportFormatException error = assertThrows(CportFormatException.class,
                () -> PalettedContainerCodec.readBlocks(new WireReader(bytes.bytes())));
        assertTrue(error.getMessage().contains("palette index 2"));
    }

    @Test
    void zeroLengthIndirectPaletteIsRejected() {
        WireBytes bytes = new WireBytes().u8(4).varInt(0);
        CportFormatException error = assertThrows(CportFormatException.class,
                () -> PalettedContainerCodec.readBlocks(new WireReader(bytes.bytes())));
        assertTrue(error.getMessage().contains("palette length"));
    }

    @Test
    void wrongLongCountIsRejected() {
        WireBytes bytes = new WireBytes()
                .u8(4).varInt(2).varInt(0).varInt(1)
                .varInt(17).longs(new long[17]);
        CportFormatException error = assertThrows(CportFormatException.class,
                () -> PalettedContainerCodec.readBlocks(new WireReader(bytes.bytes())));
        assertTrue(error.getMessage().contains("does not match"));
    }

    @Test
    void singleValuedNonZeroDataLengthIsRejected() {
        byte[] raw = new WireBytes().u8(0).varInt(1).varInt(5).bytes();
        CportFormatException error = assertThrows(CportFormatException.class,
                () -> PalettedContainerCodec.readBlocks(new WireReader(raw)));
        assertTrue(error.getMessage().contains("zero data array length"));
    }
}
