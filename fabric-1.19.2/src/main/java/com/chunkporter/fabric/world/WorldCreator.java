package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Lifecycle;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;
import org.slf4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12/T23).
 *
 * <p>1.19.2 flow: the 1.20.1 {@code WorldOptions} / {@code WorldDimensions} /
 * {@code WorldDataConfiguration} / {@code WorldLoader.DataLoadContext} API does
 * not exist yet. World generation settings come from
 * {@code BuiltinRegistries.ACCESS} and {@code WorldPreset#createWorldGenSettings};
 * the world stem is loaded through {@code WorldStem.load} with a
 * {@code Pair<WorldData, RegistryAccess.Frozen>} supplier, exactly like the
 * vanilla {@code WorldOpenFlows#createFreshLevel} path.</p>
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
            access = levelSource.createAccess(levelId);
            PackRepository packs = createPackRepository(access);
            DataPackConfig dataConfig = DataPackConfig.DEFAULT;
            WorldLoader.PackConfig packConfig =
                    new WorldLoader.PackConfig(packs, dataConfig, false);
            WorldLoader.InitConfig initConfig = new WorldLoader.InitConfig(
                    packConfig, Commands.CommandSelection.INTEGRATED, 2);

            LevelSettings settings = new LevelSettings(levelId, GameType.CREATIVE, false,
                    Difficulty.NORMAL, true, new GameRules(), dataConfig);
            RegistryAccess registryAccess = BuiltinRegistries.ACCESS;
            WorldGenSettings worldGenSettings = worldGenSettingsFor(registryAccess, generator);
            WorldLoader.WorldDataSupplier<WorldData> supplier = (resourceManager, packDataConfig) ->
                    Pair.of(new PrimaryLevelData(settings, worldGenSettings, Lifecycle.stable()),
                            registryAccess.freeze());
            CompletableFuture<WorldStem> future = WorldStem.load(initConfig, supplier,
                    Util.backgroundExecutor(), minecraft);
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
        minecraft.doWorldLoad(world.levelId(), world.access(), world.packs(),
                world.stem());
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
     * 1.19.2 vanilla pack repository: the vanilla data packs plus the world's
     * {@code datapacks/} folder ({@code LevelStorageAccess} has no
     * {@code ServerPacksSource#createPackRepository} helper yet).
     */
    private static PackRepository createPackRepository(LevelStorageSource.LevelStorageAccess access) {
        return new PackRepository(PackType.SERVER_DATA,
                new ServerPacksSource(),
                new FolderRepositorySource(
                        access.getLevelPath(LevelResource.DATAPACK_DIR).toFile(),
                        PackSource.WORLD));
    }

    /**
     * Builds the world generation settings for the configured generator.
     * {@code minecraft:flat} and {@code minecraft:the_void} are
     * {@code FlatLevelSource}s; {@code minecraft:normal} keeps vanilla noise
     * terrain.
     */
    private static WorldGenSettings worldGenSettingsFor(RegistryAccess registryAccess,
                                                         WorldGenerator generator) {
        Registry<WorldPreset> presets = registryAccess.registryOrThrow(Registry.WORLD_PRESET_REGISTRY);
        long seed = RandomSource.create().nextLong();
        switch (generator) {
            case NORMAL:
                return presets.getHolderOrThrow(WorldPresets.NORMAL).value()
                        .createWorldGenSettings(seed, true, false);
            case THE_VOID: {
                WorldGenSettings base = presets.getHolderOrThrow(WorldPresets.FLAT).value()
                        .createWorldGenSettings(seed, true, false);
                FlatLevelGeneratorSettings voidSettings = registryAccess
                        .registryOrThrow(Registry.FLAT_LEVEL_GENERATOR_PRESET_REGISTRY)
                        .getHolderOrThrow(FlatLevelGeneratorPresets.THE_VOID).value().settings();
                return WorldGenSettings.replaceOverworldGenerator(registryAccess, base,
                        new FlatLevelSource(
                                registryAccess.registryOrThrow(Registry.STRUCTURE_SET_REGISTRY),
                                voidSettings));
            }
            case FLAT:
            default:
                return presets.getHolderOrThrow(WorldPresets.FLAT).value()
                        .createWorldGenSettings(seed, true, false);
        }
    }
}
