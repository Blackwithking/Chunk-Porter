package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldPreset;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.slf4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12, 1.18.2).
 *
 * <p>Four phases, all on the client thread:</p>
 *
 * <ol>
 *   <li><b>close the source session</b> - {@link SourceSession} captures the D20
 *       mark first (the world/server handles disappear with the session), then
 *       saves and quits like vanilla, so no integrated server is alive.</li>
 *   <li><b>create the target world unloaded</b> - the 1.18.2 vanilla chain
 *       {@code LevelStorageAccess -> PackRepository -> WorldStem#load} builds the
 *       in-memory level data and registries. {@code Minecraft#loadLevel} is
 *       deliberately <em>not</em> called yet; no {@code ServerLevel} or
 *       {@code ChunkMap} exists, so region files are writable.</li>
 *   <li><b>import seam</b> - {@link RegionWriter#write(CreatedWorld, boolean)}
 *       runs while the world is unloaded. T12 ships {@link NoopRegionWriter}.</li>
 *   <li><b>load</b> - the level data (including the spawn the writer picked) is
 *       saved to {@code level.dat}, the unloaded stem/access are closed, and
 *       {@code Minecraft#loadLevel(String)} reopens the save through vanilla's own
 *       open path. The D20 mark is then flushed to world data, and the optional
 *       {@code beforePlayerJoin} hook runs (T13 uses it for the relight wait).</li>
 * </ol>
 *
 * <p>1.18.2 drift vs 1.20.1: there is no {@code WorldLoader}, no
 * {@code WorldOptions}/{@code WorldDimensions}, no {@code WorldPresets} registry
 * and no {@code WorldDataConfiguration}. Vanilla builds a new world through
 * {@code WorldPreset#create(RegistryAccess, seed, features, bonusChest)} plus
 * {@code WorldGenSettings}, and creates the stem through
 * {@code Minecraft#makeWorldStem(PackRepository, boolean, DataPackConfigSupplier,
 * WorldDataSupplier)} with a {@code WorldGenSettings.CODEC} round-trip through the
 * data-pack registries. The four phases above are otherwise identical.</p>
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
            RegistryAccess.Frozen builtin = RegistryAccess.BUILTIN.get();
            DataPackConfig dataConfig = DataPackConfig.DEFAULT;
            LevelSettings settings = new LevelSettings(levelId, GameType.CREATIVE, false,
                    Difficulty.NORMAL, true, new GameRules(), dataConfig);
            long seed = new Random().nextLong();
            WorldGenSettings worldGenSettings = worldGenSettings(builtin, generator, seed);
            final LevelSettings levelSettings = settings;

            WorldStem.WorldDataSupplier supplier = (resourceManager, loadedDataConfig) -> {
                RegistryAccess.Writable writable = RegistryAccess.builtinCopy();
                RegistryOps<JsonElement> registryOps =
                        RegistryOps.create(JsonOps.INSTANCE, builtin);
                RegistryOps<JsonElement> loadOps = RegistryOps.createAndLoad(
                        JsonOps.INSTANCE, writable, resourceManager);
                DataResult<JsonElement> encoded = WorldGenSettings.CODEC
                        .encodeStart(registryOps, worldGenSettings)
                        .setLifecycle(Lifecycle.stable());
                DataResult<WorldGenSettings> parsed = encoded.flatMap(
                        json -> WorldGenSettings.CODEC.parse(loadOps, json));
                WorldGenSettings reloaded = parsed.getOrThrow(false,
                        Util.prefix("Chunk Porter: error reading worldgen settings after"
                                + " loading data packs: ", LOGGER::error));
                PrimaryLevelData data = new PrimaryLevelData(
                        levelSettings, reloaded, parsed.lifecycle());
                return Pair.of(data, writable.freeze());
            };

            stem = minecraft.makeWorldStem(packs, false, settings::getDataPackConfig, supplier);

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
     * Phase 4: persist the created world's level data (including the writer's
     * spawn), close the unloaded handles, reopen the save through vanilla's own
     * loader, persist the D20 mark and run the caller's pre-join hook (optional).
     */
    public void loadWorld(CreatedWorld world, Runnable beforePlayerJoin) {
        try {
            world.saveAndCloseUnloaded();
        } catch (IOException e) {
            throw new IllegalStateException("cannot save the created world '"
                    + world.levelId() + "' before loading it", e);
        }
        minecraft.loadLevel(world.levelId());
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

    /**
     * 1.18.2 vanilla pack repository: built-in server data packs plus the world's
     * own {@code datapacks/} folder (mirrors {@code Minecraft#createPackRepository}).
     */
    private static PackRepository createPackRepository(
            LevelStorageSource.LevelStorageAccess access) {
        return new PackRepository(net.minecraft.server.packs.PackType.SERVER_DATA,
                new ServerPacksSource(),
                new FolderRepositorySource(
                        access.getLevelPath(LevelResource.DATAPACK_DIR).toFile(),
                        PackSource.WORLD));
    }

    /**
     * Builds the world generation settings for the configured generator from the
     * built-in registries. {@code minecraft:flat} and {@code minecraft:the_void}
     * are {@code FlatLevelSource}s; {@code minecraft:normal} uses the vanilla
     * normal preset.
     */
    private static WorldGenSettings worldGenSettings(RegistryAccess.Frozen registry,
                                                     WorldGenerator generator, long seed) {
        Registry<Biome> biomes = registry.registryOrThrow(Registry.BIOME_REGISTRY);
        Registry<StructureSet> structureSets =
                registry.registryOrThrow(Registry.STRUCTURE_SET_REGISTRY);
        switch (generator) {
            case NORMAL:
                return WorldPreset.NORMAL.create(registry, seed, true, false);
            case THE_VOID: {
                FlatLevelGeneratorSettings settings = FlatLevelGeneratorSettings
                        .getDefault(biomes, structureSets)
                        .withLayers(Collections.emptyList(), Optional.empty());
                settings.setBiome(biomes.getOrCreateHolder(Biomes.THE_VOID));
                return withOverworld(registry, seed, new FlatLevelSource(structureSets, settings));
            }
            case FLAT:
            default: {
                FlatLevelGeneratorSettings settings =
                        FlatLevelGeneratorSettings.getDefault(biomes, structureSets);
                return withOverworld(registry, seed, new FlatLevelSource(structureSets, settings));
            }
        }
    }

    private static WorldGenSettings withOverworld(RegistryAccess.Frozen registry, long seed,
                                                  ChunkGenerator overworld) {
        Registry<DimensionType> dimensionTypes =
                registry.registryOrThrow(Registry.DIMENSION_TYPE_REGISTRY);
        Registry<LevelStem> defaults = DimensionType.defaultDimensions(registry, seed);
        Registry<LevelStem> dimensions =
                WorldGenSettings.withOverworld(dimensionTypes, defaults, overworld);
        return new WorldGenSettings(seed, true, false, dimensions);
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
}
