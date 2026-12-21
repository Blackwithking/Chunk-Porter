package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;
import org.apache.logging.log4j.LogManager;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldPreset;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.apache.logging.log4j.Logger;

/**
 * Programmatic world creation for {@code /chunkporter import} (T12, 1.17.1).
 *
 * <p>Four phases, all on the client thread:</p>
 *
 * <ol>
 *   <li><b>close the source session</b> - {@link SourceSession} captures the D20
 *       mark first (the world/server handles disappear with the session), then
 *       saves and quits like vanilla, so no integrated server is alive.</li>
 *   <li><b>name the target world</b> - the 1.17.1 vanilla chain has no unloaded
 *       world object ({@code Minecraft#loadLevel} loads an existing save in one
 *       step), so phase 2 only picks a free save id and records the
 *       {@link LevelSettings}/{@link WorldGenSettings}; no directory is created
 *       yet.</li>
 *   <li><b>import seam</b> - {@link RegionWriter#write(CreatedWorld, boolean)}
 *       creates the save directory, writes the offline region/entities files and
 *       picks the spawn. T12 ships {@link NoopRegionWriter}.</li>
 *   <li><b>load</b> - the phase 4 code builds a {@link PrimaryLevelData} from the
 *       recorded settings <em>with the writer's spawn</em>, writes it to
 *       {@code level.dat} through {@code LevelStorageAccess#saveDataTag}, then
 *       {@code Minecraft#loadLevel(String)} opens the save: vanilla reads the
 *       saved level data instead of creating a fresh world. The D20 mark is then
 *       flushed to world data, and the optional {@code beforePlayerJoin} hook
 *       runs (T13 uses it for the relight wait).</li>
 * </ol>
 *
 * <p>1.17.1 drift vs 1.18.2: no {@code WorldStem}/{@code WorldLoader}, no
 * {@code PackRepository} wiring and no per-world registries — the world
 * generation rides on the client-side {@link WorldPreset} presets
 * ({@code NORMAL}/{@code FLAT}); {@code THE_VOID} has no 1.17 preset and falls
 * back to an empty-layer superflat with the void biome (documented in
 * {@link WorldGenerator#THE_VOID}), the same fallback the 1.14/1.15 targets use.
 * The four phases above are otherwise identical to the 1.18.2 flow.</p>
 *
 * <p>Nothing here hand-edits {@code level.dat} beyond the vanilla
 * {@code saveDataTag} call, and nothing overwrites an existing save:
 * {@link WorldNaming#resolveClash} plus {@code LevelStorageSource#levelExists}
 * pick a free name first.</p>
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

        LevelStorageSource levelSource = minecraft.getLevelSource();
        String levelId = chooseLevelId(levelSource, baseName);
        Path saveDir = levelSource.getBaseDir().resolve(levelId);
        if (levelSource.levelExists(levelId)) {
            throw new IllegalStateException("world directory already exists: " + levelId);
        }

        LevelSettings settings = new LevelSettings(levelId, GameType.CREATIVE, false,
                Difficulty.NORMAL, true, new GameRules(), DataPackConfig.DEFAULT);
        long seed = new Random().nextLong();
        WorldGenSettings worldGenSettings = worldGenSettings(generator, seed);

        long now = System.currentTimeMillis();
        LOGGER.info("Chunk Porter created world '{}' ({}), save dir {}, import {}, center {},{}",
                levelId, generator.id(), saveDir, importFile, centerX, centerZ);
        return new CreatedWorld(levelId, saveDir, importFile, centerX, centerZ,
                settings, worldGenSettings, sourceMark, generator, now);
    }

    /**
     * Phase 4: materialise {@code level.dat} (including the writer's spawn), then
     * open the save through vanilla's own {@code loadLevel} loader, persist the
     * D20 mark and run the caller's pre-join hook (optional).
     */
    public void loadWorld(CreatedWorld world, Runnable beforePlayerJoin) {
        LevelStorageSource levelSource = minecraft.getLevelSource();
        LevelStorageSource.LevelStorageAccess access;
        try {
            access = levelSource.createAccess(world.levelId());
        } catch (java.io.IOException e) {
            throw new IllegalStateException("cannot open a storage session for the created world '"
                    + world.levelId() + "'", e);
        }
        // The spawn the writer picked rides on the level data: vanilla reads it
        // from level.dat, so the loaded world opens around the imported range.
        PrimaryLevelData data = new PrimaryLevelData(world.levelSettings(),
                world.worldGenSettings(), com.mojang.serialization.Lifecycle.stable());
        if (world.spawnPos() != null) {
            data.setSpawn(world.spawnPos(), 0.0F);
        }
        access.saveDataTag(RegistryAccess.builtin(), data);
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
     * Builds the world generation settings for the configured generator.
     * {@code NORMAL} and {@code FLAT} use the vanilla client presets; THE_VOID is
     * the empty-layer flat variant (no preset exists in 1.17).
     */
    /**
     * Builds the 1.17 world generation settings for the configured generator.
     * {@code NORMAL} uses the vanilla client preset; FLAT and THE_VOID are hand-built
     * {@link FlatLevelSource}s (1.17's {@code WorldPreset.FLAT} is private and there
     * is no void preset at all): classic-flat layers for FLAT, an empty layer list
     * with the void biome for THE_VOID.
     */
    private static WorldGenSettings worldGenSettings(WorldGenerator generator, long seed) {
        RegistryAccess.RegistryHolder builtin = RegistryAccess.builtin();
        switch (generator) {
            case NORMAL:
                return WorldPreset.NORMAL.create(builtin, seed, true, false);
            case THE_VOID:
            default: {
                Registry<net.minecraft.world.level.biome.Biome> biomes = BuiltinRegistries.BIOME;
                FlatLevelGeneratorSettings defaultFlat = FlatLevelGeneratorSettings.getDefault(biomes);
                FlatLevelGeneratorSettings flat = defaultFlat
                        .withLayers(java.util.Collections.emptyList(), defaultFlat.structureSettings());
                flat.setBiome(() -> biomes.getOrThrow(Biomes.THE_VOID));
                return withOverworld(builtin, seed, new FlatLevelSource(flat));
            }
        }
    }

    private static WorldGenSettings withOverworld(RegistryAccess.RegistryHolder registry, long seed,
                                                  ChunkGenerator overworld) {
        MappedRegistry<DimensionType> dimensionTypes =
                (MappedRegistry<DimensionType>) registry.registryOrThrow(Registry.DIMENSION_TYPE_REGISTRY);
        MappedRegistry<LevelStem> defaults = DimensionType.defaultDimensions(
                dimensionTypes, BuiltinRegistries.BIOME,
                BuiltinRegistries.NOISE_GENERATOR_SETTINGS, seed);
        MappedRegistry<LevelStem> dimensions =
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
        } catch (java.io.IOException e) {
            LOGGER.warn("Chunk Porter: could not list existing saves in {}", baseDir, e);
        }
        return names;
    }
}
