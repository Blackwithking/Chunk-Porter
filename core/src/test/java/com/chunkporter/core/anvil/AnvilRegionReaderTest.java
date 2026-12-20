package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;

class AnvilRegionReaderTest {

    private static final int GZIP = 1;
    private static final int ZLIB = 2;
    private static final int NONE = 3;

    @Test
    void readsZlibChunk(@TempDir Path dir) throws Exception {
        NbtCompound root = entityChunk("minecraft:pig");
        writeRegion(dir, 0, 0, recordIndex(3, 4), record(root, ZLIB));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals(root, reader.readChunk(3, 4));
        }
    }

    @Test
    void readsGzipChunk(@TempDir Path dir) throws Exception {
        NbtCompound root = entityChunk("minecraft:cow");
        writeRegion(dir, -1, 1, recordIndex(-1, 40), record(root, GZIP));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals(root, reader.readChunk(-1, 40));
        }
    }

    @Test
    void readsUncompressedChunk(@TempDir Path dir) throws Exception {
        NbtCompound root = entityChunk("minecraft:armor_stand");
        writeRegion(dir, 0, 0, recordIndex(0, 0), record(root, NONE));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals(root, reader.readChunk(0, 0));
        }
    }

    @Test
    void negativeChunkCoordinatesResolveToNegativeRegionFile(@TempDir Path dir) throws Exception {
        NbtCompound root = entityChunk("minecraft:zombie");
        // chunk -1,-1 lives in region -1,-1 at local slot 31,31.
        writeRegion(dir, -1, -1, recordIndex(-1, -1), record(root, ZLIB));

        assertTrue(Files.isRegularFile(dir.resolve("r.-1.-1.mca")));
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals(root, reader.readChunk(-1, -1));
        }
    }

    @Test
    void absentFileAndEmptySlotReturnNull(@TempDir Path dir) throws Exception {
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertNull(reader.readChunk(0, 0), "no region file yet");
        }

        writeRegion(dir, 0, 0, new LinkedHashMap<Integer, byte[]>());
        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertNull(reader.readChunk(0, 0), "header-only region file");
        }
    }

    @Test
    void zeroByteRegionFileIsTreatedAsEmpty(@TempDir Path dir) throws Exception {
        // A fresh server world's entities folder: the file exists but holds no
        // bytes until the first entity is written.
        Path file = dir.resolve("r.0.0.mca");
        Files.createDirectories(dir);
        Files.createFile(file);
        assertEquals(0L, Files.size(file));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertNull(reader.readChunk(0, 0), "0-byte entities region file");
            assertNull(reader.readChunk(31, 31), "any slot of the empty file");
        }
    }

    @Test
    void bogusSectorOffsetIsRejected(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("r.0.0.mca");
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength(8192);
            raf.seek(0);
            // chunk 0,0 claims sector 4000, which lies beyond the file's 2 header sectors
            raf.writeInt((4000 << 8) | 1);
        }

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            CportFormatException failure = assertThrows(CportFormatException.class,
                    () -> reader.readChunk(0, 0));
            assertTrue(failure.getMessage().contains("points outside the file"),
                    failure.getMessage());
        }
    }

    @Test
    void followsOversizedChunkStoredInExternalMcc(@TempDir Path dir) throws Exception {
        NbtCompound root = entityChunk("minecraft:ghast");
        // The in-region stub carries only the compression byte with the 0x80 flag.
        writeRegion(dir, 0, 0, recordIndex(5, 6), new byte[] {(byte) 0x82});
        Files.write(dir.resolve("c.5.6.mcc"), zlib(nbtBytes(root)));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            assertEquals(root, reader.readChunk(5, 6));
        }
    }

    @Test
    void unsupportedCompressionIdIsRejected(@TempDir Path dir) throws Exception {
        writeRegion(dir, 0, 0, recordIndex(0, 0), record(entityChunk("minecraft:pig"), 127));

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            CportFormatException failure = assertThrows(CportFormatException.class,
                    () -> reader.readChunk(0, 0));
            assertTrue(failure.getMessage().contains("compression id 127"),
                    failure.getMessage());
        }
    }

    @Test
    void truncatedPayloadIsRejected(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("r.0.0.mca");
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength(8192);
            raf.seek(0);
            raf.writeInt((2 << 8) | 1); // chunk 0,0 -> sector 2, one sector
            raf.seek(2L * 4096L);
            raf.writeInt(5000); // claims far more than the file holds
            raf.writeByte(ZLIB);
        }

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            CportFormatException failure = assertThrows(CportFormatException.class,
                    () -> reader.readChunk(0, 0));
            assertTrue(failure.getMessage().contains("truncated"), failure.getMessage());
        }
    }

    @Test
    void truncatedHeaderIsRejected(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("r.0.0.mca");
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength(100);
        }

        try (AnvilRegionReader reader = new AnvilRegionReader(dir)) {
            CportFormatException failure = assertThrows(CportFormatException.class,
                    () -> reader.readChunk(0, 0));
            assertTrue(failure.getMessage().contains("truncated"), failure.getMessage());
        }
    }

    @Test
    void closeIsIdempotent(@TempDir Path dir) throws Exception {
        AnvilRegionReader reader = new AnvilRegionReader(dir);
        reader.close();
        reader.close();
    }

    // ------------------------------------------------------------------ fixtures

    private static NbtCompound entityChunk(String type) {
        NbtList entities = new NbtList();
        entities.add(new NbtCompound()
                .put("id", new NbtString(type))
                .put("Pos", new NbtList()));
        return new NbtCompound()
                .put("DataVersion", new com.chunkporter.core.nbt.NbtInt(3465))
                .put("Position", new com.chunkporter.core.nbt.NbtLong(0L))
                .put("Entities", entities);
    }

    private static int recordIndex(int chunkX, int chunkZ) {
        return (chunkX & 31) + (chunkZ & 31) * 32;
    }

    /** A region record: the compression byte followed by the compressed payload. */
    private static byte[] record(NbtCompound root, int compression) throws Exception {
        byte[] raw = nbtBytes(root);
        byte[] body = compression == ZLIB ? zlib(raw) : compression == GZIP ? gzip(raw) : raw;
        byte[] record = new byte[body.length + 1];
        record[0] = (byte) compression;
        System.arraycopy(body, 0, record, 1, body.length);
        return record;
    }

    private static byte[] nbtBytes(NbtCompound root) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NbtWriter.writeRoot(buffer, "", root);
        return buffer.toByteArray();
    }

    private static byte[] zlib(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater =
                     new DeflaterOutputStream(out, new Deflater(Deflater.DEFAULT_COMPRESSION))) {
            deflater.write(raw);
        }
        return out.toByteArray();
    }

    private static byte[] gzip(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw);
        }
        return out.toByteArray();
    }

    private static void writeRegion(Path dir, int regionX, int regionZ,
                                    int localIndex, byte[] record) throws IOException {
        Map<Integer, byte[]> entries = new LinkedHashMap<Integer, byte[]>();
        entries.put(localIndex, record);
        writeRegion(dir, regionX, regionZ, entries);
    }

    private static void writeRegion(Path dir, int regionX, int regionZ,
                                    Map<Integer, byte[]> entries) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("r." + regionX + "." + regionZ + ".mca");
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.setLength(8192);
            int nextSector = 2;
            for (Map.Entry<Integer, byte[]> entry : entries.entrySet()) {
                byte[] record = entry.getValue();
                assertNotNull(record);
                int payloadLength = record.length;
                int sectors = (4 + payloadLength + 4095) / 4096;
                raf.seek(entry.getKey() * 4L);
                raf.writeInt((nextSector << 8) | sectors);
                raf.seek(nextSector * 4096L);
                raf.writeInt(payloadLength);
                raf.write(record);
                nextSector += sectors;
            }
        }
    }
}
