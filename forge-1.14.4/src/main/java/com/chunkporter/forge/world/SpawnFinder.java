package com.chunkporter.forge.world;

import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtTag;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;

/**
 * Finds the spawn point for an imported chunk column without loading a world.
 *
 * <p>The import places the range so that its centre chunk is known; the spawn is the
 * block above the highest non-air block of that chunk's centre column
 * ({@code localX = 8, localZ = 8}). Air, cave air and void air count as air. If the
 * centre column is empty (a void/cave-only chunk) the whole chunk is scanned for the
 * highest non-air block so the player still lands on something solid; if the chunk is
 * completely empty the spawn falls back to one block above the world floor.</p>
 *
 * <p>All decoding is done on the canonical NBT: {@code block_states.palette} plus the
 * packed {@code block_states.data} longs, using the canonical packing rule
 * ({@code bits = max(4, ceil(log2(palette.size)))}, LSB-first, indices never spanning
 * a long). No live registry is consulted, so a chunk whose palette names the target
 * version does not know about still yields a spawn position.</p>
 */
final class SpawnFinder {

    private static final Set<String> AIR = new HashSet<String>();

    static {
        AIR.add("minecraft:air");
        AIR.add("minecraft:cave_air");
        AIR.add("minecraft:void_air");
    }

    private SpawnFinder() {
    }

    /**
     * @param chunkData canonical chunk {@code Data} of the centre chunk
     * @param chunkX    target chunk X of that data
     * @param chunkZ    target chunk Z of that data
     */
    static BlockPos find(NbtCompound chunkData, int chunkX, int chunkZ) {
        NbtList sections = chunkData.getList("sections");
        if (sections == null) {
            throw new IllegalArgumentException("canonical chunk has no sections list");
        }
        int minY = Legacy14Composer.minSectionY(sections) * 16;
        int maxY = minY + sections.size() * 16;

        int spawnY = highestInColumn(sections, chunkX * 16 + 8, chunkZ * 16 + 8, minY, maxY);
        if (spawnY == Integer.MIN_VALUE) {
            spawnY = highestInChunk(sections, minY, maxY);
        }
        if (spawnY == Integer.MIN_VALUE) {
            spawnY = minY;
        }
        return new BlockPos(chunkX * 16 + 8, spawnY + 1, chunkZ * 16 + 8);
    }

    private static int highestInColumn(NbtList sections, int worldX, int worldZ, int minY, int maxY) {
        int localX = worldX & 15;
        int localZ = worldZ & 15;
        for (int y = maxY - 1; y >= minY; y--) {
            if (isAir(sections, localX, y, localZ)) {
                continue;
            }
            return y;
        }
        return Integer.MIN_VALUE;
    }

    private static int highestInChunk(NbtList sections, int minY, int maxY) {
        for (int y = maxY - 1; y >= minY; y--) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (!isAir(sections, x, y, z)) {
                        return y;
                    }
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    /** True when the block at a chunk-local column/height is air or the section is absent. */
    private static boolean isAir(NbtList sections, int localX, int worldY, int localZ) {
        NbtCompound section = sectionAt(sections, worldY >> 4);
        if (section == null) {
            return true;
        }
        NbtCompound blockStates = section.getCompound("block_states");
        if (blockStates == null) {
            return true;
        }
        NbtList palette = blockStates.getList("palette");
        if (palette == null || palette.size() == 0) {
            return true;
        }
        int localY = worldY & 15;
        int cell = (localY << 8) | (localZ << 4) | localX;
        int index = indexAt(blockStates, palette.size(), cell);
        if (index < 0 || index >= palette.size()) {
            return true;
        }
        NbtTag entry = palette.get(index);
        if (!(entry instanceof NbtCompound)) {
            return true;
        }
        String name = ((NbtCompound) entry).getString("Name");
        return name == null || AIR.contains(name);
    }

    private static NbtCompound sectionAt(NbtList sections, int sectionY) {
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            NbtTag y = ((NbtCompound) tag).get("Y");
            if (y instanceof NbtByte && ((NbtByte) y).value() == sectionY) {
                return (NbtCompound) tag;
            }
        }
        return null;
    }

    /** Canonical palette index of one cell (0 when the section has a single-valued palette). */
    private static int indexAt(NbtCompound blockStates, int paletteSize, int cell) {
        NbtTag dataTag = blockStates.get("data");
        if (dataTag == null) {
            return 0;
        }
        if (!(dataTag instanceof NbtLongArray)) {
            throw new IllegalArgumentException("canonical block_states.data must be a TAG_Long_Array");
        }
        long[] data = ((NbtLongArray) dataTag).value();
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(Math.max(1, paletteSize - 1)));
        int perLong = 64 / bits;
        int longIndex = cell / perLong;
        if (longIndex >= data.length) {
            return -1;
        }
        int shift = (cell % perLong) * bits;
        long mask = (1L << bits) - 1L;
        return (int) ((data[longIndex] >>> shift) & mask);
    }
}
