package com.chunkporter.forge.world;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.imports.RegionBackupPlan;
import com.chunkporter.core.nbt.NbtList;
import org.apache.logging.log4j.LogManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.storage.SaveFormat;
import net.minecraft.world.storage.WorldInfo;
import net.minecraft.world.WorldSettings;
import org.apache.logging.log4j.Logger;

/**
 * {@code /chunkporter import <file> --into-current} (T14, 1.14.4): rewrite part of
 * the <em>currently open</em> save with the T13 offline writer, behind a mandatory,
 * verified region backup.
 *
 * <h2>Transaction</h2>
 *
 * <ol>
 *   <li><b>Read and validate while the session is alive.</b> The {@code .cport} is
 *       parsed, the target chunk positions, the region files they touch, the biome
 *       names/ids and the fixed 1.14 section window (16 sections Y 0..15) are all
 *       checked against the open world.</li>
 *   <li><b>Save and quit, verify the world is closed.</b>
 *       {@link SourceSession#leave(Minecraft)} runs vanilla's "Save and Quit to
 *       Title" sequence; {@code Minecraft#clearLevel} blocks until the integrated
 *       server's thread is dead, which is when the chunk I/O workers have flushed
 *       their {@code RegionFile}s. Nothing below runs while a live chunk provider
 *       holds region files open.</li>
 *   <li><b>Back up every touched file.</b> {@link RegionBackupPlan} copies the
 *       {@code region/} files the import is about to touch into
 *       {@code <world>/region-backup-<yyyyMMdd-HHmmss>/} and verifies size and
 *       SHA-256 of every copy. One failed copy aborts the whole import with no
 *       region file modified. The backup is never deleted. (1.14 has no entities
 *       region: entities live inside the chunk, so region files cover them.)</li>
 *   <li><b>Rewrite offline, transactionally.</b>
 *       {@link RegionWriterImpl#writeChunks} writes the imported chunks at the
 *       requested position. If it fails half way, the verified backup is restored
 *       before the method reports the failure, so the save is either fully imported
 *       or exactly as it was.</li>
 *   <li><b>Reopen the world</b> through vanilla's own loader
 *       ({@code Minecraft#selectLevel} with the existing save's settings).</li>
 * </ol>
 *
 * <p>Placement: without a flag the imported range keeps its own coordinates (the
 * export's range centre stays the range centre). {@code --at <x> <z>} puts the
 * imported range's <em>min corner</em> at block {@code (x, z)}; {@code --to-origin}
 * puts it at block {@code (0, 0)}. The parser already rejects
 * {@code --at} combined with {@code --to-origin}.</p>
 */
public final class IntoCurrentImporter {

    private static final Logger LOGGER = LogManager.getLogger();

    /** Blocks per chunk axis, used to turn a block position into a chunk position. */
    private static final int CHUNK_BLOCKS = 16;

    private final Minecraft minecraft;

    public IntoCurrentImporter(Minecraft minecraft) {
        if (minecraft == null) {
            throw new IllegalArgumentException("minecraft must not be null");
        }
        this.minecraft = minecraft;
    }

    // ---------------------------------------------------------------- planning

    /**
     * Everything an into-current import needs to know before it touches the save:
     * where each chunk lands, which files that touches, and the backup plan for them.
     * Pure except for the T13 coordinate helper - no game state, no IO.
     */
    public static Targets planFor(CportContainer container, boolean placeAt, int atX, int atZ,
                                  boolean toOrigin) {
        if (container == null) {
            throw new IllegalArgumentException("container must not be null");
        }
        if (container.chunkCount() == 0) {
            throw new IllegalArgumentException("the .cport contains no chunks");
        }
        int minChunkX = Integer.MAX_VALUE;
        int minChunkZ = Integer.MAX_VALUE;
        for (ChunkEntry entry : container.chunks()) {
            int[] absolute = RegionWriterImpl.absoluteChunk(entry, container.header());
            minChunkX = Math.min(minChunkX, absolute[0]);
            minChunkZ = Math.min(minChunkZ, absolute[1]);
        }
        int shiftX = 0;
        int shiftZ = 0;
        if (toOrigin) {
            shiftX = -minChunkX;
            shiftZ = -minChunkZ;
        } else if (placeAt) {
            shiftX = Math.floorDiv(atX, CHUNK_BLOCKS) - minChunkX;
            shiftZ = Math.floorDiv(atZ, CHUNK_BLOCKS) - minChunkZ;
        }

        List<ChunkPos> chunks = new ArrayList<ChunkPos>();
        for (ChunkEntry entry : container.chunks()) {
            int[] absolute = RegionWriterImpl.absoluteChunk(entry, container.header());
            chunks.add(new ChunkPos(absolute[0] + shiftX, absolute[1] + shiftZ));
        }
        // 1.14 stores entities inside the chunk, so the region files cover them;
        // there is no separate entities dir to back up.
        RegionBackupPlan plan = RegionBackupPlan.of(container.header().dim(),
                chunks, Collections.<ChunkPos>emptyList());
        return new Targets(chunks, shiftX, shiftZ, plan);
    }

