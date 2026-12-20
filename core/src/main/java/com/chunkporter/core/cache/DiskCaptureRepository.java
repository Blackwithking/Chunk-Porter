package com.chunkporter.core.cache;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.chunkporter.core.capture.CaptureSink;
import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;

/**
 * The persistent {@link CaptureSink}: one gzip NBT document per chunk column under
 * {@code <root>/<encoded bucket>/<x>_<z>.nbt.gz}, shared registry snapshots under
 * {@code <root>/_snapshots/<hash>.nbt.gz}, plus {@code manifest.json}.
 *
 * <p>Write path: the live chunk is kept in memory (so a delta is a cheap append, not
 * a disk read). A baseline is written immediately; deltas mark the chunk dirty and a
 * background flusher coalesces each burst of updates into one rewrite (temp + atomic
 * move) at most every {@link #FLUSH_INTERVAL_MILLIS}. A new baseline for a chunk
 * replaces the in-memory entry, so the rewrite drops the old delta log automatically
 * ({@link CapturedChunk} semantics). {@code onChunkUnloaded} keeps the file (the
 * cache persists), flushes pending deltas first and only drops the in-memory entry;
 * a delta without a live baseline is ignored, exactly like the in-memory store.</p>
 *
 * <p>Survivability rules, all funnelled into {@link CacheRepositoryListener} and never
 * thrown: an unwritable root degrades the repository to in-memory-only; a corrupt
 * entry file is skipped on {@link #load}; a corrupt manifest falls back to decoding
 * directory names; a write failure is reported once per key; usable space below
 * {@link #LOW_DISK_THRESHOLD_BYTES} is reported once per repository instance.</p>
 */
public final class DiskCaptureRepository implements CaptureSink, Closeable {

    /** Below this much usable space at the root the low-disk listener fires (1 GiB). */
    public static final long LOW_DISK_THRESHOLD_BYTES = 1024L * 1024L * 1024L;

    /** How often the background flusher writes chunks with pending deltas. */
    public static final long FLUSH_INTERVAL_MILLIS = 250L;

    private static final String ENTRY_SUFFIX = ".nbt.gz";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String PROBE_FILE = ".write-probe";

    private final Path root;
    private final CacheRepositoryListener listener;
    private final long lowDiskThresholdBytes;
    private final CacheManifest manifest;

    /** Live (this-session) chunks; the disk keeps everything, this keeps writes cheap. */
    private final ConcurrentHashMap<LiveKey, CapturedChunk> liveChunks =
            new ConcurrentHashMap<LiveKey, CapturedChunk>();

    /** Last capture time per bucket, for the degraded (memory-only) info(). */
    private final ConcurrentHashMap<String, Long> lastCaptureMillis =
            new ConcurrentHashMap<String, Long>();

    /** Parsed shared registry snapshots by hash, so a cold load parses each one once. */
    private final ConcurrentHashMap<String, RegistrySnapshot> parsedSnapshots =
            new ConcurrentHashMap<String, RegistrySnapshot>();

    /** Live chunks with deltas not yet written to disk. */
    private final Set<LiveKey> dirtyKeys = ConcurrentHashMap.newKeySet();

    private final ScheduledExecutorService flusher = Executors.newSingleThreadScheduledExecutor(
            runnable -> {
                Thread thread = new Thread(runnable, "chunkporter-cache-flush");
                thread.setDaemon(true);
                return thread;
            });

    private final Object writeLock = new Object();
    private final Set<String> reportedWriteFailures = ConcurrentHashMap.newKeySet();
    private final AtomicLong writes = new AtomicLong();

    private volatile boolean degraded;
    private volatile boolean closed;
    private volatile boolean lowDiskNotified;
    private volatile FileStore fileStore;

    public DiskCaptureRepository(Path root) {
        this(root, null);
    }

    public DiskCaptureRepository(Path root, CacheRepositoryListener listener) {
        this(root, listener, LOW_DISK_THRESHOLD_BYTES);
    }

