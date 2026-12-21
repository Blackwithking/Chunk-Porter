package com.chunkporter.forge.world;

import com.chunkporter.core.world.SourceMark;
import java.nio.file.Path;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldSettings;

/**
 * Phase 2 result: a freshly named target world that is <em>not created yet</em>.
 *
 * <p>1.14 drift vs 1.18+: there is no {@code WorldStem}/{@code PackRepository}
 * pipeline. The object only carries the naming decision and the chosen
 * {@link WorldSettings}; phase 3 ({@link RegionWriter}) creates the save directory
 * and writes region files into it, and phase 4 ({@code Minecraft#selectLevel})
 * materialises {@code level.dat} from those settings, so vanilla loads the world
 * with the writer's spawn instead of generating a fresh one.</p>
 *
 * <p>Ownership: until {@link #markLoaded()} is called the caller owns this object
 * and must {@link #discardUnloaded()} on failure. After {@link #markLoaded()} the
 * save belongs to the running integrated server and must not be deleted here.</p>
 */
public final class CreatedWorld {

    private final String levelId;
    private final Path saveDir;
    private final Path importFile;
    private final int centerX;
    private final int centerZ;
    private final WorldSettings settings;
    private final SourceMark sourceMark;
    private final WorldGenerator generator;
    private final long createdAtEpochMillis;
    private BlockPos spawnPos;
    private boolean loaded;

    CreatedWorld(String levelId, Path saveDir, Path importFile, int centerX, int centerZ,
                 WorldSettings settings, SourceMark sourceMark, WorldGenerator generator,
                 long createdAtEpochMillis) {
        this.levelId = levelId;
        this.saveDir = saveDir;
        this.importFile = importFile;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.settings = settings;
        this.sourceMark = sourceMark;
        this.generator = generator;
        this.createdAtEpochMillis = createdAtEpochMillis;
    }

    /** Level id, which is also the save-directory name and the display name. */
    public String levelId() {
        return levelId;
    }

    /** Absolute path of the new save directory (may not exist until phase 3). */
    public Path saveDir() {
        return saveDir;
    }

    /**
     * The {@code .cport} file the import was started with. T12 does not read it;
     * T13's {@link RegionWriter} does.
     */
    public Path importFile() {
        return importFile;
    }

    /**
     * Target range-centre block X: {@code --at <x>}, or {@code 0} when absent.
     * T13 places the imported range around it (unless {@code --to-origin} asks
     * for the origin instead).
     */
    public int centerX() {
        return centerX;
    }

    /** Target range-centre block Z; see {@link #centerX()}. */
    public int centerZ() {
        return centerZ;
    }

    /** The vanilla world settings phase 4 materialises the save from. */
    public WorldSettings worldSettings() {
        return settings;
    }

    /** The spawn the writer picked, or {@code null} before phase 3 ran. */
    public BlockPos spawnPos() {
        return spawnPos;
    }

    /** Stashes the spawn phase 4 writes into {@code level.dat}. */
    void setSpawnPos(BlockPos pos) {
        this.spawnPos = pos;
    }

    public SourceMark sourceMark() {
        return sourceMark;
    }

    public WorldGenerator generator() {
        return generator;
    }

    public long createdAtEpochMillis() {
        return createdAtEpochMillis;
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** Marks the world as handed to vanilla's loader; disables cleanup. */
    void markLoaded() {
        this.loaded = true;
    }

    /**
     * Removes the scratch save directory when nothing but the session lock was
     * written. Safe to call more than once; does nothing after {@link #isLoaded()}.
     */
    public void discardUnloaded() {
        if (loaded) {
            return;
        }
        SourceSession.deleteUnusedWorldIfEmpty(saveDir);
    }

    @Override
    public String toString() {
        return "CreatedWorld(" + levelId + ", " + generator.id()
                + ", loaded=" + loaded + ")";
    }
}
