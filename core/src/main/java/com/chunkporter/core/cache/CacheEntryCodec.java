package com.chunkporter.core.cache;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.RegistrySnapshot;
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
 * Baseline, Deltas}}.
 *
 * <p>Two baseline encodings are accepted by readers:</p>
 * <ul>
 *   <li>embedded snapshot ({@link #write}): the baseline carries the full
 *       {@code Snapshot} compound; used by small standalone documents and tests.</li>
 *   <li>shared snapshot ({@link #writeShared}, used by the disk cache): the baseline
 *       carries only {@code SnapshotHash} and the registry snapshot is stored once per
 *       cache root under {@code _snapshots/<hash>.nbt.gz}. A modded registry with a
 *       million block states serializes to hundreds of megabytes; embedding that in
 *       every chunk turned each cache write into a multi-second gzip run.</li>
 * </ul>
 */
public final class CacheEntryCodec {

    /** Bumped when the envelope layout changes; readers refuse other versions. */
    public static final int ENVELOPE_VERSION = 1;

    /** Directory (under the cache root) holding the shared registry snapshots. */
    public static final String SNAPSHOT_DIR = "_snapshots";

    private static final String ROOT_NAME = "ChunkPorterCacheEntry";
    private static final String SNAPSHOT_ROOT_NAME = "ChunkPorterRegistrySnapshot";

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
     * Writes the chunk document (gzip NBT) with the full registry snapshot embedded
     * in the baseline. The caller owns the atomic temp-and-move dance; this only
     * produces the bytes.
     */
    public static void write(Path file, CaptureSource source, CapturedChunk chunk,
                             long savedAtMillis) throws IOException, CportFormatException {
        try (OutputStream raw = Files.newOutputStream(file,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
             GZIPOutputStream gzip = new GZIPOutputStream(raw, 8192)) {
            NbtWriter.writeRoot(gzip, ROOT_NAME, envelope(source, chunk, savedAtMillis, true));
        }
    }

    /**
     * Writes the chunk document with the registry snapshot stored once under
     * {@code <cache root>/_snapshots/<hash>.nbt.gz} and referenced by hash from the
     * baseline. The snapshot file is only created when missing; chunk documents stay
     * small no matter how large the registry is.
     *
     * <p>{@code file} is the final entry path (or a temp sibling in the same bucket
     * directory): the cache root is its grandparent directory.</p>
     */
    public static void writeShared(Path file, CaptureSource source, CapturedChunk chunk,
                                   long savedAtMillis) throws IOException, CportFormatException {
        Path snapshotsDir = snapshotsDirFor(file);
        RegistrySnapshot snapshot = chunk.baseline().snapshot();
        Path snapshotFile = snapshotsDir.resolve(snapshot.hash() + ".nbt.gz");
        if (!Files.isRegularFile(snapshotFile)) {
            writeSnapshot(snapshotFile, snapshot);
        }
        try (OutputStream raw = Files.newOutputStream(file,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
             GZIPOutputStream gzip = new GZIPOutputStream(raw, 8192)) {
            NbtWriter.writeRoot(gzip, ROOT_NAME, envelope(source, chunk, savedAtMillis, false));
        }
    }

    /**
     * Reads one entry written by {@link #write} or {@link #writeShared}. Shared
     * snapshots are resolved relative to the entry path's cache root.
     *
     * @throws CportFormatException when the file is truncated, not gzip NBT, has an
     *         unsupported envelope version, inconsistent contents, or a missing or
     *         mismatching shared snapshot
     * @throws IOException on genuine filesystem failures
     */
    public static Entry read(Path file) throws CportFormatException, IOException {
        return read(file, snapshotsDirFor(file), null);
    }

    /**
     * Reads one entry, caching parsed shared snapshots in {@code snapshotCache}
     * (keyed by hash) so loading many chunks of the same session parses the snapshot
     * once. {@code snapshotsDir} is the cache root's {@code _snapshots} directory.
     */
    public static Entry read(Path file, Path snapshotsDir,
                             Map<String, RegistrySnapshot> snapshotCache)
            throws CportFormatException, IOException {
        NbtCompound root;
        try (InputStream raw = Files.newInputStream(file);
             GZIPInputStream gzip = new GZIPInputStream(raw, 8192)) {
            root = NbtReader.readRoot(gzip).compound();
        }
        return decode(root, snapshotsDir, snapshotCache);
    }

    /** Cache directory holding the shared snapshots under {@code root}. */
    public static Path snapshotsDir(Path cacheRoot) {
        return cacheRoot.resolve(SNAPSHOT_DIR);
    }

    private static Path snapshotsDirFor(Path entryFile) {
        Path bucketDir = entryFile.toAbsolutePath().getParent();
        Path cacheRoot = bucketDir == null ? null : bucketDir.getParent();
        return (cacheRoot == null ? entryFile.toAbsolutePath().getParent() : cacheRoot)
                .resolve(SNAPSHOT_DIR);
    }

    private static void writeSnapshot(Path snapshotFile, RegistrySnapshot snapshot)
            throws IOException, CportFormatException {
        Files.createDirectories(snapshotFile.getParent());
        Path temp = snapshotFile.resolveSibling(snapshotFile.getFileName().toString() + ".tmp");
        try {
            try (OutputStream raw = Files.newOutputStream(temp,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
                 GZIPOutputStream gzip = new GZIPOutputStream(raw, 8192)) {
                NbtWriter.writeRoot(gzip, SNAPSHOT_ROOT_NAME, snapshot.toNbt());
            }
            try {
                Files.move(temp, snapshotFile, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, snapshotFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | CportFormatException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private static NbtCompound envelope(CaptureSource source, CapturedChunk chunk,
                                        long savedAtMillis, boolean includeSnapshot) {
        NbtCompound root = new NbtCompound();
        root.put("EnvelopeVersion", new NbtInt(ENVELOPE_VERSION));
        root.put("SourceId", new NbtString(source.sourceId()));
        root.put("Dim", new NbtString(source.dimensionId()));
        root.put("X", new NbtInt(chunk.baseline().x()));
        root.put("Z", new NbtInt(chunk.baseline().z()));
        root.put("SavedAtMillis", new NbtLong(savedAtMillis));
        root.put("Generation", new NbtLong(chunk.baseline().generation()));
        root.put("Baseline", chunk.baseline().toNbt(includeSnapshot));
        NbtList deltas = new NbtList();
        for (ChunkDelta delta : chunk.deltas()) {
            deltas.add(delta.toNbt());
        }
        root.put("Deltas", deltas);
        return root;
    }

    private static Entry decode(NbtCompound root, Path snapshotsDir,
                                Map<String, RegistrySnapshot> snapshotCache)
            throws CportFormatException, IOException {
        int version = requireInt(root, "EnvelopeVersion");
        if (version != ENVELOPE_VERSION) {
            throw new CportFormatException("unsupported cache envelope version " + version);
        }
        int x = requireInt(root, "X");
        int z = requireInt(root, "Z");
        long savedAtMillis = requireLong(root, "SavedAtMillis");
        String sourceId = requireString(root, "SourceId");
        String dimensionId = requireString(root, "Dim");
        NbtCompound baseline = requireCompound(root, "Baseline");
        CapturedChunk chunk;
        if (baseline.get("Snapshot") != null) {
            chunk = CapturedChunk.fromNbt(root);
        } else {
            String hash = requireString(baseline, "SnapshotHash");
            RegistrySnapshot snapshot = loadSnapshot(snapshotsDir, hash, snapshotCache);
            chunk = CapturedChunk.fromNbt(root, snapshot);
        }
        if (chunk.baseline().x() != x || chunk.baseline().z() != z) {
            throw new CportFormatException("envelope coordinates (" + x + "," + z
                    + ") do not match the baseline ("
                    + chunk.baseline().x() + "," + chunk.baseline().z() + ")");
        }
        return new Entry(new CaptureSource(sourceId, dimensionId), chunk, savedAtMillis);
    }

    private static RegistrySnapshot loadSnapshot(Path snapshotsDir, String hash,
                                                 Map<String, RegistrySnapshot> cache)
            throws CportFormatException, IOException {
        if (cache != null) {
            RegistrySnapshot cached = cache.get(hash);
            if (cached != null) {
                return cached;
            }
        }
        Path snapshotFile = snapshotsDir.resolve(hash + ".nbt.gz");
        if (!Files.isRegularFile(snapshotFile)) {
            throw new CportFormatException("shared registry snapshot " + hash
                    + " is missing at " + snapshotFile);
        }
        RegistrySnapshot snapshot;
        try (InputStream raw = Files.newInputStream(snapshotFile);
             GZIPInputStream gzip = new GZIPInputStream(raw, 8192)) {
            snapshot = RegistrySnapshot.fromNbt(NbtReader.readRoot(gzip).compound());
        } catch (IllegalArgumentException e) {
            throw new CportFormatException("shared registry snapshot " + snapshotFile
                    + " is invalid: " + e.getMessage());
        }
        if (!snapshot.hash().equals(hash)) {
            throw new CportFormatException("shared registry snapshot " + snapshotFile
                    + " does not match the referenced hash " + hash);
        }
        if (cache != null) {
            cache.put(hash, snapshot);
        }
        return snapshot;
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

    private static NbtCompound requireCompound(NbtCompound root, String key)
            throws CportFormatException {
        NbtTag tag = root.get(key);
        if (tag instanceof NbtCompound) {
            return (NbtCompound) tag;
        }
        throw new CportFormatException(key + " must be a TAG_Compound, found " + describe(tag));
    }

    private static String describe(NbtTag tag) {
        return tag == null ? "missing" : tag.type().toString();
    }
}
