package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import org.apache.logging.log4j.LogManager;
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
import net.minecraft.resources.RegistryReadOps;
import net.minecraft.resources.RegistryWriteOps;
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
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;
import org.apache.logging.log4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12, 1.16.5).
 *
 * <p>Four phases, all on the client thread:</p>
 *
 * <ol>
 *   <li><b>close the source session</b> - {@link SourceSession} captures the D20
 *       mark first (the world/server handles disappear with the session), then
 *       saves and quits like vanilla, so no integrated server is alive.</li>
 *   <li><b>create the target world unloaded</b> - the 1.16.5 vanilla chain
 *       {@code LevelStorageAccess -> PackRepository -> Minecraft#makeServerStem}
 *       builds the in-memory level data and data-pack registries.
 *       {@code Minecraft#loadLevel} is deliberately <em>not</em> called yet; no
 *       {@code ServerLevel} or {@code ChunkMap} exists, so region files are
 *       writable.</li>
 *   <li><b>import seam</b> - {@link RegionWriter#write(CreatedWorld, boolean)}
 *       runs while the world is unloaded. T12 ships {@link NoopRegionWriter}.</li>
 *   <li><b>load</b> - the level data (including the spawn the writer picked) is
 *       saved to {@code level.dat}, the unloaded stem/access are closed, and
 *       {@code Minecraft#loadLevel(String)} reopens the save through vanilla's
 *       own open path. The D20 mark is then flushed to world data, and the
 *       optional {@code beforePlayerJoin} hook runs (T13 uses it for the relight
 *       wait).</li>
 * </ol>
 *
 * <p>1.16.5 drift vs 1.18.2: there is no {@code WorldStem} (the 1.16-era type is
 * {@code Minecraft$ServerStem}), no {@code WorldLoader}, no
 * {@code WorldOptions}/{@code WorldDimensions}, no {@code WorldPresets} registry
 * and no {@code StructureSet} registry. Vanilla builds a new world through
 * {@code WorldPreset#create(RegistryHolder, seed, features, bonusChest)} plus a
 * {@code WorldGenSettings.CODEC} round-trip through the data-pack registries
 * ({@code RegistryWriteOps} / {@code RegistryReadOps}, exactly what the private
 * {@code Minecraft#createLevelData} does); this class mirrors that chain instead
 * of calling it (private). The four phases above are otherwise identical.</p>
 *
 * <p>1.16.5 has no void world preset (removed from the GUI in 1.16), so
 * {@code THE_VOID} falls back to an empty-layer superflat (documented in
 * {@link #worldGenSettings(RegistryAccess.RegistryHolder, WorldGenerator, long)}).
 * Nothing here writes {@code level.dat} by hand and nothing overwrites an
 * existing save: {@link WorldNaming#resolveClash} plus
 * {@code LevelStorageSource#levelExists} pick a free name first.</p>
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
        Minecraft.ServerStem stem = null;
        try {
            access = levelSource.createAccess(levelId);
            PackRepository packs = createPackRepository(access);
            RegistryAccess.RegistryHolder builtin = RegistryAccess.builtin();
            LevelSettings settings = new LevelSettings(levelId, GameType.CREATIVE, false,
                    Difficulty.NORMAL, true, new GameRules(), DataPackConfig.DEFAULT);
            long seed = new Random().nextLong();
            WorldGenSettings worldGenSettings = worldGenSettings(builtin, generator, seed);
            final LevelSettings levelSettings = settings;
            final WorldGenSettings requestedSettings = worldGenSettings;

            // 1.16.5 mirror of the private Minecraft#createLevelData: encode the
            // requested WorldGenSettings through the data-pack registries and read
            // it back so every dynamic registry element (biomes, dimension types,
            // noise settings) the world references exists in the loaded world.
            com.mojang.datafixers.util.Function4<LevelStorageSource.LevelStorageAccess,
                    RegistryAccess.RegistryHolder,
                    net.minecraft.server.packs.resources.ResourceManager,
                    DataPackConfig, WorldData> supplier =
                    (accessArg, holder, resourceManager, dataConfig) ->
                            createLevelData(builtin, requestedSettings, levelSettings, resourceManager);

            stem = minecraft.makeServerStem(builtin, Minecraft::loadDataPacks, supplier, false, access);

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
     * 1.16.5 vanilla pack repository: built-in server data packs plus the world's
     * own {@code datapacks/} folder (mirrors the repository the integrated server
     * builds). The 1.16.5 {@code PackRepository} takes plain {@code
     * RepositorySource}s - no pack type and no explicit constructor argument.
     */
    private static PackRepository createPackRepository(
            LevelStorageSource.LevelStorageAccess access) {
        return new PackRepository(
                new ServerPacksSource(),
                new FolderRepositorySource(
                        access.getLevelPath(LevelResource.DATAPACK_DIR).toFile(),
                        PackSource.WORLD));
    }

    /**
     * 1.16.5 mirror of the private {@code Minecraft#createLevelData} (decompiled
     * and re-implemented, see the class javadoc): encode the requested worldgen
     * settings to JSON through {@code RegistryWriteOps}, then parse them back
     * through {@code RegistryReadOps} so the dynamic registries of the
     * data-pack-affected world are materialised.
     */
    private static WorldData createLevelData(RegistryAccess.RegistryHolder builtin,
                                             WorldGenSettings requested, LevelSettings settings,
                                             net.minecraft.server.packs.resources.ResourceManager resourceManager) {
        RegistryWriteOps<JsonElement> writeOps = RegistryWriteOps.create(JsonOps.INSTANCE, builtin);
        RegistryReadOps<JsonElement> readOps = RegistryReadOps.create(JsonOps.INSTANCE, resourceManager, builtin);
        DataResult<JsonElement> encoded = WorldGenSettings.CODEC
                .encodeStart(writeOps, requested)
                .setLifecycle(Lifecycle.stable());
        DataResult<WorldGenSettings> parsed = encoded.flatMap(
                json -> WorldGenSettings.CODEC.parse(readOps, json));
        Optional<WorldGenSettings> reloaded = parsed.resultOrPartial(
                Util.prefix("Chunk Porter: error reading worldgen settings after"
                        + " loading data packs: ", LOGGER::error));
        WorldGenSettings effective = reloaded.orElse(requested);
        return new PrimaryLevelData(settings, effective, parsed.lifecycle());
    }

    /**
     * Builds the world generation settings for the configured generator from the
     * built-in registries. {@code minecraft:normal} uses the vanilla normal
     * preset; {@code minecraft:flat} uses the vanilla classic-flat layers.
     * {@code THE_VOID} has no 1.16 preset (void world types were removed from the
     * GUI in 1.16), so it falls back to an empty-layer superflat: the imported
     * chunks are the content either way.
     */
    private static WorldGenSettings worldGenSettings(RegistryAccess.RegistryHolder registry,
                                                     WorldGenerator generator, long seed) {
        Registry<Biome> biomes = registry.registryOrThrow(Registry.BIOME_REGISTRY);
        switch (generator) {
            case NORMAL:
                return WorldPreset.NORMAL.create(registry, seed, true, false);
            case THE_VOID: {
                FlatLevelGeneratorSettings settings = FlatLevelGeneratorSettings
                        .getDefault(biomes)
                        .withLayers(Collections.emptyList(), flatStructureSettings(biomes));
                settings.setBiome(() -> biomes.get(Biomes.THE_VOID));
                return withOverworld(registry, seed, biomes, new FlatLevelSource(settings));
            }
            case FLAT:
            default: {
                FlatLevelGeneratorSettings settings =
                        FlatLevelGeneratorSettings.getDefault(biomes);
                return withOverworld(registry, seed, biomes, new FlatLevelSource(settings));
            }
        }
    }

    private static net.minecraft.world.level.levelgen.StructureSettings flatStructureSettings(
            Registry<Biome> biomes) {
        // Reuse the structure settings of a default flat world (the 1.16
        // FlatLevelGeneratorSettings carries them as a field, not a registry).
        return FlatLevelGeneratorSettings.getDefault(biomes).structureSettings();
    }

    private static WorldGenSettings withOverworld(RegistryAccess.RegistryHolder registry, long seed,
                                                  Registry<Biome> biomes, ChunkGenerator overworld) {
        Registry<DimensionType> dimensionTypes =
                registry.registryOrThrow(Registry.DIMENSION_TYPE_REGISTRY);
        Registry<NoiseGeneratorSettings> noiseSettings =
                registry.registryOrThrow(Registry.NOISE_GENERATOR_SETTINGS_REGISTRY);
        net.minecraft.core.MappedRegistry<LevelStem> defaults =
                DimensionType.defaultDimensions(dimensionTypes, biomes, noiseSettings, seed);
        net.minecraft.core.MappedRegistry<LevelStem> dimensions =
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
