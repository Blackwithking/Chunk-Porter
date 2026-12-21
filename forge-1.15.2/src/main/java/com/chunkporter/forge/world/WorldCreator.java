package com.chunkporter.forge.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import org.apache.logging.log4j.LogManager;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.storage.SaveFormat;
import net.minecraft.world.storage.SaveHandler;
import net.minecraft.world.storage.WorldInfo;
import org.apache.logging.log4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12/T13, 1.15.2).
 *
 * <p>Four phases, all on the client thread:</p>
 *
 * <ol>
 *   <li><b>close the source session</b> - {@link SourceSession} captures the D20
 *       mark first (the world/server handles disappear with the session), then
 *       saves and quits like vanilla, so no integrated server is alive.</li>
 *   <li><b>name the target world</b> - the 1.15.2 vanilla chain has no unloaded
 *       world object ({@code Minecraft#selectLevel} creates <em>and</em> loads in
 *       one step), so phase 2 only picks a free save id and records the
 *       {@link WorldSettings}; no directory is created yet.</li>
 *   <li><b>import seam</b> - {@link RegionWriter#write(CreatedWorld, boolean)}
 *       creates the save directory, writes the offline region files and picks the
 *       spawn. T12 ships {@link NoopRegionWriter}.</li>
 *   <li><b>load</b> - the save handler materialises {@code level.dat} from the
 *       recorded settings <em>with the writer's spawn</em>, then
 *       {@code Minecraft#selectLevel} opens the save: because
 *       {@code SaveFormat#getDataTagFor} now finds the saved level.dat, vanilla
 *       loads our level data instead of creating a fresh world. The D20 mark is
 *       then flushed to world data, and the optional {@code beforePlayerJoin}
 *       hook runs (T13 uses it for the relight wait).</li>
 * </ol>
 *
 * <p>1.15.2 drift vs 1.18.2: no {@code WorldStem}/{@code WorldLoader}, no
 * {@code PackRepository} wiring and no per-world registries - the world type
 * selection rides on {@code WorldType.NORMAL}/{@code FLAT} (there is no void
 * preset in 1.15; {@code THE_VOID} falls back to a vanilla flat world, documented
 * in {@link WorldGenerator#THE_VOID}). The four phases above are otherwise
 * identical.</p>
 *
 * <p>Nothing here hand-edits {@code level.dat} beyond the vanilla
 * {@code SaveHandler#saveLevelData} call, and nothing overwrites an existing
 * save: {@link WorldNaming#resolveClash} plus
 * {@code SaveFormat#levelExists} pick a free name first.</p>
 */
public final class WorldCreator {

    private static final Logger LOGGER = LogManager.getLogger();

    private final Minecraft minecraft;
    private final RegionWriter writer;

    public WorldCreator(Minecraft minecraft, RegionWriter writer) {
        this.minecraft = minecraft;
        this.writer = writer;
    }

    /**
     * Phases 1 and 2: capture the source mark, leave the source session and pick
     * a free target save id.
     *
     * @throws IllegalStateException when no source session is open
     * @throws Exception             when vanilla world creation fails
     */
    public CreatedWorld createWorld(Path importFile, String nameOverride, int centerX,
                                    int centerZ, WorldGenerator generator) throws Exception {
        // Capture and validate everything that can fail BEFORE leaving the source
        // session, so a bad --name does not strand the player on a loading screen.
        SourceMark sourceMark = SourceSession.capture(minecraft);
        String baseName = nameOverride == null
                ? WorldNaming.name(sourceMark.name(), centerX, centerZ, LocalDateTime.now())
                : WorldNaming.override(nameOverride);
        SourceSession.leave(minecraft);

        SaveFormat levelSource = minecraft.getLevelSource();
        String levelId = chooseLevelId(levelSource, baseName);
        Path saveDir = levelSource.getBaseDir().resolve(levelId);
        if (levelSource.levelExists(levelId)) {
            throw new IllegalStateException("world directory already exists: " + levelId);
        }

        WorldSettings settings = worldSettings(generator);
        long now = System.currentTimeMillis();
        LOGGER.info("Chunk Porter created world '{}' ({}), save dir {}, import {}, center {},{}",
                levelId, generator.id(), saveDir, importFile, centerX, centerZ);
        return new CreatedWorld(levelId, saveDir, importFile, centerX, centerZ,
                settings, sourceMark, generator, now);
    }

    /**
     * Phase 4: materialise {@code level.dat} (including the writer's spawn), then
     * open the save through vanilla's own {@code selectLevel} loader, persist the
     * D20 mark and run the caller's pre-join hook (optional).
     */
    public void loadWorld(CreatedWorld world, Runnable beforePlayerJoin) {
        SaveFormat levelSource = minecraft.getLevelSource();
        SaveHandler handler = levelSource.selectLevel(world.levelId(), null);
        WorldInfo info = new WorldInfo(world.worldSettings(), world.levelId());
        if (world.spawnPos() != null) {
            info.setSpawn(world.spawnPos());
        }
        try {
            handler.saveLevelData(info);
        } catch (RuntimeException e) {
            throw new IllegalStateException("cannot save the created world '"
                    + world.levelId() + "' before loading it", e);
        }
        // getDataTagFor now finds the saved level.dat, so vanilla loads OUR data.
        minecraft.selectLevel(world.levelId(), world.levelId(), world.worldSettings());
        world.markLoaded();
        if (!SourceMarkStore.persist(minecraft, world.sourceMark())) {
            LOGGER.warn("Chunk Porter: world '{}' loaded but the source mark was not stored",
                    world.levelId());
        }
        if (beforePlayerJoin != null) {
            beforePlayerJoin.run();
        }
    }

    /**
     * Runs the whole lifecycle: name the world, let the {@link RegionWriter} fill
     * the save, then load.
     *
     * @param beforePlayerJoin optional hook for T13's relight wait; may be null
     */
    public CreatedWorld importToNewWorld(Path importFile, String nameOverride, int centerX,
                                         int centerZ, WorldGenerator generator, boolean toOrigin,
                                         Runnable beforePlayerJoin) throws Exception {
        CreatedWorld world = createWorld(importFile, nameOverride, centerX, centerZ, generator);
        try {
            writer.write(world, toOrigin);
        } catch (RuntimeException e) {
            world.discardUnloaded();
            throw e;
        }
        loadWorld(world, beforePlayerJoin);
        return world;
    }

    /**
     * Builds the world settings for the configured generator: creative, no bonus
     * chest, random seed. {@code THE_VOID} has no 1.15 preset and falls back to a
     * vanilla flat world (the imported chunks are the content either way).
     */
    private static WorldSettings worldSettings(WorldGenerator generator) {
        long seed = new Random().nextLong();
        WorldType type = generator == WorldGenerator.NORMAL ? WorldType.NORMAL : WorldType.FLAT;
        return new WorldSettings(seed, GameType.CREATIVE, true, false, type);
    }

    private static String chooseLevelId(SaveFormat levelSource, String base) {
        Set<String> existing = listDirectoryNames(levelSource.getBaseDir());
        String candidate = WorldNaming.resolveClash(existing, base);
        for (int attempts = 0; attempts < 100 && levelSource.levelExists(candidate); attempts++) {
            existing.add(candidate);
            candidate = WorldNaming.resolveClash(existing, base);
        }
        if (levelSource.levelExists(candidate)) {
            throw new IllegalStateException("no free world name for '" + base + "'");
        }
        return candidate;
    }

    private static Set<String> listDirectoryNames(Path baseDir) {
        Set<String> names = new HashSet<String>();
        if (!Files.isDirectory(baseDir)) {
            return names;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(baseDir)) {
            for (Path entry : stream) {
                names.add(entry.getFileName().toString());
            }
        } catch (IOException e) {
            LOGGER.warn("Chunk Porter: could not list existing saves in {}", baseDir, e);
        }
        return names;
    }
}
