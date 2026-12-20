package com.chunkporter.neoforge.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.slf4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12).
 *
 * <p>Four phases, all on the client thread:</p>
 *
 * <ol>
 *   <li><b>close the source session</b> - {@link SourceSession} captures the D20
 *       mark first (the world/server handles disappear with the session), then
 *       saves and quits like vanilla, so no integrated server is alive.</li>
 *   <li><b>create the target world unloaded</b> - the vanilla chain
 *       {@code LevelStorageAccess -> PackRepository -> WorldLoader -> WorldStem}
 *       builds {@code level.dat} and the registries. {@code doWorldLoad} is
 *       deliberately <em>not</em> called yet; no {@code ServerLevel} or
 *       {@code ChunkMap} exists, so region files are writable.</li>
 *   <li><b>import seam</b> - {@link RegionWriter#write(CreatedWorld, boolean)}
 *       runs while the world is unloaded. T12 ships {@link NoopRegionWriter}.</li>
 *   <li><b>load</b> - {@code Minecraft#doWorldLoad(...)} starts the integrated
 *       server through the vanilla path, the D20 mark is flushed to world data,
 *       and the optional {@code beforePlayerJoin} hook runs (T13 uses it for the
 *       relight wait; the player login handshake that doWorldLoad starts has not
 *       completed at that point).</li>
 * </ol>
 *
 * <p>Nothing here writes {@code level.dat} by hand and nothing overwrites an
 * existing save: {@link WorldNaming#resolveClash} plus
 * {@code LevelStorageSource#levelExists} pick a free name first.</p>
 */
public final class WorldCreator {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Minecraft minecraft;
    private final RegionWriter writer;

    public WorldCreator(Minecraft minecraft, RegionWriter writer) {
        this.minecraft = minecraft;
        this.writer = writer;
    }

    /**
     * Phases 1 and 2: capture the source mark, leave the source session and build
     * an unloaded target world.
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

        LevelStorageSource levelSource = minecraft.getLevelSource();
        String levelId = chooseLevelId(levelSource, baseName);
        Path saveDir = levelSource.getBaseDir().resolve(levelId);
        if (levelSource.levelExists(levelId)) {
            throw new IllegalStateException("world directory already exists: " + levelId);
        }

        LevelStorageSource.LevelStorageAccess access = null;
        WorldStem stem = null;
        try {
            access = levelSource.validateAndCreateAccess(levelId);
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            WorldDataConfiguration dataConfig = WorldDataConfiguration.DEFAULT;
            WorldLoader.PackConfig packConfig =
                    new WorldLoader.PackConfig(packs, dataConfig, false, false);
            WorldLoader.InitConfig initConfig = new WorldLoader.InitConfig(
                    packConfig, Commands.CommandSelection.INTEGRATED,
                    LevelBasedPermissionSet.GAMEMASTER);

            WorldOptions options = WorldOptions.defaultWithRandomSeed();
            LevelSettings settings = new LevelSettings(levelId, GameType.CREATIVE,
                    new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
                    true, dataConfig);

            WorldLoader.WorldDataSupplier<LevelDataAndDimensions.WorldDataAndGenSettings> supplier =
                    context -> {
                        WorldDimensions dimensions = dimensionsFor(context, generator);
                        WorldDimensions.Complete complete = dimensions.bake(context.datapackDimensions()
                                .lookupOrThrow(Registries.LEVEL_STEM));
                        return new WorldLoader.DataLoadOutput<>(
                                new LevelDataAndDimensions.WorldDataAndGenSettings(
                                        new PrimaryLevelData(settings,
                                                complete.specialWorldProperty(), complete.lifecycle()),
                                        new WorldGenSettings(options, dimensions)),
                                complete.dimensionsRegistryAccess());
                    };
            CompletableFuture<WorldStem> future = WorldLoader.load(initConfig, supplier,
                    WorldStem::new, Util.backgroundExecutor(), minecraft);
            minecraft.managedBlock(future::isDone);
            stem = future.get();

            long now = System.currentTimeMillis();
            LOGGER.info("Chunk Porter created world '{}' ({}), save dir {}, import {}, center {},{}",
                    levelId, generator.id(), saveDir, importFile, centerX, centerZ);
            return new CreatedWorld(levelId, saveDir, importFile, centerX, centerZ,
                    access, packs, stem, sourceMark, generator, now);
        } catch (Exception e) {
            if (stem != null) {
                try {
                    stem.close();
                } catch (RuntimeException closeFailure) {
                    e.addSuppressed(closeFailure);
                }
            }
            if (access != null) {
                try {
                    access.close();
                } catch (Exception closeFailure) {
                    e.addSuppressed(closeFailure);
                }
            }
            SourceSession.deleteUnusedWorldIfEmpty(saveDir);
            throw e;
        }
    }

    /**
     * Phase 4: load the created world through the vanilla chain, persist the D20
     * mark and run the caller's pre-join hook (optional).
     */
    public void loadWorld(CreatedWorld world, Runnable beforePlayerJoin) {
        // 26.3 added an Optional<GameRules> argument before the showLoadingScreen flag
        // and moved world data + generator settings into WorldStem#worldDataAndGenSettings.
        minecraft.doWorldLoad(world.access(), world.packs(), world.stem(),
                java.util.Optional.empty(), true);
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
     * Runs the whole lifecycle: create unloaded, let the {@link RegionWriter} fill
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

    private static String chooseLevelId(LevelStorageSource levelSource, String base) {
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

    /**
     * Builds the world dimensions for the configured generator from the datapack
     * registries. {@code minecraft:flat} and {@code minecraft:the_void} are
     * {@code FlatLevelSource}s; {@code minecraft:normal} keeps vanilla noise
     * terrain.
     */
    private static WorldDimensions dimensionsFor(WorldLoader.DataLoadContext context,
                                                 WorldGenerator generator) {
        HolderLookup.Provider worldgen = context.datapackWorldRegistries();
        HolderLookup.RegistryLookup<WorldPreset> presets =
                worldgen.lookupOrThrow(Registries.WORLD_PRESET);
        switch (generator) {
            case NORMAL:
                return presets.getOrThrow(WorldPresets.NORMAL).value()
                        .createWorldDimensions();
            case THE_VOID: {
                WorldDimensions base = presets.getOrThrow(WorldPresets.FLAT).value()
                        .createWorldDimensions();
                FlatLevelGeneratorSettings voidSettings = worldgen
                        .lookupOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET)
                        .getOrThrow(FlatLevelGeneratorPresets.THE_VOID).value().settings();
                return base.replaceOverworldGenerator(worldgen, new FlatLevelSource(voidSettings));
            }
            case FLAT:
            default:
                return presets.getOrThrow(WorldPresets.FLAT).value()
                        .createWorldDimensions();
        }
    }
}
