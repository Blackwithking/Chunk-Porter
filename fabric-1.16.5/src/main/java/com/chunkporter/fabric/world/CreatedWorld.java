package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;

/**
 * Phase 2 result: a freshly created world that is <em>not loaded yet</em>.
 *
 * <p>The level id, save directory, storage access and the unloaded
 * {@link Minecraft.ServerStem} are kept open so a {@link RegionWriter} can write
 * region/entities files into the save before any {@code ServerLevel} exists. The spawn point is intentionally left at
 * the vanilla default {@code (0, 0, 0)}; the writer sets it through
 * {@link #primaryLevelData()} / {@link #setSpawn(BlockPos, float)} once it knows
 * where the imported range landed.</p>
 *
 * <p>Ownership: until {@link #markLoaded()} is called the caller owns this
 * object and must {@link #discardUnloaded()} on failure. After
 * {@link #markLoaded()} the stem and storage access belong to the running
 * integrated server and must not be closed here.</p>
 */
public final class CreatedWorld {

    private final String levelId;
    private final Path saveDir;
    private final Path importFile;
    private final int centerX;
    private final int centerZ;
    private final LevelStorageSource.LevelStorageAccess access;
    private final PackRepository packs;
    private final Minecraft.ServerStem stem;
    private final SourceMark sourceMark;
    private final WorldGenerator generator;
    private final long createdAtEpochMillis;
    private boolean loaded;

    CreatedWorld(String levelId, Path saveDir, Path importFile, int centerX, int centerZ,
                 LevelStorageSource.LevelStorageAccess access, PackRepository packs,
                 Minecraft.ServerStem stem, SourceMark sourceMark, WorldGenerator generator,
                 long createdAtEpochMillis) {
        this.levelId = levelId;
        this.saveDir = saveDir;
        this.importFile = importFile;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.access = access;
        this.packs = packs;
        this.stem = stem;
        this.sourceMark = sourceMark;
        this.generator = generator;
        this.createdAtEpochMillis = createdAtEpochMillis;
    }

    /** Level id, which is also the save-directory name and the display name. */
    public String levelId() {
        return levelId;
    }

    /** Absolute path of the new save directory. */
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
     * T12 used it for the D21 name; T13 places the imported range around it
     * (unless {@code --to-origin} asks for the origin instead).
     */
    public int centerX() {
        return centerX;
    }

    /** Target range-centre block Z; see {@link #centerX()}. */
    public int centerZ() {
        return centerZ;
    }

    /** Vanilla level data; the writer may set the spawn through this. */
    public WorldData worldData() {
        return stem.worldData();
    }

    /** The same data as {@link #worldData()}, typed for {@code setSpawn}. */
    public PrimaryLevelData primaryLevelData() {
        return (PrimaryLevelData) stem.worldData();
    }

    /** Sets the spawn on the not-yet-loaded level data. */
    public void setSpawn(BlockPos pos, float angle) {
        primaryLevelData().setSpawn(pos, angle);
    }

    public LevelStorageSource.LevelStorageAccess access() {
        return access;
    }

    public PackRepository packs() {
        return packs;
    }

    public Minecraft.ServerStem stem() {
        return stem;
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
     * Writes {@code level.dat} (including any spawn the writer set), then closes
     * the unloaded stem and storage access so {@code Minecraft#loadLevel} can
     * reopen the save under a fresh session lock.
     */
    void saveAndCloseUnloaded() throws IOException {
        if (loaded) {
            return;
        }
        // 1.16.5's ServerStem carries no RegistryAccess: level.dat is written
        // against the built-in registries, exactly like vanilla's own save path.
        access.saveDataTag(RegistryAccess.builtin(), stem.worldData());
        try {
            stem.close();
        } finally {
            access.close();
        }
    }

    /**
     * Closes the unloaded stem and storage access and removes the scratch save
     * directory when nothing but the session lock was written. Safe to call more
     * than once; does nothing after {@link #isLoaded()}.
     */
    public void discardUnloaded() {
        if (loaded) {
            return;
        }
        try {
            stem.close();
        } catch (RuntimeException ignored) {
            // closing a failed stem must not mask the original failure
        }
        try {
            access.close();
        } catch (Exception ignored) {
            // closing a failed access must not mask the original failure
        }
        SourceSession.deleteUnusedWorldIfEmpty(saveDir);
    }

    @Override
    public String toString() {
        return "CreatedWorld(" + levelId + ", " + generator.id()
                + ", loaded=" + loaded + ")";
    }
}
