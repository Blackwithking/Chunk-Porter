package com.chunkporter.core.cache;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Envelope version 1 around one {@link CapturedChunk}: gzip NBT with
 * {@code {EnvelopeVersion:int, SourceId, Dim, X, Z, SavedAtMillis, Generation,
 * Baseline, Deltas}}. The baseline is stored with its full registry snapshot, so an
 * entry recorded in one session can be decoded in another session (or after a
 * datapack reload changed the id mapping).
 */
public final class CacheEntryCodec {

    /** Bumped when the envelope layout changes; readers refuse other versions. */
    public static final int ENVELOPE_VERSION = 1;

    private static final String ROOT_NAME = "ChunkPorterCacheEntry";

    private CacheEntryCodec() {
    }

    /** One decoded cache file: the source it belongs to, the chunk, and the save time. */
    public static final class Entry {

        private final CaptureSource source;
        private final CapturedChunk chunk;
        private final long savedAtMillis;

        Entry(CaptureSource source, CapturedChunk chunk, long savedAtMillis) {
            this.source = source;
            this.chunk = chunk;
            this.savedAtMillis = savedAtMillis;
        }

        public CaptureSource source() {
            return source;
        }

        public CapturedChunk chunk() {
            return chunk;
        }

        public long savedAtMillis() {
            return savedAtMillis;
        }
    }

    /**
     * Writes the chunk document (gzip NBT) to {@code file}. The caller owns the
     * atomic temp-and-move dance; this only produces the bytes.
     */
    public static void write(Path file, CaptureSource source, CapturedChunk chunk,
                             long savedAtMillis) throws IOException, CportFormatException {
        try (OutputStream raw = Files.newOutputStream(file,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
             GZIPOutputStream gzip = new GZIPOutputStream(raw, 8192)) {
            NbtWriter.writeRoot(gzip, ROOT_NAME, envelope(source, chunk, savedAtMillis));
        }
    }

    /**
     * Reads one entry written by {@link #write}.
     *
     * @throws CportFormatException when the file is truncated, not gzip NBT, has an
     *         unsupported envelope version, or inconsistent contents
     * @throws IOException on genuine filesystem failures
     */
    public static Entry read(Path file) throws CportFormatException, IOException {
        try (InputStream raw = Files.newInputStream(file);
             GZIPInputStream gzip = new GZIPInputStream(raw, 8192)) {
            return decode(NbtReader.readRoot(gzip).compound());
        }
    }

    private static NbtCompound envelope(CaptureSource source, CapturedChunk chunk,
                                        long savedAtMillis) {
        NbtCompound root = new NbtCompound();
        root.put("EnvelopeVersion", new NbtInt(ENVELOPE_VERSION));
        root.put("SourceId", new NbtString(source.sourceId()));
        root.put("Dim", new NbtString(source.dimensionId()));
        root.put("X", new NbtInt(chunk.baseline().x()));
        root.put("Z", new NbtInt(chunk.baseline().z()));
        root.put("SavedAtMillis", new NbtLong(savedAtMillis));
        root.put("Generation", new NbtLong(chunk.baseline().generation()));
        root.put("Baseline", chunk.baseline().toNbt());
        NbtList deltas = new NbtList();
        for (ChunkDelta delta : chunk.deltas()) {
            deltas.add(delta.toNbt());
        }
        root.put("Deltas", deltas);
        return root;
    }

    private static Entry decode(NbtCompound root) throws CportFormatException {
        int version = requireInt(root, "EnvelopeVersion");
        if (version != ENVELOPE_VERSION) {
            throw new CportFormatException("unsupported cache envelope version " + version);
        }
        int x = requireInt(root, "X");
        int z = requireInt(root, "Z");
        long savedAtMillis = requireLong(root, "SavedAtMillis");
        String sourceId = requireString(root, "SourceId");
        String dimensionId = requireString(root, "Dim");
        CapturedChunk chunk = CapturedChunk.fromNbt(root);
        if (chunk.baseline().x() != x || chunk.baseline().z() != z) {
            throw new CportFormatException("envelope coordinates (" + x + "," + z
                    + ") do not match the baseline ("
                    + chunk.baseline().x() + "," + chunk.baseline().z() + ")");
        }
        return new Entry(new CaptureSource(sourceId, dimensionId), chunk, savedAtMillis);
    }

    // Typed accessors for the envelope fields; the capture model's own fromNbt
    // readers (NbtSupport) are package-private to com.chunkporter.core.capture.

    private static int requireInt(NbtCompound root, String key) throws CportFormatException {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtInt) {
            return ((NbtInt) tag).value();
        }
        throw new CportFormatException(key + " must be a TAG_Int, found " + describe(tag));
    }

    private static long requireLong(NbtCompound root, String key) throws CportFormatException {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtLong) {
            return ((NbtLong) tag).value();
        }
        throw new CportFormatException(key + " must be a TAG_Long, found " + describe(tag));
    }

    private static String requireString(NbtCompound root, String key) throws CportFormatException {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtString) {
            return ((NbtString) tag).value();
        }
        throw new CportFormatException(key + " must be a TAG_String, found " + describe(tag));
    }

    private static String describe(NbtTag tag) {
        return tag == null ? "missing" : tag.type().toString();
    }
}
