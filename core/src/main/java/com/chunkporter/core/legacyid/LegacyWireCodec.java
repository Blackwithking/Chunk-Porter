package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Parses the 1.12.2 chunk baseline packet wire format
 * ({@code SPacketChunkData}) into a legacy chunk
 * root — the same {@code {DataVersion, Level:{...}}} shape the Anvil adapter
 * ({@link LegacyNumericCodec}) understands — so capture and import share one
 * conversion path.
 *
 * <h2>Wire layout (verified by javap on the Forge 1.12.2-14.23.5.2847 jar)</h2>
 * <pre>
 * int      chunkX                       (handled by the caller)
 * int      chunkZ                       (handled by the caller)
 * boolean  fullChunk                    (handled by the caller)
 * VarInt   availableSections bitmask    (handled by the caller)
 * VarInt   size, size bytes             section data, per section with the bit set:
 *   byte   bitsPerEntry                 4..8 palette-backed, >8 global palette
 *   VarInt paletteSize                  0 for the global palette (bits &gt; 8)
 *   VarInt paletteSize × global state ids
 *   VarInt longCount, longCount × long  packed storage (entries straddle longs,
 *                                       as in every pre-1.16 era)
 *   byte[2048] BlockLight               skipped (lighting is recomputed)
 *   byte[2048] SkyLight                 present only when the dimension has sky light
 * byte[256] biomes                      only when fullChunk
 * VarInt   tileEntityCount, tileEntityCount × NBT compound (handled by the caller)
 * </pre>
 *
 * <p>Palette entries and global-palette storage values are <b>global state ids</b>
 * (the 1.12 {@code IBlockState} enumeration), not block ids: one global id encodes
 * block id <b>and</b> metadata. The mapping is instance-specific, so the caller
 * supplies a {@link GlobalStateMapper} snapshot (in-game: the live registry
 * expansion). Ids the mapper cannot resolve are collected and reported as one
 * {@link CportFormatException} listing every missing id — a partial chunk is never
 * produced.</p>
 */
public final class LegacyWireCodec {

    private static final int SECTIONS = 16;
    private static final int CELLS = 4096;
    private static final int NIBBLE_BYTES = 2048;
    private static final int BIOME_BYTES = 256;

    private LegacyWireCodec() {
    }

    /** Resolves a 1.12 global state id to {@code {blockId, meta}}, or {@code null}. */
    public interface GlobalStateMapper {
        /** @return {@code [blockId, meta]} or {@code null} when unknown */
        int[] blockIdMeta(int globalStateId);
    }