    /**
     * @param lowDiskThresholdBytes usable-space threshold for the low-disk warning;
     *                              overridable so tests can trigger it without
     *                              actually filling a disk
     */
    public DiskCaptureRepository(Path root, CacheRepositoryListener listener,
                                 long lowDiskThresholdBytes) {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        this.listener = listener;
        this.lowDiskThresholdBytes = lowDiskThresholdBytes;
        this.manifest = new CacheManifest(this.root);
        try {
            Files.createDirectories(this.root);
            Path probe = this.root.resolve(PROBE_FILE);
            Files.write(probe, new byte[] {1}, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            Files.deleteIfExists(probe);
        } catch (IOException | RuntimeException e) {
            degraded = true;
            notifyDegraded(e.toString());
        }
        if (!degraded) {
            try {
                manifest.load();
            } catch (IOException e) {
                // A corrupt manifest never costs the cache: buckets are identified
                // by their encoded directory names, so the index rebuilds itself.
                manifest.clear();
                notify(CacheNotifications.manifestUnreadable(e.toString()));
            }
        }
        flusher.scheduleWithFixedDelay(this::flushQuietly, FLUSH_INTERVAL_MILLIS,
                FLUSH_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------- CaptureSink

    @Override
    public void onBaseline(CaptureSource source, ChunkBaseline baseline) {
        if (closed) {
            return;
        }
        // A new CapturedChunk has an empty delta log, so the rewrite of the chunk
        // document overwrites the old file and clears its deltas in one step.
        LiveKey key = new LiveKey(source, baseline.x(), baseline.z());
        liveChunks.put(key, new CapturedChunk(baseline));
        dirtyKeys.remove(key);
        touchLastCapture(source);
        persist(source, baseline.x(), baseline.z());
    }

    @Override
    public void onDelta(CaptureSource source, int x, int z, ChunkDelta delta) {
        if (closed) {
            return;
        }
        CapturedChunk chunk = liveChunks.get(new LiveKey(source, x, z));
        if (chunk == null) {
            // No recorded baseline for this chunk: the delta cannot be decoded
            // without the baseline's registry snapshot. Ignored, by contract.
            return;
        }
        try {
            chunk.appendDelta(delta);
        } catch (IllegalArgumentException e) {
            notify(CacheNotifications.writeFailed("delta log of " + x + "," + z
                    + " in " + CacheBucket.of(source).encodedName(), e));
            return;
        }
        touchLastCapture(source);
        dirtyKeys.add(new LiveKey(source, x, z));
    }

    @Override
    public void onChunkUnloaded(CaptureSource source, int x, int z) {
        // The cache file stays: persistence is the point. Pending deltas are written
        // first; only the live entry goes.
        LiveKey key = new LiveKey(source, x, z);
        if (dirtyKeys.remove(key)) {
            persist(source, x, z);
        }
        liveChunks.remove(key);
    }

    /**
     * Writes every live chunk that has pending deltas to disk immediately. Called by
     * the background flusher every {@link #FLUSH_INTERVAL_MILLIS}, and before reads,
     * info and close.
     */
    public void flush() {
        if (closed) {
            return;
        }
        if (degraded) {
            dirtyKeys.clear();
            return;
        }
        for (LiveKey key : new ArrayList<LiveKey>(dirtyKeys)) {
            if (dirtyKeys.remove(key)) {
                persist(key.source, key.x, key.z);
            }
        }
    }

    private void flushQuietly() {
        try {
            flush();
        } catch (RuntimeException e) {
            // persist reports its own failures; a flusher tick must never die.
        }
    }

    // -------------------------------------------------------------------- API

    /** Re-reads one chunk from disk (whatever session wrote it), or {@code null}. */
    public CapturedChunk load(CaptureSource source, int x, int z) {
        if (degraded) {
            return null;
        }
        flush();
        Path file = entryFile(source, x, z);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return CacheEntryCodec.read(file, CacheEntryCodec.snapshotsDir(root), parsedSnapshots).chunk();
        } catch (IOException | CportFormatException | RuntimeException e) {
            notify(CacheNotifications.corruptEntry(file.toString(), e.toString()));
            return null;
        }
    }

    /** Point-in-time summary for {@code /chunkporter cache info}. */
    public CacheInfo info() {
        if (!degraded) {
            flush();
        }
        return degraded ? infoFromMemory() : infoFromDisk();
    }

    /** Deletes every bucket directory and the manifest; {@link #info()} reports zero. */
    public void clear() {
        liveChunks.clear();
        dirtyKeys.clear();
        lastCaptureMillis.clear();
        reportedWriteFailures.clear();
        if (degraded) {
            return;
        }
        synchronized (writeLock) {
            manifest.clear();
            if (!Files.isDirectory(root)) {
                return;
            }
            IOException first = null;
            List<Path> victims = new ArrayList<Path>();
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
                for (Path entry : entries) {
                    victims.add(entry);
                }
            } catch (IOException e) {
                first = e;
            }
            for (Path victim : victims) {
                try {
                    deleteTree(victim);
                } catch (IOException e) {
                    if (first == null) {
                        first = e;
                    }
                }
            }
            if (first != null) {
                notify(CacheNotifications.writeFailed("cache clear", first));
            }
        }
    }

    /** Flushes the manifest and stops accepting events; the repository is done. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        flush();
        closed = true;
        flusher.shutdownNow();
        synchronized (writeLock) {
            if (!degraded) {
                try {
                    manifest.save();
                } catch (IOException e) {
                    notify(CacheNotifications.writeFailed("manifest", e));
                }
            }
            liveChunks.clear();
            dirtyKeys.clear();
            lastCaptureMillis.clear();
        }
    }

    /** Chunk documents successfully written to disk by this instance. */
    public long writes() {
        return writes.get();
    }

    public Path root() {
        return root;
    }

    /** True when the root was unwritable at construction (in-memory-only mode). */
    public boolean isDegraded() {
        return degraded;
    }

    // ------------------------------------------------------------- write path

    private void persist(CaptureSource source, int x, int z) {
        if (degraded || closed) {
            return;
        }
        CapturedChunk chunk = liveChunks.get(new LiveKey(source, x, z));
        if (chunk == null) {
            return;
        }
        CacheBucket bucket = CacheBucket.of(source);
        Path file = entryFile(source, x, z);
        String failureKey = bucket.encodedName() + "/" + x + "," + z;
        synchronized (writeLock) {
            if (closed) {
                return;
            }
            Path temp = file.resolveSibling(file.getFileName().toString() + TEMP_SUFFIX);
            try {
                Files.createDirectories(file.getParent());
                CacheEntryCodec.writeShared(temp, source, chunk, System.currentTimeMillis());
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                writes.incrementAndGet();
                recordInManifest(bucket, System.currentTimeMillis());
                checkDiskSpace();
            } catch (IOException | CportFormatException | RuntimeException e) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException cleanupError) {
                    e.addSuppressed(cleanupError);
                }
                if (reportedWriteFailures.add(failureKey)) {
                    notify(CacheNotifications.writeFailed(failureKey, e));
                }
            }
        }
    }

    private void recordInManifest(CacheBucket bucket, long now) {
        try {
            manifest.record(bucket.encodedName(), bucket.sourceId(), bucket.dimensionId(), now);
            manifest.save();
        } catch (IOException e) {
            if (reportedWriteFailures.add("manifest/" + bucket.encodedName())) {
                notify(CacheNotifications.writeFailed("manifest of " + bucket.encodedName(), e));
            }
        }
    }

    private void checkDiskSpace() {
        if (lowDiskNotified || lowDiskThresholdBytes <= 0L) {
            return;
        }
        try {
            FileStore store = fileStore;
            if (store == null) {
                store = Files.getFileStore(root);
                fileStore = store;
            }
            long usable = store.getUsableSpace();
            if (usable < lowDiskThresholdBytes) {
                lowDiskNotified = true;
                if (listener != null) {
                    listener.onLowDisk(usable);
                }
            }
        } catch (IOException e) {
            // The check is advisory; a failing free-space query is not worth a
            // listener notification (and never worth breaking a capture write).
            lowDiskNotified = true;
        }
    }

    // ------------------------------------------------------------- read path

    private CacheInfo infoFromDisk() {
        Map<String, CacheManifest.Entry> manifestEntries = manifest.entries();
        List<CacheInfo.BucketSummary> summaries = new ArrayList<CacheInfo.BucketSummary>();
        if (Files.isDirectory(root)) {
            try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root)) {
                for (Path dir : dirs) {
                    if (!Files.isDirectory(dir)) {
                        continue;
                    }
                    if (CacheEntryCodec.SNAPSHOT_DIR.equals(dir.getFileName().toString())) {
                        continue;
                    }
                    CacheInfo.BucketSummary summary =
                            summarizeDirectory(dir, manifestEntries.get(dir.getFileName().toString()));
                    if (summary != null) {
                        summaries.add(summary);
                    }
                }
            } catch (IOException e) {
                notify(CacheNotifications.writeFailed("cache info scan", e));
            }
        }
        summaries.sort(Comparator.comparing(CacheInfo.BucketSummary::encodedName));
        return CacheInfo.of(summaries);
    }

    private CacheInfo.BucketSummary summarizeDirectory(Path dir, CacheManifest.Entry entry) {
        String encodedName = dir.getFileName().toString();
        int entryCount = 0;
        long bytes = 0L;
        long lastWriteMillis = 0L;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!name.endsWith(ENTRY_SUFFIX)) {
                    continue; // skips .tmp leftovers and anything else
                }
                entryCount++;
                bytes += Files.size(file);
                long modified = Files.getLastModifiedTime(file).toMillis();
                if (modified > lastWriteMillis) {
                    lastWriteMillis = modified;
                }
            }
        } catch (IOException e) {
            notify(CacheNotifications.writeFailed("scan of " + encodedName, e));
            return null;
        }
        if (entryCount == 0) {
            return null;
        }
        try {
            CacheBucket bucket = CacheBucket.fromEncodedName(encodedName);
            long lastWrite = entry != null ? Math.max(entry.lastWriteMillis(), lastWriteMillis) : lastWriteMillis;
            return new CacheInfo.BucketSummary(encodedName, bucket.sourceId(),
                    bucket.dimensionId(), entryCount, bytes, lastWrite);
        } catch (IllegalArgumentException e) {
            notify(CacheNotifications.corruptEntry(dir.toString(), e.toString()));
            return null;
        }
    }

    private CacheInfo infoFromMemory() {
        Map<String, Integer> perBucket = new java.util.LinkedHashMap<String, Integer>();
        for (LiveKey key : liveChunks.keySet()) {
            String encoded = CacheBucket.of(key.source).encodedName();
            Integer count = perBucket.get(encoded);
            perBucket.put(encoded, count == null ? 1 : count + 1);
        }
        List<CacheInfo.BucketSummary> summaries = new ArrayList<CacheInfo.BucketSummary>();
        for (Map.Entry<String, Integer> bucket : perBucket.entrySet()) {
            CacheBucket decoded = CacheBucket.fromEncodedName(bucket.getKey());
            Long lastWrite = lastCaptureMillis.get(bucket.getKey());
            summaries.add(new CacheInfo.BucketSummary(bucket.getKey(), decoded.sourceId(),
                    decoded.dimensionId(), bucket.getValue(), 0L,
                    lastWrite == null ? 0L : lastWrite.longValue()));
        }
        return CacheInfo.of(summaries);
    }

    // ------------------------------------------------------------- plumbing

    private Path entryFile(CaptureSource source, int x, int z) {
        return root.resolve(CacheBucket.of(source).encodedName())
                .resolve(x + "_" + z + ENTRY_SUFFIX);
    }

    private void touchLastCapture(CaptureSource source) {
        lastCaptureMillis.put(CacheBucket.of(source).encodedName(), System.currentTimeMillis());
    }

    private void notifyDegraded(String reason) {
        if (listener != null) {
            listener.onDegraded(reason);
        }
    }

    private void notify(CacheNotifications notification) {
        if (listener == null) {
            return;
        }
        notification.deliver(listener);
    }

    private static void deleteTree(Path victim) throws IOException {
        try (Stream<Path> walk = Files.walk(victim)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder())
                    .collect(Collectors.toList());
            for (Path path : paths) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** Discrete listener callbacks, delivered only once the listener is known. */
    private static final class CacheNotifications {

        private final Kind kind;
        private final String description;
        private final Exception error;

        private enum Kind {
            WRITE_FAILED, CORRUPT_ENTRY, MANIFEST_UNREADABLE
        }

        private CacheNotifications(Kind kind, String description, Exception error) {
            this.kind = kind;
            this.description = description;
            this.error = error;
        }

        static CacheNotifications writeFailed(String description, Exception error) {
            return new CacheNotifications(Kind.WRITE_FAILED, description, error);
        }

        static CacheNotifications corruptEntry(String file, String reason) {
            return new CacheNotifications(Kind.CORRUPT_ENTRY, file,
                    new IOException(reason));
        }

        static CacheNotifications manifestUnreadable(String reason) {
            return new CacheNotifications(Kind.MANIFEST_UNREADABLE, reason, null);
        }

        void deliver(CacheRepositoryListener listener) {
            switch (kind) {
                case WRITE_FAILED:
                    listener.onWriteFailed(description, error);
                    break;
                case CORRUPT_ENTRY:
                    listener.onCorruptEntrySkipped(description, error.toString());
                    break;
                case MANIFEST_UNREADABLE:
                    listener.onManifestUnreadable(description);
                    break;
                default:
                    throw new IllegalStateException("unhandled kind " + kind);
            }
        }
    }

    /** Live-entry key: capture source plus chunk column. */
    private static final class LiveKey {

        private final CaptureSource source;
        private final int x;
        private final int z;

        LiveKey(CaptureSource source, int x, int z) {
            this.source = source;
            this.x = x;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof LiveKey)) {
                return false;
            }
            LiveKey other = (LiveKey) o;
            return x == other.x && z == other.z && source.equals(other.source);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * source.hashCode() + x) + z;
        }
    }
}
