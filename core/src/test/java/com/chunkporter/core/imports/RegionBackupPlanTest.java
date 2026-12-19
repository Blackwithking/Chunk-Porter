package com.chunkporter.core.imports;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.imports.RegionBackupPlan.Backup;
import com.chunkporter.core.imports.RegionBackupPlan.BackupException;
import com.chunkporter.core.imports.RegionBackupPlan.Entry;
import com.chunkporter.core.imports.RegionBackupPlan.Manifest;
import com.chunkporter.core.imports.RegionBackupPlan.RollbackResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for the {@code --into-current} safety layer: the touched-file math
 * (including negative chunk coordinates), the manifest, aborting a whole import when
 * one backup copy fails, and a rollback that restores the save byte for byte.
 *
 * <p>No Minecraft classes are involved: this is the pure save-layout logic every
 * loader module shares.</p>
 */
class RegionBackupPlanTest {

    private static final LocalDateTime FIXED = LocalDateTime.of(2026, 12, 16, 15, 30, 0);

    @TempDir
    Path temp;

    // ------------------------------------------------------- dimension directories

    @Test
    void dimensionDirectoriesFollowTheVanillaSaveLayout() {
        assertEquals("", RegionBackupPlan.dimensionDirectoryOf("minecraft:overworld"));
        assertEquals("DIM-1", RegionBackupPlan.dimensionDirectoryOf("minecraft:the_nether"));
        assertEquals("DIM1", RegionBackupPlan.dimensionDirectoryOf("minecraft:the_end"));
        assertEquals("dimensions/chunkporter/skylands",
                RegionBackupPlan.dimensionDirectoryOf("chunkporter:skylands"));
        assertEquals("dimensions/minecraft/custom",
                RegionBackupPlan.dimensionDirectoryOf("minecraft:custom"));
    }

