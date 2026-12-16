package com.chunkporter.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Envelope v1 roundtrip plus every refusal mode: unsupported version, truncated
 * file, garbage file, and envelope/baseline coordinate mismatch.
 */
class CacheEntryCodecTest {

    private static final CaptureSource SOURCE =
            new CaptureSource("127.0.0.1:25565", "minecraft:overworld");

    @TempDir
    Path dir;

    @Test
    void envelopeRoundTripsWithSnapshotAndOrderedDeltas() throws Exception {
        CapturedChunk original = new CapturedChunk(CacheTestFixtures.baseline(3, -7, 7L));
        original.appendDelta(CacheTestFixtures.delta(10L));
        original.appendDelta(CacheTestFixtures.delta(11L));
        Path file = dir.resolve("3_-7.nbt.gz");
        CacheEntryCodec.write(file, SOURCE, original, 4711L);

        CacheEntryCodec.Entry decoded = CacheEntryCodec.read(file);

        assertEquals(SOURCE, decoded.source());
        assertEquals(4711L, decoded.savedAtMillis());
        assertEquals(3, decoded.chunk().baseline().x());
        assertEquals(-7, decoded.chunk().baseline().z());
        assertEquals(7L, decoded.chunk().baseline().generation());
        assertEquals(123456789L, decoded.chunk().baseline().receivedAtMillis());
        assertArrayEquals(original.baseline().rawSectionBytes(),
                decoded.chunk().baseline().rawSectionBytes());
        assertEquals(original.baseline().snapshot(), decoded.chunk().baseline().snapshot());
        assertEquals(2, decoded.chunk().deltaCount());
        assertEquals(10L, decoded.chunk().deltas().get(0).sequence());
        assertEquals(11L, decoded.chunk().deltas().get(1).sequence());
    }

    @Test
    void baselineOnlyEntryRoundTripsWithEmptyDeltaList() throws Exception {
        CapturedChunk original = new CapturedChunk(CacheTestFixtures.baseline(0, 0, 1L));
        Path file = dir.resolve("0_0.nbt.gz");
        CacheEntryCodec.write(file, SOURCE, original, 1L);

        assertEquals(0, CacheEntryCodec.read(file).chunk().deltaCount());
    }

    @Test
    void unsupportedEnvelopeVersionIsRefused() throws Exception {
        Path file = dir.resolve("future.nbt.gz");
        writeHandBuiltEnvelope(file, 99);

        CportFormatException e = assertThrows(CportFormatException.class,
                () -> CacheEntryCodec.read(file));
        assertTrue(e.getMessage().contains("envelope version"),
                "message should name the version: " + e.getMessage());
    }

    @Test
    void envelopeCoordinatesMustMatchTheBaseline() throws Exception {
        Path file = dir.resolve("mismatched.nbt.gz");
        NbtCompound envelope = validEnvelope(1);
        // Envelope says X=999, the baseline really is x=3: refuse the file.
        envelope.put("X", new NbtInt(999));
        try (OutputStream raw = Files.newOutputStream(file);
             GZIPOutputStream gzip = new GZIPOutputStream(raw)) {
            NbtWriter.writeRoot(gzip, "ChunkPorterCacheEntry", envelope);
        }

        assertThrows(CportFormatException.class, () -> CacheEntryCodec.read(file));
    }

    @Test
    void truncatedEntryIsRefused() throws Exception {
        CapturedChunk original = new CapturedChunk(CacheTestFixtures.baseline(3, -7, 1L));
        Path file = dir.resolve("truncated.nbt.gz");
        CacheEntryCodec.write(file, SOURCE, original, 1L);
        byte[] full = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(full, full.length * 2 / 3));

        assertThrows(CportFormatException.class, () -> CacheEntryCodec.read(file));
    }

    @Test
    void garbageFileIsRefusedAsIOException() throws Exception {
        Path file = dir.resolve("garbage.nbt.gz");
        Files.write(file, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13});

        assertThrows(IOException.class, () -> CacheEntryCodec.read(file));
    }

    // ------------------------------------------------------------ hand-built NBT

    private static void writeHandBuiltEnvelope(Path file, int version) throws Exception {
        NbtCompound envelope = validEnvelope(version);
        try (OutputStream raw = Files.newOutputStream(file);
             GZIPOutputStream gzip = new GZIPOutputStream(raw)) {
            NbtWriter.writeRoot(gzip, "ChunkPorterCacheEntry", envelope);
        }
    }

    /** A structurally valid v1 envelope (or the given version) around a real baseline. */
    private static NbtCompound validEnvelope(int version) {
        CapturedChunk chunk = new CapturedChunk(CacheTestFixtures.baseline(3, -7, 7L));
        NbtCompound envelope = new NbtCompound();
        envelope.put("EnvelopeVersion", new NbtInt(version));
        envelope.put("SourceId", new NbtString(SOURCE.sourceId()));
        envelope.put("Dim", new NbtString(SOURCE.dimensionId()));
        envelope.put("X", new NbtInt(chunk.baseline().x()));
        envelope.put("Z", new NbtInt(chunk.baseline().z()));
        envelope.put("SavedAtMillis", new NbtLong(1L));
        envelope.put("Generation", new NbtLong(chunk.baseline().generation()));
        envelope.put("Baseline", chunk.baseline().toNbt());
        envelope.put("Deltas", new NbtList());
        return envelope;
    }
}
