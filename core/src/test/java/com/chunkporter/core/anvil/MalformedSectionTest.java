package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;

/**
 * Failure-path coverage: every malformed section payload must surface as the checked
 * {@link CportFormatException} naming the violation, and a partial chunk must never be
 * returned. The messages are printed so the QA evidence file can quote them verbatim.
 */
class MalformedSectionTest {

    @Test
    void truncatedBytesAreRejected() {
        record("truncated section header", () ->
                ChunkSectionCodec.readAll(new byte[] {0x00}, 1));
    }

    @Test
    void truncatedPaletteIsRejected() {
        byte[] raw = new WireBytes().u16(0).u8(4).varInt(2).varInt(0).bytes();
        record("truncated palette", () -> ChunkSectionCodec.readAll(raw, 1));
    }

    @Test
    void blockCountAbove4096IsToleratedLikeVanilla() throws Exception {
        byte[] raw = new WireBytes()
                .u16(4448)
                .u8(0).varInt(0).varInt(0)
                .u8(0).varInt(0).varInt(0)
                .bytes();
        List<ChunkSectionCodec> sections = ChunkSectionCodec.readAll(raw, 1);
        assertEquals(1, sections.size());
        assertEquals(4448, sections.get(0).nonEmptyBlockCount());
    }

    @Test
    void paletteIndexOutOfRangeIsRejected() {
        long[] data = new long[256];
        data[0] = 2L; // palette index 2 but the palette holds only entry 0
        byte[] raw = new WireBytes()
                .u16(0)
                .u8(4).varInt(1).varInt(0).varInt(data.length).longs(data)
                .u8(0).varInt(0).varInt(0)
                .bytes();
        record("palette index out of range", () -> ChunkSectionCodec.readAll(raw, 1));
    }

    @Test
    void trailingBytesAfterAllSectionsAreIgnored() throws Exception {
        byte[] trailer = new byte[23 * 8];
        for (int i = 0; i < 23; i++) {
            System.arraycopy(emptySection(), 0, trailer, i * 8, 8);
        }
        trailer[6] = 0x5D;
        List<ChunkSectionCodec> sections =
                ChunkSectionCodec.readAll(concat(emptySection(), trailer), 1);
        assertEquals(1, sections.size());
        assertEquals(1, sections.get(0).blockStates().paletteSize());
    }

    @Test
    void trailingZeroBufferPaddingIsTolerated() throws Exception {
        byte[] raw = concat(emptySection(), new byte[23]);
        List<ChunkSectionCodec> sections = ChunkSectionCodec.readAll(raw, 1);
        assertEquals(1, sections.size());
    }

    @Test
    void publicEntryPointRejectsMalformedBaseline() {
        ChunkBaseline baseline = new ChunkBaseline(0, 0, 0L, new byte[] {0x00},
                new NbtCompound(), Collections.<NbtCompound>emptyList(), snapshot(), 1L);
        record("CanonicalChunkParser truncated baseline",
                () -> CanonicalChunkParser.toCanonical(new CapturedChunk(baseline)));
    }

    private static void record(String name, Executable action) {
        CportFormatException error = assertThrows(CportFormatException.class, action);
        assertTrue(error.getMessage() != null && !error.getMessage().isEmpty());
        System.out.println("MALFORMED " + name + ": " + error.getMessage());
    }

    private static byte[] emptySection() {
        return new WireBytes()
                .u16(0)                 // non-empty block count
                .u8(0).varInt(0).varInt(0)   // single-valued block palette
                .u8(0).varInt(0).varInt(0)   // single-valued biome palette
                .bytes();
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] out = new byte[first.length + second.length];
        System.arraycopy(first, 0, out, 0, first.length);
        System.arraycopy(second, 0, out, first.length, second.length);
        return out;
    }

    private static RegistrySnapshot snapshot() {
        String[] names = {"minecraft:air", "minecraft:stone"};
        String[] biomes = {"minecraft:plains"};
        return RegistrySnapshot.of(names, new NbtCompound[names.length], biomes);
    }
}