    @Test
    void malformedDimensionIdsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> RegionBackupPlan.dimensionDirectoryOf(""));
        assertThrows(IllegalArgumentException.class,
                () -> RegionBackupPlan.dimensionDirectoryOf("overworld"));
        assertThrows(IllegalArgumentException.class,
                () -> RegionBackupPlan.dimensionDirectoryOf("minecraft:"));
        assertThrows(IllegalArgumentException.class,
                () -> RegionBackupPlan.dimensionDirectoryOf(":overworld"));
        assertThrows(IllegalArgumentException.class,
                () -> RegionBackupPlan.dimensionDirectoryOf(null));
    }

    // ---------------------------------------------------------- touched-file math

    @Test
    void touchedFilesUseArithmeticRegionShiftsForNegativeCoordinates() {
        List<ChunkPos> chunks = Arrays.asList(
                new ChunkPos(0, 0),      // region  0, 0
                new ChunkPos(31, 31),    // region  0, 0
                new ChunkPos(32, -1),    // region  1,-1
                new ChunkPos(-1, -1),    // region -1,-1
                new ChunkPos(-32, -32),  // region -1,-1
                new ChunkPos(-33, -34)); // region -2,-2

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld", chunks,
                new ArrayList<ChunkPos>());

        assertEquals(Arrays.asList(
                "region/r.-1.-1.mca",
                "region/r.-2.-2.mca",
                "region/r.0.0.mca",
                "region/r.1.-1.mca"), plan.relativePaths());
        assertEquals("", plan.dimensionDirectory());
    }

    @Test
    void entityChunksAddTheEntitiesRegionFileAndDimensionPrefix() {
        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:the_nether",
                Arrays.asList(new ChunkPos(-32, 33)),
                Arrays.asList(new ChunkPos(-32, 33)));

        assertEquals(Arrays.asList(
                "DIM-1/entities/r.-1.1.mca",
                "DIM-1/region/r.-1.1.mca"), plan.relativePaths());
        assertEquals("DIM-1", plan.dimensionDirectory());
    }

    @Test
    void planDirectoriesSitUnderTheWorldRoot() {
        RegionBackupPlan overworld = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());
        assertEquals(temp.resolve("region"), overworld.regionDirectory(temp));
        assertEquals(temp.resolve("entities"), overworld.entitiesDirectory(temp));

        RegionBackupPlan nether = RegionBackupPlan.of("minecraft:the_nether",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());
        assertEquals(temp.resolve("DIM-1").resolve("region"), nether.regionDirectory(temp));
    }

    @Test
    void backupDirectoryNameIsTheDocumentedTimestampFormat() {
        assertEquals("region-backup-20261216-153000",
                RegionBackupPlan.backupDirectoryName(FIXED));
        assertEquals("region-backup-20260101-000005",
                RegionBackupPlan.backupDirectoryName(LocalDateTime.of(2026, 1, 1, 0, 0, 5)));
    }

    // --------------------------------------------------------------------- backup

    @Test
    void backupCopiesEveryTouchedFileVerifiesItAndWritesTheManifest() throws IOException {
        Path world = temp.resolve("world");
        byte[] chunkRegion = bytes("original chunk region bytes");
        byte[] negativeRegion = bytes("original negative region bytes");
        byte[] unrelated = bytes("a region the import does not touch");
        write(world.resolve("region/r.0.0.mca"), chunkRegion);
        write(world.resolve("region/r.-1.-1.mca"), negativeRegion);
        write(world.resolve("region/r.9.9.mca"), unrelated);

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0), new ChunkPos(-1, -1)),
                Arrays.asList(new ChunkPos(0, 0), new ChunkPos(-1, -1)));
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));

        Backup backup = plan.backup(world, backupDir, FIXED);

        assertArrayEquals(chunkRegion, read(backupDir.resolve("region/r.0.0.mca")));
        assertArrayEquals(negativeRegion, read(backupDir.resolve("region/r.-1.-1.mca")));
        assertFalse(Files.exists(backupDir.resolve("region/r.9.9.mca")),
                "a region file the import does not touch must not be copied");

        Manifest manifest = backup.manifest();
        assertEquals(1, manifest.formatVersion());
        assertEquals("2026-12-16T15:30:00", manifest.created());
        assertEquals("minecraft:overworld", manifest.dimension());
        assertEquals(4, manifest.entries().size());
        assertEquals(2, manifest.presentCount());
        assertEquals(2, manifest.absentCount());

        String text = new String(read(backupDir.resolve(RegionBackupPlan.MANIFEST_FILE)),
                StandardCharsets.UTF_8);
        assertTrue(text.startsWith("# Chunk Porter region backup"), text);
        assertTrue(text.contains("format=1\n"), text);
        assertTrue(text.contains("created=2026-12-16T15:30:00\n"), text);
        assertTrue(text.contains("dimension=minecraft:overworld\n"), text);
        assertTrue(text.contains("entries=4\n"), text);
        assertTrue(text.contains("absent entities/r.0.0.mca\n"), text);
        assertTrue(text.contains("absent entities/r.-1.-1.mca\n"), text);
        assertTrue(text.contains(sha256(chunkRegion) + " " + chunkRegion.length
                + " region/r.0.0.mca\n"), text);
        assertEquals(text, manifest.text(), "the written manifest is the built one");
    }

    @Test
    void backupRefusesToReuseAnExistingBackupDirectory() throws IOException {
        Path world = temp.resolve("world");
        write(world.resolve("region/r.0.0.mca"), bytes("region"));
        Path backupDir = world.resolve("region-backup-20261216-153000");
        write(backupDir.resolve("region/r.0.0.mca"), bytes("an older backup"));

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());

        BackupException failure = assertThrows(BackupException.class,
                () -> plan.backup(world, backupDir, FIXED));
        assertTrue(failure.getMessage().contains("refusing to reuse"), failure.getMessage());
        assertArrayEquals(bytes("an older backup"),
                read(backupDir.resolve("region/r.0.0.mca")),
                "the older backup must stay untouched");
    }

    @Test
    void aFailingCopyAbortsTheWholeImportAndLeavesNoBackup() throws IOException {
        Path world = temp.resolve("world");
        byte[] first = bytes("first region file");
        byte[] second = bytes("second region file");
        write(world.resolve("region/r.0.0.mca"), first);
        write(world.resolve("region/r.1.1.mca"), second);

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0), new ChunkPos(32, 33)),
                new ArrayList<ChunkPos>());
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));

        // The second copy fails, as a full disk or a locked file would.
        BackupIo failing = new FailingIo(NioBackupIo.INSTANCE, 2, FailureMode.COPY);
        BackupException failure = assertThrows(BackupException.class,
                () -> plan.backup(world, backupDir, failing, FIXED));

        assertTrue(failure.getMessage().contains("import aborted, no region file was touched"),
                failure.getMessage());
        assertFalse(Files.exists(backupDir), "a half-written backup must be removed again");
        assertArrayEquals(first, read(world.resolve("region/r.0.0.mca")));
        assertArrayEquals(second, read(world.resolve("region/r.1.1.mca")));
    }

    @Test
    void aCopyThatDoesNotReadBackIdenticallyAbortsTheImport() throws IOException {
        Path world = temp.resolve("world");
        byte[] original = bytes("region file whose backup gets corrupted");
        write(world.resolve("region/r.0.0.mca"), original);

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));

        BackupIo corrupting = new FailingIo(NioBackupIo.INSTANCE, 1, FailureMode.CORRUPT_COPY);
        BackupException failure = assertThrows(BackupException.class,
                () -> plan.backup(world, backupDir, corrupting, FIXED));

        assertTrue(failure.getMessage().contains("backup verification failed"),
                failure.getMessage());
        assertFalse(Files.exists(backupDir));
        assertArrayEquals(original, read(world.resolve("region/r.0.0.mca")),
                "the original is never modified by a failed backup");
    }

    @Test
    void anIOErrorWhileReadingTheSourceIsWrappedAsAnAbort() throws IOException {
        Path world = temp.resolve("world");
        write(world.resolve("region/r.0.0.mca"), bytes("region"));
        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));

        BackupIo failing = new FailingIo(NioBackupIo.INSTANCE, 1, FailureMode.HASH);
        BackupException failure = assertThrows(BackupException.class,
                () -> plan.backup(world, backupDir, failing, FIXED));
        assertTrue(failure.getMessage().contains("backup into"), failure.getMessage());
        assertFalse(Files.exists(backupDir));
    }

    // ------------------------------------------------------------------- rollback

    @Test
    void rollbackRestoresFilesByteForByteAndDeletesFilesTheImportCreated() throws IOException {
        Path world = temp.resolve("world");
        byte[] chunkRegion = bytes("chunk region before the import");
        byte[] negativeRegion = bytes("negative region before the import");
        byte[] unrelated = bytes("untouched region");
        write(world.resolve("region/r.0.0.mca"), chunkRegion);
        write(world.resolve("region/r.-1.-1.mca"), negativeRegion);
        write(world.resolve("region/r.9.9.mca"), unrelated);

        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0), new ChunkPos(-1, -1)),
                Arrays.asList(new ChunkPos(0, 0)));
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));
        Backup backup = plan.backup(world, backupDir, FIXED);

        // Simulate the offline rewrite: change the overwritten file, create the one that
        // did not exist, leave the untouched region alone.
        write(world.resolve("region/r.0.0.mca"), bytes("imported chunk data"));
        write(world.resolve("entities/r.0.0.mca"), bytes("imported entity data"));

        RollbackResult result = RegionBackupPlan.rollback(world, backup.directory());

        assertEquals(2, result.restoredFiles());
        assertEquals(1, result.removedFiles());
        assertArrayEquals(chunkRegion, read(world.resolve("region/r.0.0.mca")));
        assertArrayEquals(negativeRegion, read(world.resolve("region/r.-1.-1.mca")));
        assertArrayEquals(unrelated, read(world.resolve("region/r.9.9.mca")));
        assertFalse(Files.exists(world.resolve("entities/r.0.0.mca")),
                "the entity file the import created must be removed again");
        assertTrue(Files.isDirectory(backupDir), "a backup is never deleted automatically");
        assertTrue(Files.isRegularFile(backupDir.resolve(RegionBackupPlan.MANIFEST_FILE)));
        assertEquals(backup.manifest().text(), result.manifest().text());
    }

    @Test
    void rollbackRefusesADirectoryWithoutManifest() {
        Path world = temp.resolve("world");
        Path notABackup = temp.resolve("not-a-backup");
        BackupException failure = assertThrows(BackupException.class,
                () -> RegionBackupPlan.rollback(world, notABackup));
        assertTrue(failure.getMessage().contains("not a Chunk Porter backup"),
                failure.getMessage());
    }

    @Test
    void rollbackFailsLoudlyWhenABackupCopyNoLongerMatchesTheManifest() throws IOException {
        Path world = temp.resolve("world");
        write(world.resolve("region/r.0.0.mca"), bytes("region"));
        RegionBackupPlan plan = RegionBackupPlan.of("minecraft:overworld",
                Arrays.asList(new ChunkPos(0, 0)), new ArrayList<ChunkPos>());
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));
        plan.backup(world, backupDir, FIXED);

        // Someone edited the backup, or the disk rotted.
        write(backupDir.resolve("region/r.0.0.mca"), bytes("tampered"));

        BackupException failure = assertThrows(BackupException.class,
                () -> RegionBackupPlan.rollback(world, backupDir));
        assertTrue(failure.getMessage().contains("rollback verification failed"),
                failure.getMessage());
    }

    // ------------------------------------------------------------------- manifest

    @Test
    void manifestTextRoundTripsThroughTheParser() throws IOException {
        Manifest built = new Manifest(1, "2026-12-16T15:30:00", "minecraft:the_nether",
                "C:/saves/world", Arrays.asList(
                        Entry.present("DIM-1/region/r.0.0.mca", 123L, repeat('a', 64)),
                        Entry.absent("DIM-1/entities/r.0.0.mca")));

        Manifest parsed = RegionBackupPlan.parseManifest(built.text());

        assertEquals(built.formatVersion(), parsed.formatVersion());
        assertEquals(built.created(), parsed.created());
        assertEquals(built.dimension(), parsed.dimension());
        assertEquals(built.world(), parsed.world());
        assertEquals(2, parsed.entries().size());
        assertEquals("DIM-1/region/r.0.0.mca", parsed.entries().get(0).relativePath());
        assertTrue(parsed.entries().get(0).present());
        assertEquals(123L, parsed.entries().get(0).size());
        assertEquals(repeat('a', 64), parsed.entries().get(0).sha256());
        assertFalse(parsed.entries().get(1).present());
        assertEquals(built.text(), parsed.text());
    }

    @Test
    void malformedManifestsAreRejected() {
        assertThrows(BackupException.class, () -> RegionBackupPlan.parseManifest(""));
        assertThrows(BackupException.class, () -> RegionBackupPlan.parseManifest(
                "format=1\nnot a manifest line\n"));
        assertThrows(BackupException.class, () -> RegionBackupPlan.parseManifest(
                "format=1\naaaaaaaa 12 region/r.0.0.mca\n"));
        assertThrows(BackupException.class, () -> RegionBackupPlan.parseManifest(
                "format=2\n"));
        assertThrows(BackupException.class, () -> RegionBackupPlan.parseManifest(
                "format=1\nentries=2\n" + repeat('b', 64) + " 1 region/r.0.0.mca\n"));
    }

    // -------------------------------------------------------------------- helpers

    private static String repeat(char value, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(value);
        }
        return out.toString();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void write(Path file, byte[] data) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(file, data);
    }

    private static byte[] read(Path file) throws IOException {
        return Files.readAllBytes(file);
    }

    private static String sha256(byte[] data) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(data);
            StringBuilder out = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                out.append(Character.forDigit((value >> 4) & 0xF, 16));
                out.append(Character.forDigit(value & 0xF, 16));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private enum FailureMode {
        /** Fail the copy operation itself. */
        COPY,
        /** Let the copy succeed but write different bytes into the backup. */
        CORRUPT_COPY,
        /** Fail while hashing the source. */
        HASH
    }

    /** Fails the n-th copy (1-based), or corrupts it, to exercise the abort path. */
    private static final class FailingIo implements BackupIo {

        private final BackupIo delegate;
        private final int failOn;
        private final FailureMode mode;
        private int copies;

        FailingIo(BackupIo delegate, int failOn, FailureMode mode) {
            this.delegate = delegate;
            this.failOn = failOn;
            this.mode = mode;
        }

        @Override
        public boolean exists(Path path) {
            return delegate.exists(path);
        }

        @Override
        public long size(Path path) throws IOException {
            return delegate.size(path);
        }

        @Override
        public String sha256(Path path) throws IOException {
            if (mode == FailureMode.HASH && copies >= failOn - 1
                    && path.toString().contains("region")) {
                throw new IOException("simulated read failure");
            }
            return delegate.sha256(path);
        }

        @Override
        public void copy(Path source, Path target) throws IOException {
            copies++;
            if (copies == failOn) {
                if (mode == FailureMode.COPY) {
                    delegate.copy(source, target);
                    throw new IOException("simulated full disk while copying " + source);
                }
                if (mode == FailureMode.CORRUPT_COPY) {
                    delegate.writeString(target, "corrupted backup copy");
                    return;
                }
            }
            delegate.copy(source, target);
        }

        @Override
        public void createDirectories(Path directory) throws IOException {
            delegate.createDirectories(directory);
        }

        @Override
        public void deleteIfExists(Path path) throws IOException {
            delegate.deleteIfExists(path);
        }

        @Override
        public void deleteTree(Path directory) throws IOException {
            delegate.deleteTree(directory);
        }

        @Override
        public String readString(Path path) throws IOException {
            return delegate.readString(path);
        }

        @Override
        public void writeString(Path path, String text) throws IOException {
            delegate.writeString(path, text);
        }
    }
}
