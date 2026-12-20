package com.chunkporter.core.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtReader;

/**
 * The repository's behavioural contract, through real files in temp directories:
 * roundtrip, overwrite, cross-session persistence, unload semantics, clear, info
 * accounting, unwritable-root degradation, corrupt-entry skipping and the
 * once-per-instance low-disk notification.
 */
class DiskCaptureRepositoryTest {

    private static final CaptureSource HOST =
            new CaptureSource("127.0.0.1:25565", "minecraft:overworld");
    private static final CaptureSource OTHER_DIM =
            new CaptureSource("127.0.0.1:25565", "minecraft:the_nether");

    @TempDir
    Path dir;

    // ------------------------------------------------------------------ capture

    @Test
    void baselineAndDeltasRoundTripThroughDisk() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(3, -7, 1L));
        repo.onDelta(HOST, 3, -7, CacheTestFixtures.delta(10L));
        repo.onDelta(HOST, 3, -7, CacheTestFixtures.delta(11L));

        Path file = dir.resolve(CacheBucket.of(HOST).encodedName()).resolve("3_-7.nbt.gz");
        assertTrue(Files.isRegularFile(file), "entry must live at <encoded bucket>/<x>_<z>.nbt.gz");
        assertEquals(1L, repo.writes(), "a baseline is written immediately; deltas are coalesced");

        CapturedChunk loaded = repo.load(HOST, 3, -7);
        assertEquals(2L, repo.writes(), "load flushes the pending deltas in one rewrite");
        assertNotNull(loaded);
        assertEquals(3, loaded.baseline().x());
        assertEquals(-7, loaded.baseline().z());
        assertEquals(1L, loaded.baseline().generation());
        assertArrayEquals(CacheTestFixtures.baseline(3, -7, 1L).rawSectionBytes(),
                loaded.baseline().rawSectionBytes());
        assertEquals(CacheTestFixtures.snapshot(), loaded.baseline().snapshot());
        assertEquals(2, loaded.deltaCount());
        assertEquals(10L, loaded.deltas().get(0).sequence());
        assertEquals(11L, loaded.deltas().get(1).sequence());
        assertNull(repo.load(HOST, 999, 999));
        assertNull(repo.load(OTHER_DIM, 3, -7));
        repo.close();
    }

    @Test
    void overwriteUpdatesSavedAtAndDropsOldDeltas() throws Exception {
        Path root = dir.resolve("cache");
        DiskCaptureRepository repo = new DiskCaptureRepository(root);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(3, -7, 1L));
        repo.onDelta(HOST, 3, -7, CacheTestFixtures.delta(10L));
        Path file = root.resolve(CacheBucket.of(HOST).encodedName()).resolve("3_-7.nbt.gz");
        long firstSavedAt = CacheEntryCodec.read(file).savedAtMillis();
        assertEquals(1, repo.load(HOST, 3, -7).deltaCount());

        Thread.sleep(25L); // savedAt is wall-clock; guarantee the clock advances
        repo.onBaseline(HOST, CacheTestFixtures.baseline(3, -7, 2L));

        CapturedChunk loaded = repo.load(HOST, 3, -7);
        assertEquals(0, loaded.deltaCount(), "a new baseline clears the old delta log");
        assertEquals(2L, loaded.baseline().generation());
        long secondSavedAt = CacheEntryCodec.read(file).savedAtMillis();
        assertTrue(secondSavedAt > firstSavedAt, "savedAt must advance on overwrite");
        assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".tmp")));
        repo.close();
    }

    @Test
    void aNewRepositoryInstanceReadsThePreviousSession() throws Exception {
        Path root = dir.resolve("cache");
        DiskCaptureRepository first = new DiskCaptureRepository(root);
        first.onBaseline(HOST, CacheTestFixtures.baseline(3, -7, 1L));
        first.onDelta(HOST, 3, -7, CacheTestFixtures.delta(10L));
        first.close();

        DiskCaptureRepository second = new DiskCaptureRepository(root);
        CapturedChunk loaded = second.load(HOST, 3, -7);
        assertNotNull(loaded, "entries must survive a session boundary");
        assertEquals(1L, loaded.baseline().generation());
        assertEquals(1, loaded.deltaCount());
        assertEquals(1, second.info().entryCount());
        assertTrue(second.info().buckets().get(0).lastWriteMillis() > 0L,
                "the manifest's lastWriteMillis must survive too");
        second.close();
    }

    @Test
    void onChunkUnloadedKeepsTheFileButDropsTheLiveEntry() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        Path file = dir.resolve(CacheBucket.of(HOST).encodedName()).resolve("0_0.nbt.gz");
        byte[] beforeUnload = Files.readAllBytes(file);

        repo.onChunkUnloaded(HOST, 0, 0);

        assertTrue(Files.isRegularFile(file), "the cache file persists");
        assertNotNull(repo.load(HOST, 0, 0), "the chunk is still loadable");
        // A delta for the unloaded chunk has no live baseline: ignored, file untouched.
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(5L));
        assertArrayEquals(beforeUnload, Files.readAllBytes(file));
        assertEquals(0, repo.load(HOST, 0, 0).deltaCount());
        repo.close();
    }

    @Test
    void deltaWithoutAnyBaselineIsIgnored() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onDelta(HOST, 3, -7, CacheTestFixtures.delta(1L));

        assertNull(repo.load(HOST, 3, -7));
        assertEquals(0L, repo.writes());
        assertEquals(0, repo.info().bucketCount());
        repo.close();
    }

    @Test
    void deltaSequenceRegressionIsSkippedWithOneNotification() throws Exception {
        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();
        DiskCaptureRepository repo = new DiskCaptureRepository(dir, listener);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(5L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(5L));

        assertEquals(1, repo.load(HOST, 0, 0).deltaCount());
        assertEquals(1, listener.writeFailed.size());
        repo.close();
    }

    // ---------------------------------------------------------------- info/clear

    @Test
    void infoCountsBucketsEntriesAndBytes() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 0, 1L));
        repo.onBaseline(OTHER_DIM, CacheTestFixtures.baseline(0, 1, 1L));

        CacheInfo info = repo.info();
        assertEquals(2, info.bucketCount());
        assertEquals(3, info.entryCount());
        assertEquals(sumEntryBytes(dir), info.totalBytes());
        assertEquals("127.0.0.1:25565", info.buckets().get(0).sourceId());
        assertEquals("minecraft:overworld", info.buckets().get(0).dimensionId());
        assertEquals(2, info.buckets().get(0).entryCount());
        assertEquals(1, info.buckets().get(1).entryCount());
        assertTrue(info.buckets().get(0).lastWriteMillis() > 0L);
        repo.close();
    }

    @Test
    void clearRemovesBucketsManifestAndEntries() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onBaseline(OTHER_DIM, CacheTestFixtures.baseline(0, 1, 1L));
        assertTrue(Files.isRegularFile(dir.resolve("manifest.json")));

        repo.clear();

        assertFalse(Files.exists(dir.resolve("manifest.json")));
        assertEquals(0, dirChildren(dir).size(), "the root itself stays, its content goes");
        CacheInfo info = repo.info();
        assertEquals(0, info.bucketCount());
        assertEquals(0, info.entryCount());
        assertEquals(0L, info.totalBytes());
        assertNull(repo.load(HOST, 0, 0));
        // and recording continues after a clear
        repo.onBaseline(HOST, CacheTestFixtures.baseline(2, 2, 1L));
        assertNotNull(repo.load(HOST, 2, 2));
        repo.close();
    }

    // --------------------------------------------------------------- degradation

    @Test
    void unwritableRootDegradesToInMemoryOnlyButKeepsCapturing() throws Exception {
        Path blocker = dir.resolve("blocker");
        Files.write(blocker, new byte[] {0});
        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();

        DiskCaptureRepository repo = new DiskCaptureRepository(blocker, listener);

        assertTrue(repo.isDegraded());
        assertEquals(1, listener.degraded.size(), "exactly one degradation warning");
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 0, 1L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(10L));

        CacheInfo info = repo.info();
        assertEquals(1, info.bucketCount(), "in-memory entries are reported");
        assertEquals(2, info.entryCount());
        assertEquals(0L, info.totalBytes(), "nothing is on disk");
        assertNull(repo.load(HOST, 0, 0), "loads cannot work without disk");
        repo.clear();
        assertEquals(0, repo.info().entryCount(), "clear empties the memory store too");
        repo.close();
    }

    @Test
    void corruptManifestFallsBackToDecodingDirectoryNames() throws Exception {
        Path root = dir.resolve("cache");
        DiskCaptureRepository first = new DiskCaptureRepository(root);
        first.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        first.close();
        Files.write(root.resolve("manifest.json"),
                "}{corrupt".getBytes(StandardCharsets.UTF_8));

        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();
        DiskCaptureRepository second = new DiskCaptureRepository(root, listener);

        assertEquals(1, listener.manifestUnreadable.size(), "the corruption is reported");
        assertEquals(1, second.info().bucketCount(),
                "directory names still identify the bucket");
        assertEquals(1, second.info().entryCount());
        assertNotNull(second.load(HOST, 0, 0));
        second.close();
    }

    @Test
    void corruptEntryIsSkippedWithAWarningAndIsNotFatal() throws Exception {
        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();
        DiskCaptureRepository repo = new DiskCaptureRepository(dir, listener);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        Path file = dir.resolve(CacheBucket.of(HOST).encodedName()).resolve("0_0.nbt.gz");
        Files.write(file, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10});

        assertNull(repo.load(HOST, 0, 0), "an undecodable entry loads as null");
        assertEquals(1, listener.corruptEntries.size());
        // the repository stays fully usable for other chunks
        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 1, 1L));
        assertNotNull(repo.load(HOST, 1, 1));
        repo.close();
    }

    @Test
    void lowDiskIsNotifiedOncePerInstance() throws Exception {
        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();
        DiskCaptureRepository repo = new DiskCaptureRepository(dir, listener, Long.MAX_VALUE);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 0, 1L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(10L));

        assertEquals(1, listener.lowDisk.size(), "once per session, never per event");
        repo.close();
    }

    @Test
    void lowDiskBelowOneGiBThresholdByDefault() {
        assertEquals(1024L * 1024L * 1024L, DiskCaptureRepository.LOW_DISK_THRESHOLD_BYTES);
    }

    @Test
    void closedRepositoryIgnoresFurtherEvents() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.close();
        long writesAtClose = repo.writes();

        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 1, 1L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(10L));

        assertEquals(writesAtClose, repo.writes());
        assertNull(repo.load(HOST, 1, 1));
    }

    @Test
    void sharedSnapshotIsStoredOnceAndNotEmbeddedInChunks() throws Exception {
        Path root = dir.resolve("cache");
        DiskCaptureRepository repo = new DiskCaptureRepository(root);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(1, 1, 1L));
        repo.onBaseline(HOST, CacheTestFixtures.baseline(2, 2, 1L));

        Path snapshotsDir = root.resolve(CacheEntryCodec.SNAPSHOT_DIR);
        assertTrue(Files.isDirectory(snapshotsDir), "shared snapshot directory must exist");
        List<Path> snapshots = dirChildren(snapshotsDir);
        assertEquals(1, snapshots.size(), "one registry snapshot shared by both chunks");

        Path entry = root.resolve(CacheBucket.of(HOST).encodedName()).resolve("1_1.nbt.gz");
        NbtCompound raw;
        try (InputStream in = Files.newInputStream(entry);
             GZIPInputStream gzip = new GZIPInputStream(in)) {
            raw = NbtReader.readRoot(gzip).compound();
        }
        NbtCompound baseline = (NbtCompound) raw.get("Baseline");
        assertNull(baseline.get("Snapshot"), "chunk documents must reference the snapshot by hash");
        assertEquals(CacheTestFixtures.snapshot().hash(),
                ((com.chunkporter.core.nbt.NbtString) baseline.get("SnapshotHash")).value());

        DiskCaptureRepository cold = new DiskCaptureRepository(root);
        CapturedChunk loaded = cold.load(HOST, 2, 2);
        assertNotNull(loaded);
        assertEquals(CacheTestFixtures.snapshot(), loaded.baseline().snapshot());
        assertEquals(2, cold.info().entryCount(), "the snapshot directory is not a bucket entry");
        assertEquals(1, cold.info().bucketCount());

        cold.clear();
        assertFalse(Files.exists(snapshotsDir), "cache clear removes shared snapshots too");
        cold.close();
        repo.close();
    }

    @Test
    void missingSharedSnapshotIsReportedAndLoadReturnsNull() throws Exception {
        CacheTestFixtures.RecordingListener listener = new CacheTestFixtures.RecordingListener();
        Path root = dir.resolve("cache");
        DiskCaptureRepository repo = new DiskCaptureRepository(root, listener);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(3, -7, 1L));
        Path snapshotsDir = root.resolve(CacheEntryCodec.SNAPSHOT_DIR);
        for (Path snapshot : dirChildren(snapshotsDir)) {
            Files.delete(snapshot);
        }

        assertNull(repo.load(HOST, 3, -7));
        assertFalse(listener.corruptEntries.isEmpty(), "a missing shared snapshot is a corrupt entry");
        repo.close();
    }

    @Test
    void burstOfDeltasIsCoalescedIntoOneRewrite() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        for (int i = 0; i < 50; i++) {
            repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(100L + i));
        }
        assertEquals(1L, repo.writes(), "deltas must not rewrite the chunk document per event");
        repo.flush();
        assertEquals(2L, repo.writes(), "the whole burst becomes one rewrite");
        assertEquals(50, repo.load(HOST, 0, 0).deltaCount());
        repo.close();
    }

    @Test
    void unloadFlushesPendingDeltasBeforeDroppingTheLiveEntry() throws Exception {
        DiskCaptureRepository repo = new DiskCaptureRepository(dir);
        repo.onBaseline(HOST, CacheTestFixtures.baseline(0, 0, 1L));
        repo.onDelta(HOST, 0, 0, CacheTestFixtures.delta(7L));
        repo.onChunkUnloaded(HOST, 0, 0);
        assertEquals(2L, repo.writes());
        assertEquals(1, repo.load(HOST, 0, 0).deltaCount());
        repo.close();
    }

    // ------------------------------------------------------------------ helpers

    private static long sumEntryBytes(Path root) throws IOException {
        long total = 0L;
        for (Path child : dirChildren(root)) {
            if (!Files.isDirectory(child)) {
                continue;
            }
            if (CacheEntryCodec.SNAPSHOT_DIR.equals(child.getFileName().toString())) {
                continue;
            }
            try (DirectoryStream<Path> files = Files.newDirectoryStream(child)) {
                for (Path file : files) {
                    if (file.getFileName().toString().endsWith(".nbt.gz")) {
                        total += Files.size(file);
                    }
                }
            }
        }
        return total;
    }

    private static List<Path> dirChildren(Path root) throws IOException {
        List<Path> children = new ArrayList<Path>();
        if (!Files.isDirectory(root)) {
            return children;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
            for (Path entry : entries) {
                children.add(entry);
            }
        }
        return children;
    }
}
