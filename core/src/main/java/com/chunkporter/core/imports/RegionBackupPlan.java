package com.chunkporter.core.imports;

import com.chunkporter.core.geometry.ChunkPos;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The mandatory backup step of {@code /chunkporter import ... --into-current}
 * (T14), plus the rollback that undoes an import.
 *
 * <p>Plain Java, no Minecraft classes: the save layout (which directory belongs to
 * which dimension, which region file a chunk lives in) is the same on every loader,
 * so the whole "what will this import touch, and can I undo it?" decision lives
 * here and is unit tested without a game.</p>
 *
 * <h2>Which files a range touches</h2>
 *
 * <p>Every target chunk lives in {@code <dimension>/region/r.<cx>>5>.<cz>>5>.mca};
 * a chunk that carries entities also writes {@code <dimension>/entities/} with the
 * same region coordinates. Region coordinates use an arithmetic shift, so negative
 * chunks stay negative ({@code -1 >> 5 == -1}, {@code -33 >> 5 == -2}) - the same
 * floor division vanilla's {@code RegionFileStorage} uses.</p>
 *
 * <p>The dimension directory is vanilla's storage layout: the overworld is the world
 * root, the nether is {@code DIM-1}, the end is {@code DIM1} and every other
 * dimension is {@code dimensions/<namespace>/<path>} (see
 * {@code DimensionType#getStorageFolder}).</p>
 *
 * <h2>Why the backup is mandatory and verified</h2>
 *
 * <p>The import rewrites live save data in place. {@link #backup} copies every file
 * the plan touches into {@code <world>/region-backup-<yyyyMMdd-HHmmss>/}, preserving
 * relative names, then re-reads every copy and compares both size and SHA-256 with
 * the original. One mismatch - or any IO error - deletes the half-written backup
 * directory and throws {@link BackupException}, so the caller aborts with
 * <em>no</em> region file modified. Files the plan touches that do not exist yet are
 * recorded as {@code absent}: the import may create them, and {@link #rollback}
 * removes them again so the save is byte-for-byte what it was.</p>
 *
 * <p>A backup directory is never reused and never deleted by the import; the
 * manifest is written last, so a backup directory that contains
 * {@value #MANIFEST_FILE} is a complete one.</p>
 */
public final class RegionBackupPlan {

    /** Manifest format version written by this revision. */
    public static final int MANIFEST_VERSION = 1;

    /** Name of the manifest inside the backup directory; written last. */
    public static final String MANIFEST_FILE = "manifest.txt";

    /** Directory name prefix of a backup, followed by {@code yyyyMMdd-HHmmss}. */
    public static final String BACKUP_PREFIX = "region-backup-";

    /** Vanilla region file name prefix/suffix: {@code r.<regionX>.<regionZ>.mca}. */
    public static final String REGION_DIRECTORY = "region";

    /** 1.17+ entity data lives in its own region directory next to {@code region/}. */
    public static final String ENTITIES_DIRECTORY = "entities";

    /** Chunks per region axis; a region holds {@code 32x32} chunk columns. */
    public static final int REGION_SHIFT = 5;

    private static final DateTimeFormatter BACKUP_STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT);

    private static final DateTimeFormatter CREATED_STAMP = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final String dimensionId;
    private final String dimensionDirectory;
    private final List<String> relativePaths;

    private RegionBackupPlan(String dimensionId, String dimensionDirectory,
                             List<String> relativePaths) {
        this.dimensionId = dimensionId;
        this.dimensionDirectory = dimensionDirectory;
        this.relativePaths = Collections.unmodifiableList(relativePaths);
    }

    // ------------------------------------------------------------------- factory

    /**
     * Builds the plan for one import.
     *
     * @param dimensionId namespaced dimension id from the {@code .cport} header
     * @param chunkData   every target chunk position (each touches a {@code region/} file)
     * @param chunkEntity target chunks that carry entities (each also touches an
     *                    {@code entities/} file)
     */
    public static RegionBackupPlan of(String dimensionId, Collection<ChunkPos> chunkData,
                                      Collection<ChunkPos> chunkEntity) {
        String directory = dimensionDirectoryOf(dimensionId);
        Set<String> paths = new TreeSet<String>();
        for (ChunkPos position : chunkData) {
            paths.add(join(directory, REGION_DIRECTORY + "/" + regionFileName(position)));
        }
        for (ChunkPos position : chunkEntity) {
            paths.add(join(directory, ENTITIES_DIRECTORY + "/" + regionFileName(position)));
        }
        return new RegionBackupPlan(dimensionId, directory,
                new ArrayList<String>(paths));
    }

    /**
     * Vanilla's save sub-directory for a dimension id, relative to the world root:
     * {@code ""} (overworld), {@code DIM-1}, {@code DIM1} or
     * {@code dimensions/<namespace>/<path>}.
     *
     * @throws IllegalArgumentException when the id is not {@code namespace:path}
     */
    public static String dimensionDirectoryOf(String dimensionId) {
        if (dimensionId == null || dimensionId.isEmpty()) {
            throw new IllegalArgumentException("dimension id must not be empty");
        }
        int colon = dimensionId.indexOf(':');
        if (colon <= 0 || colon == dimensionId.length() - 1) {
            throw new IllegalArgumentException("dimension id must be namespace:path, got '"
                    + dimensionId + "'");
        }
        String namespace = dimensionId.substring(0, colon);
        String path = dimensionId.substring(colon + 1);
        if ("minecraft".equals(namespace)) {
            if ("overworld".equals(path)) {
                return "";
            }
            if ("the_nether".equals(path)) {
                return "DIM-1";
            }
            if ("the_end".equals(path)) {
                return "DIM1";
            }
        }
        return "dimensions/" + namespace + "/" + path;
    }

    /** The region file a chunk column lives in: {@code r.<chunkX>>5>.<chunkZ>>5>.mca}. */
    public static String regionFileName(ChunkPos position) {
        return "r." + (position.chunkX() >> REGION_SHIFT)
                + "." + (position.chunkZ() >> REGION_SHIFT) + ".mca";
    }

    /** {@code region-backup-<yyyyMMdd-HHmmss>}, e.g. {@code region-backup-20261216-153000}. */
    public static String backupDirectoryName(LocalDateTime timestamp) {
        if (timestamp == null) {
            throw new IllegalArgumentException("timestamp must not be null");
        }
        return BACKUP_PREFIX + BACKUP_STAMP.format(timestamp);
    }

    // -------------------------------------------------------------------- queries

    /** Namespaced dimension id this plan was built for. */
    public String dimensionId() {
        return dimensionId;
    }

    /** Dimension directory relative to the world root; {@code ""} for the overworld. */
    public String dimensionDirectory() {
        return dimensionDirectory;
    }

    /**
     * Every file the import will touch, as a '/'-separated path relative to the world
     * root, sorted. This is exactly what gets backed up.
     */
    public List<String> relativePaths() {
        return relativePaths;
    }

    /** {@code region/} (or {@code DIM-1/region/}) directory of this dimension. */
    public Path regionDirectory(Path worldDir) {
        return resolve(worldDir, join(dimensionDirectory, REGION_DIRECTORY));
    }

    /** {@code entities/} (or {@code DIM-1/entities/}) directory of this dimension. */
    public Path entitiesDirectory(Path worldDir) {
        return resolve(worldDir, join(dimensionDirectory, ENTITIES_DIRECTORY));
    }

    // --------------------------------------------------------------------- backup

    /** {@link #backup(Path, Path, BackupIo, LocalDateTime)} on the real file system. */
    public Backup backup(Path worldDir, Path backupDir, LocalDateTime created)
            throws IOException {
        return backup(worldDir, backupDir, NioBackupIo.INSTANCE, created);
    }

    /**
     * Copies every touched file into {@code backupDir} and verifies each copy.
     *
     * <p>The manifest is written last. On any failure the backup directory is removed
     * again and {@link BackupException} is thrown: the caller must abort the import,
     * and because nothing else was written yet, no region file has changed.</p>
     *
     * @throws BackupException when the directory is not free, the world is missing, a
     *                         copy fails or a copy does not read back identically
     */
    public Backup backup(Path worldDir, Path backupDir, BackupIo io, LocalDateTime created)
            throws IOException {
        if (worldDir == null || backupDir == null) {
            throw new IllegalArgumentException("worldDir and backupDir must not be null");
        }
        if (io.exists(backupDir)) {
            throw new BackupException("refusing to reuse the existing backup directory "
                    + backupDir + " - move it away first; import aborted, no region file was"
                    + " touched");
        }
        if (!io.exists(worldDir)) {
            throw new BackupException("world directory does not exist: " + worldDir);
        }
        boolean started = false;
        try {
            io.createDirectories(backupDir);
            started = true;
            List<Entry> entries = new ArrayList<Entry>();
            for (String relative : relativePaths) {
                Path source = resolve(worldDir, relative);
                if (!io.exists(source)) {
                    entries.add(Entry.absent(relative));
                    continue;
                }
                long size = io.size(source);
                String hash = io.sha256(source);
                Path target = resolve(backupDir, relative);
                Path parent = target.getParent();
                if (parent != null) {
                    io.createDirectories(parent);
                }
                io.copy(source, target);
                long copiedSize = io.size(target);
                String copiedHash = io.sha256(target);
                if (copiedSize != size || !hash.equals(copiedHash)) {
                    throw new BackupException("backup verification failed for " + relative
                            + " (source " + size + " bytes " + hash + ", copy " + copiedSize
                            + " bytes " + copiedHash + ") - import aborted, no region file was"
                            + " touched");
                }
                entries.add(Entry.present(relative, size, hash));
            }
            Manifest manifest = new Manifest(MANIFEST_VERSION,
                    CREATED_STAMP.format(created == null ? LocalDateTime.now() : created),
                    dimensionId, worldDir.toAbsolutePath().toString(), entries);
            io.writeString(resolve(backupDir, MANIFEST_FILE), manifest.text());
            return new Backup(backupDir, manifest);
        } catch (IOException e) {
            if (started) {
                deleteQuietly(io, backupDir);
            }
            if (e instanceof BackupException) {
                throw e;
            }
            throw new BackupException("backup into " + backupDir + " failed: " + e.getMessage()
                    + " - import aborted, no region file was touched", e);
        }
    }

    // ------------------------------------------------------------------- rollback

    /** {@link #rollback(Path, Path, BackupIo)} on the real file system. */
    public static RollbackResult rollback(Path worldDir, Path backupDir) throws IOException {
        return rollback(worldDir, backupDir, NioBackupIo.INSTANCE);
    }

    /**
     * Restores a backup: every recorded file is copied back over {@code worldDir} and
     * verified against the manifest hash, and every recorded {@code absent} file is
     * deleted again. Leaves the backup directory itself in place (backups are never
     * deleted automatically).
     *
     * @throws BackupException when {@code backupDir} carries no manifest, a manifest
     *                         line is malformed, or a restored file does not read back
     *                         with the recorded size and hash
     */
    public static RollbackResult rollback(Path worldDir, Path backupDir, BackupIo io)
            throws IOException {
        if (worldDir == null || backupDir == null) {
            throw new IllegalArgumentException("worldDir and backupDir must not be null");
        }
        Path manifestFile = resolve(backupDir, MANIFEST_FILE);
        if (!io.exists(manifestFile)) {
            throw new BackupException("not a Chunk Porter backup (no " + MANIFEST_FILE + "): "
                    + backupDir);
        }
        Manifest manifest = parseManifest(io.readString(manifestFile));
        int restored = 0;
        int removed = 0;
        for (Entry entry : manifest.entries()) {
            Path target = resolve(worldDir, entry.relativePath());
            if (!entry.present()) {
                if (io.exists(target)) {
                    io.deleteIfExists(target);
                    removed++;
                }
                continue;
            }
            Path source = resolve(backupDir, entry.relativePath());
            if (!io.exists(source)) {
                throw new BackupException("backup is incomplete, missing " + source);
            }
            Path parent = target.getParent();
            if (parent != null) {
                io.createDirectories(parent);
            }
            io.copy(source, target);
            long size = io.size(target);
            String hash = io.sha256(target);
            if (size != entry.size() || !hash.equals(entry.sha256())) {
                throw new BackupException("rollback verification failed for "
                        + entry.relativePath() + " (expected " + entry.size() + " bytes "
                        + entry.sha256() + ", read " + size + " bytes " + hash + ")");
            }
            restored++;
        }
        return new RollbackResult(manifest, restored, removed);
    }

    // ------------------------------------------------------------------- manifest

    /**
     * Parses a manifest. Unknown {@code key=value} lines are ignored so the format can
     * grow; entry lines must be well formed.
     *
     * @throws BackupException on a malformed or future-format manifest
     */
    public static Manifest parseManifest(String text) throws BackupException {
        if (text == null) {
            throw new BackupException("manifest is empty");
        }
        int format = 0;
        String created = "";
        String dimension = "";
        String world = "";
        int declared = -1;
        List<Entry> entries = new ArrayList<Entry>();
        for (String raw : text.split("\n")) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (line.trim().isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("format=")) {
                format = parseInt(line.substring("format=".length()), line);
                continue;
            }
            if (line.startsWith("created=")) {
                created = line.substring("created=".length());
                continue;
            }
            if (line.startsWith("dimension=")) {
                dimension = line.substring("dimension=".length());
                continue;
            }
            if (line.startsWith("world=")) {
                world = line.substring("world=".length());
                continue;
            }
            if (line.startsWith("entries=")) {
                declared = parseInt(line.substring("entries=".length()), line);
                continue;
            }
            if (line.startsWith("absent ")) {
                entries.add(Entry.absent(line.substring("absent ".length()).trim()));
                continue;
            }
            int firstSpace = line.indexOf(' ');
            int secondSpace = firstSpace < 0 ? -1 : line.indexOf(' ', firstSpace + 1);
            if (firstSpace != 64 || secondSpace < 0) {
                throw new BackupException("malformed manifest line: " + line);
            }
            long size = parseLong(line.substring(firstSpace + 1, secondSpace), line);
            entries.add(Entry.present(line.substring(secondSpace + 1).trim(), size,
                    line.substring(0, firstSpace)));
        }
        if (format <= 0) {
            throw new BackupException("manifest has no format version");
        }
        if (format > MANIFEST_VERSION) {
            throw new BackupException("manifest format " + format
                    + " is newer than this build understands (" + MANIFEST_VERSION + ")");
        }
        if (declared >= 0 && declared != entries.size()) {
            throw new BackupException("manifest declares " + declared + " entries but lists "
                    + entries.size());
        }
        return new Manifest(format, created, dimension, world, entries);
    }

    // -------------------------------------------------------------------- helpers

    private static String join(String left, String right) {
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        return left + "/" + right;
    }

    private static Path resolve(Path root, String relativePath) {
        if (relativePath.isEmpty()) {
            return root;
        }
        // Both '/' and '\' are accepted by every platform's path parser.
        return root.resolve(relativePath);
    }

    private static int parseInt(String value, String line) throws BackupException {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new BackupException("malformed manifest line: " + line);
        }
    }

    private static long parseLong(String value, String line) throws BackupException {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new BackupException("malformed manifest line: " + line);
        }
    }

    private static void deleteQuietly(BackupIo io, Path backupDir) {
        try {
            io.deleteTree(backupDir);
        } catch (IOException ignored) {
            // best effort: the import is already aborted and no region file was touched
        }
    }

    // ---------------------------------------------------------------- value types

    /** One line of a manifest: a backed-up file, or a touched file that did not exist. */
    public static final class Entry {

        private final String relativePath;
        private final boolean present;
        private final long size;
        private final String sha256;

        private Entry(String relativePath, boolean present, long size, String sha256) {
            this.relativePath = relativePath;
            this.present = present;
            this.size = size;
            this.sha256 = sha256;
        }

        /** A file that existed and was copied into the backup. */
        public static Entry present(String relativePath, long size, String sha256) {
            if (relativePath == null || relativePath.isEmpty()) {
                throw new IllegalArgumentException("relativePath must not be empty");
            }
            if (sha256 == null || sha256.length() != 64) {
                throw new IllegalArgumentException("sha256 must be 64 hex characters");
            }
            return new Entry(relativePath, true, size, sha256);
        }

        /** A touched file that did not exist before the import. */
        public static Entry absent(String relativePath) {
            if (relativePath == null || relativePath.isEmpty()) {
                throw new IllegalArgumentException("relativePath must not be empty");
            }
            return new Entry(relativePath, false, 0L, "");
        }

        /** '/'-separated path relative to the world root. */
        public String relativePath() {
            return relativePath;
        }

        /** {@code false} when the file did not exist before the import. */
        public boolean present() {
            return present;
        }

        /** Size in bytes of the original; {@code 0} for an absent file. */
        public long size() {
            return size;
        }

        /** SHA-256 hex of the original, or {@code ""} for an absent file. */
        public String sha256() {
            return sha256;
        }

        /** The exact manifest line for this entry. */
        public String manifestLine() {
            if (!present) {
                return "absent " + relativePath;
            }
            return sha256 + " " + size + " " + relativePath;
        }

        @Override
        public String toString() {
            return manifestLine();
        }
    }

    /** A parsed (or freshly built) backup manifest. */
    public static final class Manifest {

        private final int formatVersion;
        private final String created;
        private final String dimension;
        private final String world;
        private final List<Entry> entries;

        Manifest(int formatVersion, String created, String dimension, String world,
                 List<Entry> entries) {
            this.formatVersion = formatVersion;
            this.created = created;
            this.dimension = dimension;
            this.world = world;
            this.entries = Collections.unmodifiableList(new ArrayList<Entry>(entries));
        }

        public int formatVersion() {
            return formatVersion;
        }

        /** ISO-8601 local timestamp of the import this backup protects. */
        public String created() {
            return created;
        }

        public String dimension() {
            return dimension;
        }

        /** Absolute world directory the backup was taken from (informational). */
        public String world() {
            return world;
        }

        public List<Entry> entries() {
            return entries;
        }

        public int presentCount() {
            int count = 0;
            for (Entry entry : entries) {
                if (entry.present()) {
                    count++;
                }
            }
            return count;
        }

        public int absentCount() {
            return entries.size() - presentCount();
        }

        /** The UTF-8 text written to {@value RegionBackupPlan#MANIFEST_FILE}. */
        public String text() {
            StringBuilder out = new StringBuilder();
            out.append("# Chunk Porter region backup - keep this directory, the import never"
                    + " deletes it\n");
            out.append("format=").append(formatVersion).append('\n');
            out.append("created=").append(created).append('\n');
            out.append("dimension=").append(dimension).append('\n');
            out.append("world=").append(world).append('\n');
            out.append("entries=").append(entries.size()).append('\n');
            for (Entry entry : entries) {
                out.append(entry.manifestLine()).append('\n');
            }
            return out.toString();
        }

        @Override
        public String toString() {
            return "Manifest(" + dimension + ", " + entries.size() + " entries, created "
                    + created + ")";
        }
    }

    /** A completed, verified backup. */
    public static final class Backup {

        private final Path directory;
        private final Manifest manifest;

        Backup(Path directory, Manifest manifest) {
            this.directory = directory;
            this.manifest = manifest;
        }

        /** {@code <world>/region-backup-<yyyyMMdd-HHmmss>}. */
        public Path directory() {
            return directory;
        }

        public Manifest manifest() {
            return manifest;
        }

        @Override
        public String toString() {
            return "Backup(" + directory + ", " + manifest.entries().size() + " files)";
        }
    }

    /** What a rollback restored. */
    public static final class RollbackResult {

        private final Manifest manifest;
        private final int restoredFiles;
        private final int removedFiles;

        RollbackResult(Manifest manifest, int restoredFiles, int removedFiles) {
            this.manifest = manifest;
            this.restoredFiles = restoredFiles;
            this.removedFiles = removedFiles;
        }

        public Manifest manifest() {
            return manifest;
        }

        /** Files copied back from the backup. */
        public int restoredFiles() {
            return restoredFiles;
        }

        /** Files the import created that did not exist before (now deleted again). */
        public int removedFiles() {
            return removedFiles;
        }

        @Override
        public String toString() {
            return "RollbackResult(restored=" + restoredFiles + ", removed=" + removedFiles + ")";
        }
    }

    /** The backup could not be taken or verified: the import must not start. */
    public static final class BackupException extends IOException {

        private static final long serialVersionUID = 1L;

        public BackupException(String message) {
            super(message);
        }

        public BackupException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