    /**
     * Parses the section-data buffer of one chunk packet into a legacy root.
     *
     * @param tileEntities the packet's tile entity tags, already converted to core
     *        NBT (may be empty; stored verbatim into {@code Level.TileEntities})
     * @param hasSkyLight whether the dimension writes sky light bytes after each
     *        section (in-game: {@code world.provider.hasSkyLight()})
     * @return legacy chunk root {@code {DataVersion, Level:{xPos, zPos, Sections,
     *         Biomes?, TileEntities}}}; {@code Biomes} present only when
     *         {@code fullChunk}
     */
    public static NbtCompound toLegacyRoot(int chunkX, int chunkZ, boolean fullChunk,
            int availableSections, byte[] buffer, boolean hasSkyLight, int dataVersion,
            GlobalStateMapper mapper, List<NbtCompound> tileEntities)
            throws CportFormatException {
        if (buffer == null || mapper == null) {
            throw new IllegalArgumentException("buffer and mapper must not be null");
        }
        Reader in = new Reader(buffer);
        List<String> missing = new ArrayList<String>();
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            if ((availableSections & (1 << y)) == 0) {
                continue;
            }
            sections.add(readSection(y, in, mapper, missing, hasSkyLight));
        }
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(chunkX));
        level.put("zPos", new NbtInt(chunkZ));
        level.put("Sections", sections);
        if (fullChunk) {
            level.put("Biomes", new NbtByteArray(in.readBytes(BIOME_BYTES,
                    "chunk packet biomes")));
        }
        NbtList tileEntityList = new NbtList();
        if (tileEntities != null) {
            for (NbtCompound tileEntity : tileEntities) {
                tileEntityList.add(tileEntity);
            }
        }
        level.put("TileEntities", tileEntityList);
        if (!missing.isEmpty()) {
            throw new CportFormatException("source registry is missing mapped states: "
                    + String.join("; ", missing));
        }
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(dataVersion));
        root.put("Level", level);
        return root;
    }

    /**
     * Merges a partial (or renewed full) chunk packet into a stored baseline root:
     * sections whose Y is present replace the baseline's, a replacement biome array
     * or tile entity list replaces the baseline's, everything else is kept.
     */
    public static void mergeDelta(NbtCompound baseline, NbtCompound delta)
            throws CportFormatException {
        if (baseline == null || delta == null) {
            throw new IllegalArgumentException("baseline and delta must not be null");
        }
        NbtCompound baseLevel = level(baseline);
        NbtCompound deltaLevel = level(delta);
        NbtList merged = new NbtList();
        NbtList baseSections = baseLevel.getList("Sections");
        NbtList deltaSections = deltaLevel.getList("Sections");
        if (baseSections == null || deltaSections == null) {
            throw new CportFormatException("chunk records must carry a 'Sections' list");
        }
        for (int i = 0; i < baseSections.size(); i++) {
            NbtTag base = baseSections.get(i);
            NbtCompound replacement = sectionWithY(deltaSections, sectionY(base, i));
            merged.add(replacement != null ? replacement : base);
        }
        for (int i = 0; i < deltaSections.size(); i++) {
            int y = sectionY(deltaSections.get(i), i);
            boolean alreadyMerged = false;
            for (int j = 0; j < baseSections.size(); j++) {
                if (sectionY(baseSections.get(j), j) == y) {
                    alreadyMerged = true;
                    break;
                }
            }
            if (!alreadyMerged) {
                merged.add(deltaSections.get(i));
            }
        }
        baseLevel.put("Sections", merged);
        if (deltaLevel.get("Biomes") != null) {
            baseLevel.put("Biomes", deltaLevel.get("Biomes"));
        }
        if (deltaLevel.get("TileEntities") != null) {
            baseLevel.put("TileEntities", deltaLevel.get("TileEntities"));
        }
    }

    /**
     * Replaces or appends one tile entity in the baseline's
     * {@code Level.TileEntities} list, matched by absolute {@code x}/{@code y}/
     * {@code z}. The stored copy always carries the coordinates from the record.
     */
    public static void mergeTileEntity(NbtCompound baseline, int x, int y, int z,
            NbtCompound tileEntity) throws CportFormatException {
        NbtCompound level = level(baseline);
        NbtList list = level.getList("TileEntities");
        NbtList merged = new NbtList();
        boolean replaced = false;
        for (int i = 0; list != null && i < list.size(); i++) {
            NbtTag tag = list.get(i);
            if (!(tag instanceof NbtCompound)) {
                throw new CportFormatException("Level.TileEntities[" + i
                        + "] must be a compound");
            }
            NbtCompound existing = (NbtCompound) tag;
            if (isAt(existing, x, y, z)) {
                merged.add(copyWithPos(tileEntity, x, y, z));
                replaced = true;
            } else {
                merged.add(existing);
            }
        }
        if (!replaced) {
            merged.add(copyWithPos(tileEntity, x, y, z));
        }
        level.put("TileEntities", merged);
    }

    // ------------------------------------------------------------------ internals

    private static NbtCompound readSection(int y, Reader in, GlobalStateMapper mapper,
            List<String> missing, boolean hasSkyLight) throws CportFormatException {
        String path = "section Y=" + y;
        int bits = in.readByte(path) & 0xFF;
        int paletteSize = in.readVarInt(path + ".palette");
        int[] palette = new int[paletteSize];
        for (int i = 0; i < paletteSize; i++) {
            palette[i] = in.readVarInt(path + ".palette[" + i + "]");
        }
        boolean globalPalette = paletteSize == 0;
        if (!globalPalette && bits < 4) {
            throw new CportFormatException(path + ": palette-backed section must use "
                    + "at least 4 bits, found " + bits);
        }
        if (globalPalette && bits < 9) {
            throw new CportFormatException(path + ": global palette requires more than "
                    + "8 bits, found " + bits);
        }
        int longCount = in.readVarInt(path + ".storage");
        if (longCount < 0 || longCount > CELLS) {
            throw new CportFormatException(path + ": implausible storage length "
                    + longCount);
        }
        long[] storage = new long[longCount];
        for (int i = 0; i < longCount; i++) {
            storage[i] = in.readLong(path + ".storage[" + i + "]");
        }
        // 1.12 packing allows entries to straddle long boundaries
        int[] entries = unpackStraddling(storage, bits, CELLS);

        int[] ids = new int[CELLS];
        for (int cell = 0; cell < CELLS; cell++) {
            int globalId = globalPalette ? entries[cell]
                    : (entries[cell] >= 0 && entries[cell] < paletteSize
                            ? palette[entries[cell]] : -1);
            if (globalId < 0) {
                throw new CportFormatException(path + ": storage index " + entries[cell]
                        + " at cell " + cell + " is out of range");
            }
            if (globalId == 0) {
                // vanilla air: same rule as the Anvil adapter, never the mapper
                ids[cell] = 0;
                continue;
            }
            int[] pair = mapper.blockIdMeta(globalId);
            if (pair == null) {
                missing.add(path + " cell " + cell + ": registry has no entry for "
                        + "global state id " + globalId);
                continue;
            }
            ids[cell] = pair[0] & 0xFFFF | (pair[1] & 0xF) << 16;
        }
        if (!missing.isEmpty()) {
            // skip the remaining bytes only when the caller aborts anyway; keep
            // parsing so every missing id is reported
            if (missing.size() > 64) {
                throw new CportFormatException("source registry is missing mapped states: "
                        + String.join("; ", missing) + " (…and more)");
            }
        }
        // BlockLight always follows; SkyLight only in dimensions that have it
        in.skip(NIBBLE_BYTES, path + ".BlockLight");
        if (hasSkyLight) {
            in.skip(NIBBLE_BYTES, path + ".SkyLight");
        }
        return LegacyNumericCodec.buildLegacySection(y, ids);
    }

    /** 1.12 {@code BitArray} unpacking: entries may straddle long boundaries. */
    private static int[] unpackStraddling(long[] data, int bits, int cells)
            throws CportFormatException {
        int[] out = new int[cells];
        long mask = bits >= 64 ? -1L : (1L << bits) - 1L;
        for (int cell = 0; cell < cells; cell++) {
            long bitIndex = (long) cell * bits;
            int longIndex = (int) (bitIndex >> 6);
            int shift = (int) (bitIndex & 63);
            if (longIndex >= data.length) {
                throw new CportFormatException("packed storage: cell " + cell
                        + " needs long " + longIndex + " but only " + data.length
                        + " are present");
            }
            long value;
            if (shift + bits <= 64) {
                value = (data[longIndex] >>> shift) & mask;
            } else {
                int spill = shift + bits - 64;
                long low = data[longIndex] >>> shift;
                long high = longIndex + 1 < data.length
                        ? (data[longIndex + 1] & ((1L << spill) - 1L)) << (bits - spill)
                        : 0;
                value = (low | high) & mask;
            }
            out[cell] = (int) value;
        }
        return out;
    }

    private static NbtCompound level(NbtCompound root) throws CportFormatException {
        NbtTag tag = root.get("Level");
        if (!(tag instanceof NbtCompound)) {
            throw new CportFormatException("chunk record must carry a 'Level' compound");
        }
        return (NbtCompound) tag;
    }

    private static int sectionY(NbtTag section, int index) throws CportFormatException {
        if (!(section instanceof NbtCompound)) {
            throw new CportFormatException("Sections[" + index + "] must be a compound");
        }
        NbtTag y = ((NbtCompound) section).get("Y");
        if (!(y instanceof NbtByte)) {
            throw new CportFormatException("Sections[" + index + "] must carry TAG_Byte 'Y'");
        }
        return ((NbtByte) y).value() & 0xFF;
    }

    private static NbtCompound sectionWithY(NbtList sections, int y)
            throws CportFormatException {
        for (int i = 0; i < sections.size(); i++) {
            NbtTag section = sections.get(i);
            if (sectionY(section, i) == y) {
                return (NbtCompound) section;
            }
        }
        return null;
    }

    private static boolean isAt(NbtCompound tileEntity, int x, int y, int z) {
        return intOf(tileEntity, "x") == x && intOf(tileEntity, "y") == y
                && intOf(tileEntity, "z") == z;
    }

    private static int intOf(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtInt ? ((NbtInt) tag).value() : Integer.MIN_VALUE;
    }

    private static NbtCompound copyWithPos(NbtCompound tileEntity, int x, int y, int z) {
        NbtCompound out = new NbtCompound();
        for (java.util.Map.Entry<String, com.chunkporter.core.nbt.NbtTag> entry
                : tileEntity.entries()) {
            String key = entry.getKey();
            if (!"x".equals(key) && !"y".equals(key) && !"z".equals(key)) {
                out.put(key, entry.getValue());
            }
        }
        out.put("x", new NbtInt(x));
        out.put("y", new NbtInt(y));
        out.put("z", new NbtInt(z));
        return out;
    }

    /** Minimal big-endian reader over the packet buffer with precise error paths. */
    private static final class Reader {
        private final byte[] data;
        private int pos;

        Reader(byte[] data) {
            this.data = data;
        }

        int readByte(String path) throws CportFormatException {
            if (pos + 1 > data.length) {
                throw new CportFormatException(path + ": truncated packet buffer at " + pos);
            }
            return data[pos++];
        }

        int readVarInt(String path) throws CportFormatException {
            int value = 0;
            int shift = 0;
            while (true) {
                if (pos >= data.length) {
                    throw new CportFormatException(path + ": truncated VarInt at " + pos);
                }
                int b = data[pos++] & 0xFF;
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return value;
                }
                shift += 7;
                if (shift > 35) {
                    throw new CportFormatException(path + ": VarInt too long at " + pos);
                }
            }
        }

        long readLong(String path) throws CportFormatException {
            if (pos + 8 > data.length) {
                throw new CportFormatException(path + ": truncated long at " + pos);
            }
            long value = 0L;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (data[pos++] & 0xFFL);
            }
            return value;
        }

        byte[] readBytes(int count, String path) throws CportFormatException {
            if (count < 0 || pos + count > data.length) {
                throw new CportFormatException(path + ": need " + count
                        + " byte(s) at " + pos + ", buffer has " + (data.length - pos));
            }
            byte[] out = new byte[count];
            System.arraycopy(data, pos, out, 0, count);
            pos += count;
            return out;
        }

        void skip(int count, String path) throws CportFormatException {
            readBytes(count, path);
        }
    }
}
