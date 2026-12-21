package com.chunkporter.forge.world;

import com.chunkporter.core.anvil.CanonicalChunkParser;
import com.chunkporter.core.cache.CacheBucket;
import com.chunkporter.core.cache.CacheEntryCodec;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Test data for T13 (1.17.1 target): three real cached chunks when the recording
 * cache exists, plus fully synthetic canonical chunks for entity/tick/shift coverage
 * (the cache only stores block state and block entities; entities are layered on top).
 *
 * <p>1.17 drift: the canonical fixtures carry the fixed 16-section Y 0..15 window
 * (the only shape a 1.17 target accepts — the recording cache's 24-section Y=-4
 * window is a 1.18 shape) and stamp 1.17.1 source/loader/version values.
 * Biomes stay the 1024-entry per-4×4×4-cell containers (unchanged since 1.15);
 * entities live at the canonical root and are written to the entities region by
 * the 1.17 writer.</p>
 */
final class T13Fixtures {

    static final String DIMENSION = "minecraft:overworld";
    static final String SOURCE_ID = "localhost:25565";

    private static final int[][] REAL_CHUNKS = {{0, 0}, {1, 0}, {0, 1}};

    private T13Fixtures() {
    }

    /** The Minecraft recording cache root, or {@code null} when this machine has none. */
    static Path cacheRoot() {
        Path root = Paths.get(System.getProperty("user.home"),
                ".minecraft", "chunkporter", "cache");
        return Files.isDirectory(root) ? root : null;
    }

    /**
     * Three real chunks from the recording cache (0,0 / 1,0 / 0,1), or {@code null}
     * when the cache or any of those entries is absent. Read-only: no cache file or
     * manifest is touched.
     */
    static CportContainer realContainer() throws IOException, CportFormatException {
        Path root = cacheRoot();
        if (root == null) {
            return null;
        }
        Path bucket = root.resolve(new CacheBucket(SOURCE_ID, DIMENSION).encodedName());
        List<ChunkEntry> entries = new ArrayList<ChunkEntry>();
        for (int[] p : REAL_CHUNKS) {
            Path file = bucket.resolve(p[0] + "_" + p[1] + ".nbt.gz");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            CapturedChunk chunk = CacheEntryCodec.read(file).chunk();
            entries.add(new ChunkEntry(p[0], p[1], CanonicalChunkParser.toCanonical(chunk)));
        }
        return container(header(0, 0, 1), entries);
    }

    /** Real cache when available (documented in the QA report), else synthetic terrain. */
    static CportContainer baseContainer() throws IOException, CportFormatException {
        CportContainer real = realContainer();
        return real != null ? real : syntheticContainer();
    }

    /** Three synthetic chunks with a stone platform at the bottom of each column. */
    static CportContainer syntheticContainer() throws CportFormatException {
        List<ChunkEntry> entries = new ArrayList<ChunkEntry>();
        for (int[] p : REAL_CHUNKS) {
            entries.add(new ChunkEntry(p[0], p[1], syntheticChunk(p[0], p[1])));
        }
        return container(header(0, 0, 1), entries);
    }

    /**
     * One synthetic chunk at ({@code chunkX},{@code chunkZ}) carrying a chest block
     * entity, a zombie entity, a block tick and a fluid tick at known coordinates.
     */
    static CportContainer shiftingContainer() throws CportFormatException {
        int x = 5;
        int z = 7;
        NbtCompound data = syntheticChunk(x, z);
        NbtList blockEntities = new NbtList();
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("minecraft:chest"));
        chest.put("x", new NbtInt(x * 16 + 3));
        chest.put("y", new NbtInt(10));
        chest.put("z", new NbtInt(z * 16 + 4));
        chest.put("LootTable", new NbtString("minecraft:chests/simple_dungeon"));
        blockEntities.add(chest);
        data.put("block_entities", blockEntities);

