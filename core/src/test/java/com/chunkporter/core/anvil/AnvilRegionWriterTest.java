package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtString;

/** Tests the Anvil region write-back: write, read-back, merge and atomicity. */
class AnvilRegionWriterTest {

    @TempDir
    Path dir;

    private static NbtCompound chunk(int x, int z, String marker) {
        NbtCompound root = new NbtCompound();
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(x));
        level.put("zPos", new NbtInt(z));
        level.put("Marker", new NbtString(marker));
        root.put("Level", level);
        return root;
    }

    @Test
    void writeAndReadBackAcrossRegionBounds() throws Exception {
        AnvilRegionWriter.writeChunk(dir, 5, 7, chunk(5, 7, "a"));
        AnvilRegionWriter.writeChunk(dir, -1, -1, chunk(-1, -1, "b")); // r.-1.-1
        AnvilRegionWriter.writeChunk(dir, 33, 7, chunk(33, 7, "c"));   // r.1.0

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals("a", reader.readChunk(5, 7).getCompound("Level").getString("Marker"));
            assertEquals("b", reader.readChunk(-1, -1).getCompound("Level").getString("Marker"));
            assertEquals("c", reader.readChunk(33, 7).getCompound("Level").getString("Marker"));
            assertNull(reader.readChunk(6, 7));
        }
        assertTrue(Files.exists(dir.resolve("r.0.0.mca")));
        assertTrue(Files.exists(dir.resolve("r.-1.-1.mca")));
    }

    @Test
    void overwriteReplacesSlotAndKeepsNeighbours() throws Exception {
        AnvilRegionWriter.writeChunk(dir, 0, 0, chunk(0, 0, "old"));
        AnvilRegionWriter.writeChunk(dir, 1, 0, chunk(1, 0, "neighbour"));

        AnvilRegionWriter.writeChunk(dir, 0, 0, chunk(0, 0, "new"));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals("new", reader.readChunk(0, 0).getCompound("Level").getString("Marker"));
            assertEquals("neighbour",
                    reader.readChunk(1, 0).getCompound("Level").getString("Marker"));
        }
    }

    @Test
    void batchWritePreservesUntouchedTimestamps() throws Exception {
        AnvilRegionWriter.writeChunk(dir, 0, 0, chunk(0, 0, "old"));
        long[] oldStamps = readTimestamps(dir.resolve("r.0.0.mca"));
        assertTrue(oldStamps[0] > 0);

        Map<Integer, NbtCompound> batch = new HashMap<Integer, NbtCompound>();
        batch.put(Integer.valueOf(AnvilRegionWriter.localIndex(1, 0)), chunk(1, 0, "new"));
        Map<Integer, Long> stamps = new HashMap<Integer, Long>();
        stamps.put(Integer.valueOf(AnvilRegionWriter.localIndex(1, 0)), Long.valueOf(777L));
        AnvilRegionWriter.writeChunks(dir, 0, 0, batch, stamps);

        long[] now = readTimestamps(dir.resolve("r.0.0.mca"));
        assertEquals(oldStamps[0], now[0]);
        assertEquals(777L, now[AnvilRegionWriter.localIndex(1, 0)]);
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals("old", reader.readChunk(0, 0).getCompound("Level").getString("Marker"));
            assertEquals("new", reader.readChunk(1, 0).getCompound("Level").getString("Marker"));
        }
    }

    private static long[] readTimestamps(Path file) throws Exception {
        java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file.toFile(), "r");
        try {
            raf.seek(1024 * 4L); // timestamps table follows the 1024-entry location table
            long[] out = new long[1024];
            for (int i = 0; i < 1024; i++) {
                out[i] = raf.readInt() & 0xFFFFFFFFL;
            }
            return out;
        } finally {
            raf.close();
        }
    }

    @Test
    void emptyRegionFileIsStillWritable() throws Exception {
        // a brand-new world may leave a 0-byte region file behind
        Files.createDirectories(dir);
        Files.createFile(dir.resolve("r.0.0.mca"));
        AnvilRegionWriter.writeChunk(dir, 0, 0, chunk(0, 0, "fresh"));
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals("fresh", reader.readChunk(0, 0).getCompound("Level").getString("Marker"));
        }
    }

    @Test
    void outOfRangeBatchIndexIsRejected() {
        Map<Integer, NbtCompound> batch = new HashMap<Integer, NbtCompound>();
        batch.put(Integer.valueOf(4096), chunk(0, 0, "bad"));
        assertThrows(IllegalArgumentException.class,
                () -> AnvilRegionWriter.writeChunks(dir, 0, 0, batch, new HashMap<Integer, Long>()));
    }

    @Test
    void writtenFileSatisfiesSectorLayout() throws Exception {
        AnvilRegionWriter.writeChunk(dir, 0, 0, chunk(0, 0, "a"));
        Path file = dir.resolve("r.0.0.mca");
        long size = Files.size(file);
        assertEquals(0, size % AnvilRegionWriter.SECTOR_BYTES);
        assertTrue(size >= AnvilRegionWriter.SECTOR_BYTES * 2);
        java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file.toFile(), "r");
        try {
            int location = raf.readInt();
            assertEquals(2, (location >>> 8) & 0xFFFFFF); // first payload after the header
            assertEquals(1, location & 0xFF);            // payload fits one sector
        } finally {
            raf.close();
        }
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals("a", reader.readChunk(0, 0).getCompound("Level").getString("Marker"));
        }
    }
}
