package com.chunkporter.forge.world;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.imports.BackupIo;
import com.chunkporter.core.imports.NioBackupIo;
import com.chunkporter.core.imports.RegionBackupPlan;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Offline proof of the T14 {@code --into-current} transaction, without a game: a real
 * save layout is built with the production {@link RegionWriterImpl} (real
 * {@code RegionFile} files), the touched files are backed up, the import rewrites them
 * and {@link RegionBackupPlan#rollback} puts the save back byte for byte.
 *
 * <p>Evidence is written to {@code qa/T14/}: {@code backup-tree.txt} (the backup
 * directory and manifest), {@code rollback.txt} (per-file byte compare) and
 * {@code backup-abort.txt} (a failing backup aborts with no region touched). The
 * {@code --at} / {@code --to-origin} / default placement math is asserted here too.</p>
 */
class IntoCurrentOfflineProofTest {

    private static final LocalDateTime FIXED = LocalDateTime.of(2026, 12, 16, 15, 30, 0);

    @TempDir
    Path temp;

    /**
     * A writer with a fixed synthetic biome id table installed. A bare test JVM
     * cannot bootstrap Forge's wrapped builtin biome registry
     * ({@code BuiltinRegistries.BIOME} fails its static init without the game),
     * and the compare only needs an internally consistent name→id mapping, so
     * the table is faked here and shared with the compare helpers via
     * {@link #BIOME_IDS}.
     */
    private static RegionWriterImpl regionWriter() {
        RegionWriterImpl writer = new RegionWriterImpl();
        Map<String, Integer> ids = new TreeMap<String, Integer>();
        ids.put("minecraft:plains", Integer.valueOf(1));
        ids.put("minecraft:desert", Integer.valueOf(2));
        ids.put("minecraft:ocean", Integer.valueOf(3));
        writer.setBiomeIds(ids);
        return writer;
    }

    // -------------------------------------------------- backup, rewrite, rollback

    @Test
    void backupThenRewriteThenRollbackRestoresTheSaveByteForByte() throws Exception {
        Path world = temp.resolve("world");
        int[][] existingChunks = {{0, 0}, {-1, -1}};
        // The save as the player left it: real MCA files written by the T13 writer.
        regionWriter().writeChunks(build(existingChunks, false),
                world.resolve("region"), world.resolve("entities"), 0, 0);
        // A region the import does not touch, to prove the plan is exact.
        regionWriter().writeChunks(build(new int[][] {{96, 96}}, false),
                world.resolve("region"), world.resolve("entities"), 0, 0);

        Map<String, byte[]> before = snapshot(world, null);

        // The import: the same two chunks, now carrying a chest and an entity at (0,0).
        CportContainer incoming = build(existingChunks, true);
        IntoCurrentImporter.Targets targets = IntoCurrentImporter.planFor(incoming, false, 0, 0,
                false);
        assertEquals(Arrays.asList("entities/r.0.0.mca", "region/r.-1.-1.mca",
                        "region/r.0.0.mca"), targets.backupPlan().relativePaths(),
                "exactly the files the rewritten chunks live in");
        assertEquals(1, targets.entityChunks().size());
        assertEquals(0, targets.shiftX());
        assertEquals(0, targets.shiftZ());

        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));
        RegionBackupPlan.Backup backup = targets.backupPlan().backup(world, backupDir, FIXED);
        assertEquals(2, backup.manifest().presentCount());
        assertEquals(1, backup.manifest().absentCount(),
                "entities/r.0.0.mca did not exist before the import");
        writeQa("backup-tree.txt", backupTree(world, backup));

        // The offline rewrite the importer runs.
        regionWriter().writeChunks(incoming, targets.backupPlan().regionDirectory(world),
                targets.backupPlan().entitiesDirectory(world),
                targets.shiftX(), targets.shiftZ());

        assertNotEquals(0, Arrays.compare(before.get("region/r.0.0.mca"),
                        read(world.resolve("region/r.0.0.mca"))),
                "the imported chunk data must change the region file");
        assertTrue(Files.isRegularFile(world.resolve("entities/r.0.0.mca")),
                "the imported entities must create an entities region file");
        assertArrayEquals(before.get("region/r.3.3.mca"),
                read(world.resolve("region/r.3.3.mca")),
                "an unrelated region file must not be rewritten");

        RegionBackupPlan.RollbackResult result = IntoCurrentImporter.rollback(world, backupDir);

        assertEquals(2, result.restoredFiles());
        assertEquals(1, result.removedFiles());
        List<String> lines = new ArrayList<String>();
        lines.add("Chunk Porter T14 rollback proof (offline, real RegionFile files)");
        lines.add("world: " + world);
        lines.add("backup: " + backupDir);
        lines.add("restored files: " + result.restoredFiles() + ", removed files: "
                + result.removedFiles());
        boolean allEqual = true;
        for (Map.Entry<String, byte[]> entry : before.entrySet()) {
            byte[] now = read(world.resolve(entry.getKey()));
            boolean equal = Arrays.equals(entry.getValue(), now);
            allEqual &= equal;
            lines.add((equal ? "IDENTICAL " : "DIFFERS   ") + entry.getKey()
                    + " (" + now.length + " bytes, sha256 " + sha256(now) + ")");
        }
        boolean entityGone = !Files.exists(world.resolve("entities/r.0.0.mca"));
        lines.add("entity file created by the import removed again: " + entityGone);
        lines.add("RESULT: " + (allEqual && entityGone
                ? "PASS - every pre-import file is byte-for-byte identical again"
                : "FAIL"));
        writeQa("rollback.txt", lines);

        assertTrue(allEqual, "every pre-import file must be restored byte for byte");
        assertFalse(Files.exists(world.resolve("entities/r.0.0.mca")),
                "a file the import created must be removed by the rollback");
        assertTrue(Files.isRegularFile(backupDir.resolve(RegionBackupPlan.MANIFEST_FILE)),
                "the backup stays on disk for manual recovery");
    }

    // -------------------------------------------------------- backup abort path

    @Test
    void aFailingBackupAbortsBeforeAnyRegionFileIsTouched() throws Exception {
        Path world = temp.resolve("world");
        int[][] chunks = {{0, 0}, {-1, -1}};
        regionWriter().writeChunks(build(chunks, false), world.resolve("region"),
                world.resolve("entities"), 0, 0);
        Map<String, byte[]> before = snapshot(world, null);

        CportContainer incoming = build(chunks, true);
        IntoCurrentImporter.Targets targets = IntoCurrentImporter.planFor(incoming, false, 0, 0,
                false);
        Path backupDir = world.resolve(RegionBackupPlan.backupDirectoryName(FIXED));

        // A full disk on the second copy: the import must not start at all.
        int[] copies = {0};
        BackupIo failing = new FailingCopyIo(NioBackupIo.INSTANCE, copies, 2);
        RegionBackupPlan.BackupException failure = assertThrows(
                RegionBackupPlan.BackupException.class,
                () -> targets.backupPlan().backup(world, backupDir, failing, FIXED));

        assertFalse(Files.exists(backupDir), "no half-written backup may stay behind");
        boolean unchanged = true;
        for (Map.Entry<String, byte[]> entry : before.entrySet()) {
            unchanged &= Arrays.equals(entry.getValue(), read(world.resolve(entry.getKey())));
        }
        assertTrue(unchanged, "no region or entities file may change when the backup fails");
        assertFalse(Files.exists(world.resolve("entities")),
                "the import must not have created an entities directory");

        List<String> lines = new ArrayList<String>();
        lines.add("Chunk Porter T14 backup-abort proof (offline, simulated full disk)");
        lines.add("world: " + world);
        lines.add("backup attempt: " + backupDir);
        lines.add("simulated failure: IOException on the 2nd of "
                + targets.backupPlan().relativePaths().size() + " copies");
        lines.add("exception: " + failure.getClass().getName());
        lines.add("message: " + failure.getMessage());
        lines.add("backup directory exists: " + Files.exists(backupDir));
        lines.add("entities directory exists: " + Files.exists(world.resolve("entities")));
        lines.add("every pre-import file unchanged: " + unchanged);
        lines.add("RESULT: PASS - backup failure aborts the import, no region file touched");
        writeQa("backup-abort.txt", lines);
        assertTrue(failure.getMessage().contains("import aborted, no region file was touched"),
                failure.getMessage());
    }

    // -------------------------------------------------------------- placement

    @Test
    void atPlacesTheImportedRangeMinCornerAtTheBlockPosition() throws Exception {
        CportContainer container = build(new int[][] {{0, 0}, {-1, -1}}, false);

        IntoCurrentImporter.Targets plain = IntoCurrentImporter.planFor(container, false, 0, 0,
                false);
        assertEquals(0, plain.shiftX(), "no flag keeps the source coordinates");
        assertEquals(0, plain.shiftZ());
        assertEquals(new ChunkPos(0, 0), plain.chunks().get(0));

        // The range's min corner is chunk (-1,-1); --at 100 -50 wants that corner at
        // block (100,-50), so it must land in chunk (6,-4) = blocks 96..111 / -64..-49.
        IntoCurrentImporter.Targets at = IntoCurrentImporter.planFor(container, true, 100, -50,
                false);
        assertEquals(7, at.shiftX(), "floor(100/16) - (-1)");
        assertEquals(-3, at.shiftZ(), "floor(-50/16) - (-1)");
        assertEquals(new ChunkPos(7, -3), at.chunks().get(0));
        assertEquals(new ChunkPos(6, -4), at.chunks().get(1));
        assertEquals(Math.floorDiv(100, 16), at.chunks().get(1).chunkX(),
                "the min corner chunk is the chunk that holds block 100");
        assertEquals(Math.floorDiv(-50, 16), at.chunks().get(1).chunkZ(),
                "the min corner chunk is the chunk that holds block -50");

        // --to-origin puts the same min corner at block (0,0).
        IntoCurrentImporter.Targets origin = IntoCurrentImporter.planFor(container, false, 0, 0,
                true);
        assertEquals(1, origin.shiftX(), "min corner chunk (-1,-1) moves to (0,0)");
        assertEquals(1, origin.shiftZ());
        assertEquals(new ChunkPos(1, 1), origin.chunks().get(0));
        assertEquals(new ChunkPos(0, 0), origin.chunks().get(1));

        List<String> lines = new ArrayList<String>();
        lines.add("Chunk Porter T14 placement math");
        lines.add("no flag : shift " + plain.shiftX() + "," + plain.shiftZ()
                + " -> chunks " + plain.chunks());
        lines.add("--at 100 -50 : shift " + at.shiftX() + "," + at.shiftZ()
                + " -> chunks " + at.chunks() + " (min corner block "
                + (Math.floorDiv(100, 16) * 16) + "," + (Math.floorDiv(-50, 16) * 16) + ")");
        lines.add("--to-origin : shift " + origin.shiftX() + "," + origin.shiftZ()
                + " -> chunks " + origin.chunks());
        writeQa("placement.txt", lines);
    }

    // ---------------------------------------------------------------- fixtures

    /** Three-section canonical chunks; {@code withContent} adds a chest and a zombie. */
    private static CportContainer build(int[][] positions, boolean withContent) throws Exception {
        CportHeader header = CportHeader.radius("1.18.2", "forge-40.3.11",
                ModFingerprint.of(List.of("chunkporter@1.0.0-alpha.1")),
                T13Fixtures.DIMENSION, 0, 0, 1, CportHeader.COORD_MODE_ORIGINAL);
        CportContainer container = new CportContainer(header);
        for (int[] position : positions) {
            NbtCompound data = T13Fixtures.syntheticChunk(position[0], position[1]);
            if (withContent && position[0] == 0 && position[1] == 0) {
                NbtList blockEntities = new NbtList();
                NbtCompound chest = new NbtCompound();
                chest.put("id", new NbtString("minecraft:chest"));
                chest.put("x", new NbtInt(3));
                chest.put("y", new NbtInt(-63));
                chest.put("z", new NbtInt(4));
                blockEntities.add(chest);
                data.put("block_entities", blockEntities);

                NbtList entities = new NbtList();
                entities.add(T13Fixtures.entity("44444444-4444-4444-4444-444444444444",
                        1.5D, -62.0D, 2.5D));
                data.put("Entities", entities);
            }
            container.add(new ChunkEntry(position[0], position[1], data));
        }
        return container;
    }

    /** Every file under {@code world} (except {@code exclude}) as relative path -> bytes. */
    private static Map<String, byte[]> snapshot(Path world, Path exclude) throws IOException {
        Map<String, byte[]> files = new TreeMap<String, byte[]>();
        try (java.util.stream.Stream<Path> walk = Files.walk(world)) {
            walk.filter(Files::isRegularFile).forEach(path -> {
                if (exclude != null && path.startsWith(exclude)) {
                    return;
                }
                try {
                    files.put(world.relativize(path).toString().replace('\\', '/'),
                            Files.readAllBytes(path));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        return files;
    }

    private static List<String> backupTree(Path world, RegionBackupPlan.Backup backup)
            throws IOException {
        List<String> lines = new ArrayList<String>();
        lines.add("Chunk Porter T14 backup tree (offline proof)");
        lines.add("world: " + world);
        lines.add("backup: " + backup.directory());
        lines.add("touched files: " + backup.manifest().entries().size() + " ("
                + backup.manifest().presentCount() + " backed up, "
                + backup.manifest().absentCount() + " created by the import)");
        lines.add("");
        lines.add("backup directory tree:");
        try (java.util.stream.Stream<Path> walk = Files.walk(backup.directory())) {
            List<Path> paths = new ArrayList<Path>();
            walk.forEach(paths::add);
            paths.sort(null);
            for (Path path : paths) {
                String relative = backup.directory().relativize(path).toString()
                        .replace('\\', '/');
                if (relative.isEmpty()) {
                    lines.add("  . (backup root)");
                } else if (Files.isDirectory(path)) {
                    lines.add("  " + relative + "/");
                } else {
                    lines.add("  " + relative + "  " + Files.size(path) + " bytes");
                }
            }
        }
        lines.add("");
        lines.add("manifest.txt:");
        for (String line : backup.manifest().text().split("\n")) {
            lines.add("  " + line);
        }
        return lines;
    }

    private static byte[] read(Path file) throws IOException {
        return Files.readAllBytes(file);
    }

    private static String sha256(byte[] data) throws Exception {
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder out = new StringBuilder();
        for (byte value : hash) {
            out.append(Character.forDigit((value >> 4) & 0xF, 16));
            out.append(Character.forDigit(value & 0xF, 16));
        }
        return out.toString();
    }

    private static Path qaDir() throws IOException {
        String configured = System.getProperty("chunkporter.t14QaDir");
        Path dir = configured != null ? Paths.get(configured) : Paths.get("..", "qa", "T14");
        Files.createDirectories(dir);
        return dir;
    }

    private static void writeQa(String name, List<String> lines) throws IOException {
        Files.write(qaDir().resolve(name), lines, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Fails the n-th copy, like a full disk would. */
    private static final class FailingCopyIo implements BackupIo {

        private final BackupIo delegate;
        private final int[] copies;
        private final int failOn;

        FailingCopyIo(BackupIo delegate, int[] copies, int failOn) {
            this.delegate = delegate;
            this.copies = copies;
            this.failOn = failOn;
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
            return delegate.sha256(path);
        }

        @Override
        public void copy(Path source, Path target) throws IOException {
            copies[0]++;
            delegate.copy(source, target);
            if (copies[0] == failOn) {
                throw new IOException("simulated full disk while copying " + source);
            }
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
