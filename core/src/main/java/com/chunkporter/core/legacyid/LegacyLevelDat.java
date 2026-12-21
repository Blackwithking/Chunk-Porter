package com.chunkporter.core.legacyid;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Builds, writes and validates the 1.12.2 {@code level.dat} for the programmatic
 * new-world flow. 1.12 has no {@code WorldStem}/{@code LevelSettings} pipeline:
 * a world is created by writing a save directory containing a gzipped NBT file
 * whose root holds one {@code Data} compound in the {@code WorldInfo} layout
 * layout — version 19133 (Anvil), {@code DataVersion} 1343 (1.12.2). The game
 * constructs its in-memory {@code WorldInfo} from exactly these fields on first
 * load, so the written file must carry all of them (a level.dat missing
 * {@code version} or {@code LevelName} is rejected at startup — see
 * {@code qa/T34/level-dat.txt} for the deliberate failure capture).
 *
 * <p>Pure Java 8, no Minecraft dependency: the import flow runs both in-game and
 * in the offline harness through the same code.</p>
 */
public final class LegacyLevelDat {

    /** {@code level.dat} version tag for Anvil saves (1.12 reads only this). */
    public static final int ANVIL_VERSION = 19133;
    /** 1.12.2 data version written into new level.dat files. */
    public static final int DATA_VERSION_1_12_2 = LegacyNumericCodec.LAST_DATA_VERSION_1_12;
    /** Vanilla creative game type (the import flow's world, like 1.20.1). */
    public static final int GAME_TYPE_CREATIVE = 1;

    private LegacyLevelDat() {
    }

    /**
     * Builds the {@code {Data: {...}}} root of a fresh 1.12.2 world.
     *
     * @param levelName world display name (already sanitized by the caller)
     * @param seed world seed
     * @param gameType vanilla game type id (see {@link #GAME_TYPE_CREATIVE})
     * @param spawnX/Y/Z spawn block coordinates
     * @param lastPlayed epoch millis ({@code LastPlayed})
     * @param extras additional fields written into the {@code Data} compound
     *        verbatim (e.g. the source mark); vanilla ignores unknown fields
     */
    public static NbtCompound create(String levelName, long seed, int gameType,
            int spawnX, int spawnY, int spawnZ, long lastPlayed, NbtCompound extras) {
        if (levelName == null || levelName.isEmpty()) {
            throw new IllegalArgumentException("levelName must not be empty");
        }
        NbtCompound data = new NbtCompound();
        data.put("version", new NbtInt(ANVIL_VERSION));
        data.put("DataVersion", new NbtInt(DATA_VERSION_1_12_2));
        data.put("LevelName", new NbtString(levelName));
        data.put("RandomSeed", new NbtLong(seed));
        data.put("generatorName", new NbtString("default"));
        data.put("generatorVersion", new NbtInt(1));
        data.put("MapFeatures", new NbtByte((byte) 1));
        data.put("GameType", new NbtInt(gameType));
        data.put("hardcore", new NbtByte((byte) 0));
        data.put("allowCommands", new NbtByte((byte) (gameType == 0 ? 0 : 1)));
        data.put("initialized", new NbtByte((byte) 1));
        data.put("Time", new NbtLong(0L));
        data.put("DayTime", new NbtLong(0L));
        data.put("SizeOnDisk", new NbtLong(0L));
        data.put("LastPlayed", new NbtLong(lastPlayed));
        data.put("SpawnX", new NbtInt(spawnX));
        data.put("SpawnY", new NbtInt(spawnY));
        data.put("SpawnZ", new NbtInt(spawnZ));
        NbtCompound rules = new NbtCompound();
        rules.put("doDaylightCycle", new NbtString("true"));
        rules.put("doFireTick", new NbtString("true"));
        rules.put("doMobLoot", new NbtString("true"));
        rules.put("doMobSpawning", new NbtString("true"));
        rules.put("doTileDrops", new NbtString("true"));
        rules.put("doWeatherCycle", new NbtString("true"));
        rules.put("keepInventory", new NbtString("false"));
        rules.put("mobGriefing", new NbtString("true"));
        rules.put("randomTickSpeed", new NbtString("3"));
        rules.put("commandBlockOutput", new NbtString("true"));
        data.put("GameRules", rules);
        if (extras != null) {
            for (java.util.Map.Entry<String, com.chunkporter.core.nbt.NbtTag> entry
                    : extras.entries()) {
                data.put(entry.getKey(), entry.getValue());
            }
        }
        NbtCompound root = new NbtCompound();
        root.put("Data", data);
        return root;
    }

    /**
     * Validates the fields a 1.12.2 save loader requires before it accepts the
     * world: gzip NBT root with a {@code Data} compound, {@code version == 19133},
     * a {@code DataVersion} inside the 1.12 band, a non-empty {@code LevelName},
     * spawn coordinates and a compound {@code GameRules}. Used by the world
     * creator before handing the directory over and by the {@code qa/T34/
     * level-dat.txt} failure capture.
     */
    public static void validate(NbtCompound root) throws CportFormatException {
        NbtCompound data = root.getCompound("Data");
        if (data == null || data.size() == 0) {
            throw new CportFormatException("level.dat has no 'Data' compound");
        }
        NbtTag version = data.get("version");
        if (!(version instanceof NbtInt) || ((NbtInt) version).value() != ANVIL_VERSION) {
            throw new CportFormatException("level.dat 'version' must be " + ANVIL_VERSION
                    + " (Anvil); a wrong version is rejected by the 1.12 save loader");
        }
        NbtTag dataVersion = data.get("DataVersion");
        if (!(dataVersion instanceof NbtInt)
                || !LegacyNumericCodec.isSupportedDataVersion(((NbtInt) dataVersion).value())) {
            throw new CportFormatException("level.dat 'DataVersion' must be inside the "
                    + "1.12 band (" + LegacyNumericCodec.FIRST_DATA_VERSION_1_12 + ".."
                    + LegacyNumericCodec.LAST_DATA_VERSION_1_12 + ")");
        }
        String levelName = data.getString("LevelName");
        if (levelName == null || levelName.isEmpty()) {
            throw new CportFormatException("level.dat needs a non-empty 'LevelName'");
        }
        for (String key : new String[] { "SpawnX", "SpawnY", "SpawnZ" }) {
            if (!(data.get(key) instanceof NbtInt)) {
                throw new CportFormatException("level.dat needs int '" + key + "'");
            }
        }
        if (data.get("GameRules") == null) {
            throw new CportFormatException("level.dat needs a 'GameRules' compound");
        }
    }

    /** Writes the root gzipped (the format the 1.12 save loader reads). */
    public static void write(Path levelDatFile, NbtCompound root) throws IOException,
            CportFormatException {
        Path parent = levelDatFile.toAbsolutePath().getParent();
        if (parent != null) {
            parent.toFile().mkdirs();
        }
        OutputStream out = new GZIPOutputStream(Files.newOutputStream(levelDatFile), 8192);
        try {
            NbtWriter.writeRoot(out, "", root);
        } finally {
            out.close();
        }
    }

    /** Reads a {@code level.dat} back (gzip NBT, any root name). */
    public static NbtCompound read(Path levelDatFile) throws IOException,
            CportFormatException {
        InputStream in = new GZIPInputStream(Files.newInputStream(levelDatFile), 8192);
        try {
            return NbtReader.readRoot(in).compound();
        } finally {
            in.close();
        }
    }
}
