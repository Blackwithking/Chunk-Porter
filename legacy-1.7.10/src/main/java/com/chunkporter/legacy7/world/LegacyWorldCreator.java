package com.chunkporter.legacy7.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.legacyid.Legacy7LevelDat;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.WorldNaming;

/**
 * Programmatic new-world creation for 1.7.10 — the era equivalent of the 1.20.1
 * {@code WorldStem}/{@code PrimaryLevelData} pipeline and the direct counterpart
 * of legacy-1.12.2's creator. 1.7.10 has no public creation API either; internally
 * the game builds a save directory holding a gzipped {@code level.dat}
 * ({@code WorldInfo} layout, Anvil version 19133, no DataVersion — see
 * {@code docs/era-1.7.10.md} §1/§7) plus the {@code region/} folder, then opens it
 * through {@code AnvilSaveHandler} + {@code WorldServer}. Since {@code level.dat}
 * is a plain NBT file, the whole flow runs identically offline (harness) and
 * in-game.
 *
 * <p>The created world is a fresh creative default world named by the shared
 * {@link WorldNaming} rule; the source identity is stored under
 * {@code Data.ChunkPorterSource} (vanilla ignores unknown tags), and the import
 * writes into its {@code region/} folder.</p>
 */
public final class LegacyWorldCreator {

    private LegacyWorldCreator() {
    }

    /** Created-world handle for the command flow. */
    public static final class CreatedWorld {
        public final Path worldDir;
        public final Path regionDir;
        public final String name;

        CreatedWorld(Path worldDir, Path regionDir, String name) {
            this.worldDir = worldDir;
            this.regionDir = regionDir;
            this.name = name;
        }
    }

    /**
     * Creates the save directory + {@code level.dat} under {@code savesDir}.
     *
     * @param source the captured source identity (server or save mark)
     * @param centerX/Z center chunk of the exported range (world naming input)
     * @param spawnX/Y/Z spawn block coordinates (the range center surface)
     */
    public static CreatedWorld create(Path savesDir, SourceMark source, int centerX,
            int centerZ, int spawnX, int spawnY, int spawnZ, LocalDateTime capturedAt,
            String nameOverride) throws IOException, CportFormatException {
        if (savesDir == null || source == null) {
            throw new IllegalArgumentException("savesDir and source must be given");
        }
        String baseName = nameOverride != null && !nameOverride.isEmpty()
                ? WorldNaming.override(nameOverride)
                : WorldNaming.name(source.kind() == SourceMark.Kind.SERVER
                        ? source.name() : source.saveName().orElse(WorldNaming.UNKNOWN_SOURCE),
                        centerX << 4, centerZ << 4, capturedAt);
        List<String> existing = new ArrayList<String>();
        if (Files.isDirectory(savesDir)) {
            try (java.util.stream.Stream<Path> children = Files.list(savesDir)) {
                for (Path child : (Iterable<Path>) children::iterator) {
                    existing.add(child.getFileName().toString());
                }
            }
        }
        String name = WorldNaming.resolveClash(existing, baseName);

        Path worldDir = savesDir.resolve(name);
        if (Files.exists(worldDir)) {
            throw new IllegalStateException("world directory clash not resolved: " + name);
        }
        Files.createDirectories(worldDir);

        NbtCompound extras = new NbtCompound();
        extras.put("ChunkPorterSource", source.toNbt());
        long lastPlayed = capturedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        // spawn on the surface: 1.7.10 worlds start with Y=0 terrain at generation;
        // the height is refined by the game on first load, the written value is the
        // documented seed position
        NbtCompound root = Legacy7LevelDat.create(name, source.capturedAtEpochMillis(),
                Legacy7LevelDat.GAME_TYPE_CREATIVE, spawnX, spawnY, spawnZ, lastPlayed,
                extras);
        Legacy7LevelDat.validate(root);
        Path levelDat = worldDir.resolve("level.dat");
        Legacy7LevelDat.write(levelDat, root);
        // immediate read-back verification: a corrupt level.dat would otherwise
        // only surface at game startup
        Legacy7LevelDat.validate(Legacy7LevelDat.read(levelDat));

        Path regionDir = Files.createDirectories(worldDir.resolve("region"));
        return new CreatedWorld(worldDir, regionDir, name);
    }
}