    // ------------------------------------------------------------- transaction

    /**
     * Runs the whole into-current import for an open singleplayer world.
     *
     * <p>Returns after vanilla's world-load has been started for the reopened save;
     * the actual loading continues on the client.</p>
     *
     * @param placeAt  whether {@code --at} was given (so {@code --at 0 0} differs from
     *                 no flag at all)
     * @throws IllegalStateException    when there is no local world, the world could not
     *                                  be closed, or the rewrite failed
     * @throws IllegalArgumentException when the {@code .cport} or its dimension does not
     *                                  fit the open world
     * @throws IOException              when the backup cannot be taken; no region file
     *                                  is touched in that case
     */
    public Result importIntoCurrent(Path cportFile, boolean placeAt, int atX, int atZ,
                                    boolean toOrigin) throws IOException {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            throw new IllegalStateException(minecraft.getCurrentServer() != null
                    ? "--into-current rewrites a local save, but this session's world is"
                            + " hosted on a server"
                    : "--into-current needs an open singleplayer world: join a local world"
                            + " first");
        }

        // 1. Everything that can fail on user input is checked while the session is alive.
        CportContainer container = readContainer(cportFile);
        Targets targets = planFor(container, placeAt, atX, atZ, toOrigin);
        String dimensionId = container.header().dim();
        DimensionType dimensionType = RegionWriterImpl.dimensionTypeFor(dimensionId);
        ServerWorld level = server.getLevel(dimensionType);
        if (level == null) {
            throw new IllegalArgumentException("the current world has no dimension '"
                    + dimensionId + "'");
        }
        RegionWriterImpl writer = new RegionWriterImpl();
        writer.installTargetBiomes(level);
        RegionWriterImpl.validateBiomes(container, writer.knownBiomeNames());

        Path worldDir = level.getLevelStorage().getFolder().toPath().toAbsolutePath().normalize();
        Path saveName = worldDir.getFileName();
        if (saveName == null) {
            throw new IllegalStateException("cannot determine the save name of " + worldDir);
        }
        String levelId = saveName.toString();

        // 2. Save and quit; never rewrite a region file under a live chunk provider.
        LOGGER.info("Chunk Porter: --into-current saving and closing '{}' before rewriting {}"
                + " file(s) of {}", levelId, targets.backupPlan().relativePaths().size(),
                dimensionId);
        SourceSession.leave(minecraft);
        requireClosed(minecraft);

        // 3. Mandatory, verified backup of exactly the files this import touches.
        LocalDateTime now = LocalDateTime.now();
        Path backupDir = worldDir.resolve(RegionBackupPlan.backupDirectoryName(now));
        RegionBackupPlan.Backup backup = targets.backupPlan().backup(worldDir, backupDir, now);
        LOGGER.info("Chunk Porter: backed up {} file(s) of '{}' into {} ({} present, {} absent)",
                backup.manifest().entries().size(), levelId, backup.directory(),
                backup.manifest().presentCount(), backup.manifest().absentCount());

        // 4. Offline rewrite; a failure restores the verified backup first.
        try {
            writer.writeChunks(container,
                    targets.backupPlan().regionDirectory(worldDir),
                    targets.shiftX(), targets.shiftZ());
        } catch (IOException | RuntimeException failure) {
            restoreAfterFailedWrite(minecraft, worldDir, backupDir, levelId, failure);
            throw new IllegalStateException("the import failed ("
                    + describe(failure) + "); the world was restored from "
                    + backup.directory(), failure);
        }