        NbtList entities = new NbtList();
        entities.add(entity("11111111-1111-1111-1111-111111111111",
                x * 16 + 1.5D, 11.0D, z * 16 + 2.5D));
        data.put("Entities", entities);

        NbtList blockTicks = new NbtList();
        blockTicks.add(tick("minecraft:redstone_wire", 1, x * 16 + 2, 10, z * 16 + 3));
        data.put("block_ticks", blockTicks);
        NbtList fluidTicks = new NbtList();
        fluidTicks.add(tick("minecraft:water", 2, x * 16 + 5, 9, z * 16 + 6));
        data.put("fluid_ticks", fluidTicks);

        List<ChunkEntry> entries = new ArrayList<ChunkEntry>();
        entries.add(new ChunkEntry(x, z, data));
        return container(header(x, z, 0), entries);
    }

    /** A single zombie entity compound with a {@code UUID} IntArray. */
    static NbtCompound entity(String uuid, double x, double y, double z) {
        NbtCompound entity = new NbtCompound();
        entity.put("id", new NbtString("minecraft:zombie"));
        NbtList pos = new NbtList();
        pos.add(new NbtDouble(x));
        pos.add(new NbtDouble(y));
        pos.add(new NbtDouble(z));
        entity.put("Pos", pos);
        entity.put("UUID", uuidTag(uuid));
        return entity;
    }

    /** Entity UUID NBT: an IntArray of four big-endian ints. */
    static NbtIntArray uuidTag(String uuid) {
        String hex = uuid.replace("-", "");
        int[] parts = new int[4];
        for (int i = 0; i < 4; i++) {
            parts[i] = (int) Long.parseUnsignedLong(hex.substring(i * 8, i * 8 + 8), 16);
        }
        return new NbtIntArray(parts);
    }

    /**
     * Gives chunk ({@code chunkX},{@code chunkZ}) a vertical biome split: the
     * bottom cell layer (y=0) of every section turns into desert, everything
     * above stays plains. The canonical biome container is written in its packed
     * non-straddling form (palette [plains, desert], 1 bit per cell, 64 cells).
     */
    static CportContainer withVerticalBiomes(CportContainer base, int chunkX, int chunkZ) {
        List<ChunkEntry> entries = new ArrayList<ChunkEntry>();
        for (ChunkEntry entry : base.chunks()) {
            NbtCompound data = entry.data();
            if (entry.x() == chunkX && entry.z() == chunkZ) {
                NbtList sections = data.getList("sections");
                for (NbtTag tag : sections) {
                    NbtCompound section = (NbtCompound) tag;
                    NbtCompound biomes = new NbtCompound();
                    NbtList palette = new NbtList();
                    palette.add(new NbtString("minecraft:plains"));
                    palette.add(new NbtString("minecraft:desert"));
                    biomes.put("palette", palette);
                    // 64 cells at 1 bit each, one long: cells 0..15 (the y=0 layer)
                    // are index 1 (desert), the rest index 0 (plains).
                    long bits = 0L;
                    for (int cell = 0; cell < 16; cell++) {
                        bits |= 1L << cell;
                    }
                    biomes.put("data", new NbtLongArray(new long[] {bits}));
                    section.put("biomes", biomes);
                }
            }
            entries.add(new ChunkEntry(entry.x(), entry.z(), data));
        }
        return container(base.header(), entries);
    }

    static CportContainer withEntity(CportContainer base, int chunkX, int chunkZ, double x, double y,
                                     double z) {
        List<ChunkEntry> entries = new ArrayList<ChunkEntry>();
        for (ChunkEntry entry : base.chunks()) {
            NbtCompound data = entry.data();
            if (entry.x() == chunkX && entry.z() == chunkZ) {
                NbtList entities = new NbtList();
                entities.add(entity("22222222-2222-2222-2222-222222222222", x, y, z));
                data.put("Entities", entities);
            }
            entries.add(new ChunkEntry(entry.x(), entry.z(), data));
        }
        return container(base.header(), entries);
    }

    // ---------------------------------------------------------------- builders

    private static CportHeader header(int centerX, int centerZ, int radius)
            throws CportFormatException {
        return CportHeader.radius("1.17.1", "forge-37.1.1",
                ModFingerprint.of(java.util.Collections.singletonList("chunkporter@1.0.0-alpha.1")),
                DIMENSION, centerX, centerZ, radius, CportHeader.COORD_MODE_ORIGINAL);
    }

    private static CportContainer container(CportHeader header, List<ChunkEntry> entries) {
        CportContainer container = new CportContainer(header);
        for (ChunkEntry entry : entries) {
            container.add(entry);
        }
        return container;
    }

    /** Fully synthetic canonical chunk: 16 sections (Y 0..15), stone floor, plains biome. */
    static NbtCompound syntheticChunk(int chunkX, int chunkZ) {
        NbtList sections = new NbtList();
        for (int sectionY = 0; sectionY <= 15; sectionY++) {
            NbtCompound section = new NbtCompound();
            section.put("Y", new NbtByte((byte) sectionY));

            NbtCompound blockStates = new NbtCompound();
            NbtList palette = new NbtList();
            if (sectionY == 0) {
                palette.add(blockPaletteEntry("minecraft:stone"));
                palette.add(blockPaletteEntry("minecraft:air"));
                blockStates.put("palette", palette);
                blockStates.put("data", new NbtLongArray(floorData()));
            } else {
                palette.add(blockPaletteEntry("minecraft:air"));
                blockStates.put("palette", palette);
            }
            section.put("block_states", blockStates);

            NbtCompound biomes = new NbtCompound();
            NbtList biomePalette = new NbtList();
            biomePalette.add(new NbtString("minecraft:plains"));
            biomes.put("palette", biomePalette);
            section.put("biomes", biomes);
            sections.add(section);
        }

        NbtCompound data = new NbtCompound();
        data.put("sections", sections);
        data.put("block_entities", new NbtList());
        data.put("Entities", new NbtList());
        data.put("Heightmaps", new NbtCompound());
        data.put("Status", new NbtString("minecraft:full"));
        data.put("DataVersion", new NbtInt(Legacy17Composer.DATA_VERSION));
        return data;
    }

    private static NbtCompound blockPaletteEntry(String name) {
        NbtCompound entry = new NbtCompound();
        entry.put("Name", new NbtString(name));
        return entry;
    }

    /** 4-bit canonical palette indices: stone for the two lowest cell layers, air above. */
    private static long[] floorData() {
        long[] data = new long[256];
        int perLong = 16;
        for (int cell = 0; cell < 4096; cell++) {
            int localY = cell >> 8;
            int index = localY < 2 ? 0 : 1;
            data[cell / perLong] |= ((long) index) << ((cell % perLong) * 4);
        }
        return data;
    }

    private static NbtCompound tick(String id, int delay, int x, int y, int z) {
        NbtCompound tick = new NbtCompound();
        tick.put("i", new NbtString(id));
        tick.put("x", new NbtInt(x));
        tick.put("y", new NbtInt(y));
        tick.put("z", new NbtInt(z));
        tick.put("t", new NbtInt(delay));
        tick.put("p", new NbtInt(0));
        return tick;
    }

    /** Deep-copies a tag tree (the shared canonical data must not be mutated by tests). */
    static NbtTag deepCopy(NbtTag tag) {
        switch (tag.type()) {
            case COMPOUND: {
                NbtCompound out = new NbtCompound();
                for (java.util.Map.Entry<String, NbtTag> entry : ((NbtCompound) tag).entries()) {
                    out.put(entry.getKey(), deepCopy(entry.getValue()));
                }
                return out;
            }
            case LIST: {
                NbtList out = new NbtList();
                for (NbtTag child : (NbtList) tag) {
                    out.add(deepCopy(child));
                }
                return out;
            }
            default:
                return tag;
        }
    }
}
