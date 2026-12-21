package com.chunkporter.core.legacyid;

import java.io.IOException;
import java.nio.file.Path;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Builds and validates the <b>1.7.10</b> {@code level.dat} for the programmatic
 * new-world flow — the era counterpart of {@link LegacyLevelDat}. The field set
 * was verified against the real vanilla 1.7.10 client jar (constant pool of
 * {@code WorldInfo}, obf {@code ays}; recorded in {@code docs/era-1.7.10.md}
 * §1/§7): {@code RandomSeed, generatorName, generatorVersion, generatorOptions,
 * GameType, MapFeatures, SpawnX/Y/Z, Time, DayTime, LastPlayed, SizeOnDisk,
 * LevelName, version, rainTime, raining, thunderTime, thundering, hardcore,
 * initialized, allowCommands, Player, Dimension, GameRules}. <b>No
 * {@code DataVersion}</b> — the string constant does not exist anywhere in the
 * 1.7.10 jar, so a {@code DataVersion} tag in a level.dat handed to this class is
 * rejected as a wrong-era artifact, never merged or silently dropped.
 *
 * <p>The 1.7.10 {@code GameRules} default set (constant pool of {@code GameRules},
 * obf {@code agy}) is: {@code doFireTick, mobGriefing, keepInventory,
 * doMobSpawning, doMobLoot, doTileDrops, commandBlockOutput, naturalRegeneration,
 * doDaylightCycle}. Rules introduced after 1.7.10 ({@code doWeatherCycle},
 * {@code randomTickSpeed}, ...) are not written.</p>
 *
 * <p>Pure Java 8, no Minecraft dependency; gzip write/read is shared with
 * {@link LegacyLevelDat} (the container format is identical across eras).</p>
 */
public final class Legacy7LevelDat {

    /** {@code level.dat} version tag for Anvil saves (1.7.10 reads only this). */
    public static final int ANVIL_VERSION = 19133;
    /** Vanilla creative game type (the import flow's world, like 1.20.1). */
    public static final int GAME_TYPE_CREATIVE = 1;

    private Legacy7LevelDat() {
    }

    /**
     * Builds the {@code {Data: {...}}} root of a fresh 1.7.10 world.
     *
     * @param levelName world display name (already sanitized by the caller)
     * @param seed world seed ({@code RandomSeed})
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
        data.put("LevelName", new NbtString(levelName));
        data.put("RandomSeed", new NbtLong(seed));
        data.put("generatorName", new NbtString("default"));
        data.put("generatorVersion", new NbtInt(1));
        data.put("generatorOptions", new NbtString(""));
        data.put("GameType", new NbtInt(gameType));
        data.put("MapFeatures", new NbtByte((byte) 1));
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
        data.put("rainTime", new NbtInt(100000));
        data.put("raining", new NbtByte((byte) 0));
        data.put("thunderTime", new NbtInt(100000));
        data.put("thundering", new NbtByte((byte) 0));
        NbtCompound rules = new NbtCompound();
        rules.put("doFireTick", new NbtString("true"));
        rules.put("mobGriefing", new NbtString("true"));
        rules.put("keepInventory", new NbtString("false"));
        rules.put("doMobSpawning", new NbtString("true"));
        rules.put("doMobLoot", new NbtString("true"));
        rules.put("doTileDrops", new NbtString("true"));
        rules.put("commandBlockOutput", new NbtString("true"));
        rules.put("naturalRegeneration", new NbtString("true"));
        rules.put("doDaylightCycle", new NbtString("true"));
        data.put("GameRules", rules);
        if (extras != null) {
            for (java.util.Map.Entry<String, NbtTag> entry : extras.entries()) {
                data.put(entry.getKey(), entry.getValue());
            }
        }
        NbtCompound root = new NbtCompound();
        root.put("Data", data);
        return root;
    }

    /**
     * Validates the fields the 1.7.10 save loader requires before it accepts the
     * world: gzip NBT root with a {@code Data} compound, {@code version == 19133},
     * <b>no</b> {@code DataVersion} tag (wrong era), a non-empty {@code LevelName},
     * spawn coordinates and a compound {@code GameRules}. Used by the world
     * creator before handing the directory over and by the {@code qa/T36/
     * anvil-legacy.txt} failure capture.
     */
    public static void validate(NbtCompound root) throws CportFormatException {
        NbtCompound data = root.getCompound("Data");
        if (data == null || data.size() == 0) {
            throw new CportFormatException("level.dat has no 'Data' compound");
        }
        NbtTag dataVersion = data.get("DataVersion");
        if (dataVersion != null) {
            throw new CportFormatException("level.dat carries a DataVersion tag: that is"
                    + " not a 1.7.10 world (1.7.10's WorldInfo has no DataVersion);"
                    + " the file was written by a later era");
        }
        NbtTag version = data.get("version");
        if (!(version instanceof NbtInt) || ((NbtInt) version).value() != ANVIL_VERSION) {
            throw new CportFormatException("level.dat 'version' must be " + ANVIL_VERSION
                    + " (Anvil); the 1.7.10 save loader cannot open this file");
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
        if (!(data.get("GameRules") instanceof NbtCompound)) {
            throw new CportFormatException("level.dat needs a 'GameRules' compound");
        }
        if (!(data.get("RandomSeed") instanceof NbtLong)) {
            throw new CportFormatException("level.dat needs long 'RandomSeed'");
        }
    }

    /** Writes the root gzipped (the format the 1.7.10 save loader reads). */
    public static void write(Path levelDatFile, NbtCompound root) throws IOException,
            CportFormatException {
        LegacyLevelDat.write(levelDatFile, root);
    }

    /** Reads a {@code level.dat} back (gzip NBT, any root name). */
    public static NbtCompound read(Path levelDatFile) throws IOException,
            CportFormatException {
        return LegacyLevelDat.read(levelDatFile);
    }
}