        // 5. Reopen the save through vanilla's own open path.
        reopen(minecraft, levelId);
        LOGGER.info("Chunk Porter: imported {} chunk(s) into '{}' ({}) shifted {},{}"
                        + " chunks; backup {}", targets.chunks().size(), levelId, dimensionId,
                targets.shiftX(), targets.shiftZ(), backup.directory());
        return new Result(levelId, worldDir, backup.directory(), targets.chunks().size(),
                dimensionId, targets.shiftX(), targets.shiftZ());
    }

    /**
     * Rolls a backup back over a save directory. Documented entry point for a future
     * restore command (and used here when a rewrite fails half way): every recorded
     * file is copied back and hash-verified, every file the import created is deleted.
     *
     * @see RegionBackupPlan#rollback(Path, Path)
     */
    public static RegionBackupPlan.RollbackResult rollback(Path worldDir, Path backupDir)
            throws IOException {
        return RegionBackupPlan.rollback(worldDir, backupDir);
    }

    private void restoreAfterFailedWrite(Minecraft minecraft, Path worldDir, Path backupDir,
                                         String levelId, Exception failure) {
        try {
            RegionBackupPlan.RollbackResult restored = RegionBackupPlan.rollback(worldDir,
                    backupDir);
            LOGGER.warn("Chunk Porter: import of '{}' failed ({}); restored {} file(s) and"
                            + " removed {} file(s) from {}", levelId, describe(failure),
                    restored.restoredFiles(), restored.removedFiles(), backupDir);
        } catch (IOException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
            LOGGER.error("Chunk Porter: import of '{}' failed and the backup {} could not be"
                    + " restored - restore it by hand", levelId, backupDir, rollbackFailure);
            return;
        }
        reopen(minecraft, levelId);
    }

    /**
     * Reopens the save through vanilla's loader. {@code Minecraft#selectLevel} loads
     * an existing save when {@code SaveFormat#getDataTagFor} finds its level.dat,
     * riding on the saved world settings.
     */
    private void reopen(Minecraft minecraft, String levelId) {
        SaveFormat saveFormat = minecraft.getLevelSource();
        WorldInfo info = saveFormat.getDataTagFor(levelId);
        WorldSettings settings = info == null
                ? new WorldSettings(0L, net.minecraft.world.GameType.CREATIVE, true, false,
                        net.minecraft.world.WorldType.FLAT)
                : new WorldSettings(info);
        minecraft.selectLevel(levelId, levelId, settings);
    }

    // --------------------------------------------------------------- validation

    private static CportContainer readContainer(Path file) throws IOException {
        try {
            return CportReader.read(file);
        } catch (CportFormatException e) {
            throw new IllegalArgumentException("cannot import " + file + ": "
                    + e.getMessage(), e);
        }
    }

    private static void requireClosed(Minecraft minecraft) {
        if (minecraft.level != null || minecraft.getSingleplayerServer() != null) {
            throw new IllegalStateException("the world is still open (level="
                    + (minecraft.level != null) + ", integratedServer="
                    + (minecraft.getSingleplayerServer() != null)
                    + "); refusing to rewrite region files under a live chunk provider");
        }
    }

    private static String describe(Exception failure) {
        String message = failure.getMessage();
        return message == null || message.isEmpty()
                ? failure.getClass().getSimpleName() : message;
    }

    // -------------------------------------------------------------- value types

    /** Where the import goes and which files it touches: the pre-flight result. */
    public static final class Targets {

        private final List<ChunkPos> chunks;
        private final int shiftX;
        private final int shiftZ;
        private final RegionBackupPlan backupPlan;

        Targets(List<ChunkPos> chunks, int shiftX, int shiftZ,
                RegionBackupPlan backupPlan) {
            this.chunks = Collections.unmodifiableList(new ArrayList<ChunkPos>(chunks));
            this.shiftX = shiftX;
            this.shiftZ = shiftZ;
            this.backupPlan = backupPlan;
        }

        /** Target chunk positions, in container order. */
        public List<ChunkPos> chunks() {
            return chunks;
        }

        public int shiftX() {
            return shiftX;
        }

        public int shiftZ() {
            return shiftZ;
        }

        /** The touched-file plan and its backup. */
        public RegionBackupPlan backupPlan() {
            return backupPlan;
        }

        @Override
        public String toString() {
            return "Targets(" + chunks.size() + " chunks, shift " + shiftX + "," + shiftZ
                    + ", " + backupPlan.relativePaths().size() + " file(s))";
        }
    }

    /** A completed import. */
    public static final class Result {

        private final String levelId;
        private final Path worldDir;
        private final Path backupDir;
        private final int chunkCount;
        private final String dimensionId;
        private final int shiftX;
        private final int shiftZ;

        Result(String levelId, Path worldDir, Path backupDir, int chunkCount,
               String dimensionId, int shiftX, int shiftZ) {
            this.levelId = levelId;
            this.worldDir = worldDir;
            this.backupDir = backupDir;
            this.chunkCount = chunkCount;
            this.dimensionId = dimensionId;
            this.shiftX = shiftX;
            this.shiftZ = shiftZ;
        }

        public String levelId() {
            return levelId;
        }

        public Path worldDir() {
            return worldDir;
        }

        /** The backup that was taken before the rewrite; never deleted automatically. */
        public Path backupDir() {
            return backupDir;
        }

        public int chunkCount() {
            return chunkCount;
        }

        public String dimensionId() {
            return dimensionId;
        }

        public int shiftX() {
            return shiftX;
        }

        public int shiftZ() {
            return shiftZ;
        }

        @Override
        public String toString() {
            return "Result(" + levelId + ", " + chunkCount + " chunk(s) into " + dimensionId
                    + ", shift " + shiftX + "," + shiftZ + ", backup " + backupDir + ")";
        }
    }
}
