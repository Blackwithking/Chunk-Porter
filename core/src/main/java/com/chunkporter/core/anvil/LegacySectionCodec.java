package com.chunkporter.core.anvil;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Adapts Anvil chunk compounds from 1.14.4 through 1.17.1 to the canonical
 * 1.18-style chunk NBT defined by {@code docs/cport-format.md} §7.
 *
 * <p>The supported era is the flattened, per-section-palette layout: the chunk
 * root carries {@code DataVersion} and a {@code Level} compound whose
 * {@code Sections} list holds 16 sections ({@code Y = 0..15}, the vanilla
 * 256-block height). Two details change inside the era and are selected by
 * {@code DataVersion}:</p>
 *
 * <ul>
 *   <li><b>Block-state packing.</b> 1.14/1.15 (data versions 1952–2230) pack
 *       palette indices as one contiguous bit stream, so an index may straddle a
 *       {@code long}. 1.16/1.17 (2529–2730, i.e. 20w17a and later) never let an
 *       index straddle; unused high bits of the final long are zero. Both forms
 *       are decoded and re-packed to the canonical non-straddling layout.</li>
 *   <li><b>Biomes.</b> 1.14 stores {@code Level.Biomes} as 256 per-column ids
 *       ({@code z * 16 + x}); 1.15–1.17 store 1024 per-cell ids,
 *       {@code sectionY * 64 + y * 16 + z * 4 + x} in 4×4×4 cells. The 1.14 form
 *       is sampled at the middle of each 4×4 area (the same choice as Mojang's
 *       1.15 data fixer) and repeated for every section.</li>
 * </ul>
 *
 * <p>Supply the numeric biome ID mapping used by the <em>stored data</em>, not a
 * modern registry mapping. Block palettes are already namespaced in this era.
 * Every value is validated before the canonical compound is returned; malformed
 * input (missing section, duplicate section, palette index outside the palette,
 * wrong array length, unknown biome id) is a {@link CportFormatException} and no
 * partial chunk is ever produced.</p>
 */
public final class LegacySectionCodec {

    /** First data version of the 1.14 line (18w43a / 1.14). */
    public static final int FIRST_DATA_VERSION_1_14 = 1952;

    /** Last 1.15 data version (1.15.2); earlier 1.16 snapshots are excluded. */
    public static final int LAST_DATA_VERSION_1_15 = 2230;

    /** First data version with non-straddling long arrays (20w17a). */
    public static final int FIRST_NO_SPANNING_DATA_VERSION = 2529;

    /** Last supported data version (1.17.1). */
    public static final int LAST_DATA_VERSION_1_17 = 2730;

    private static final int SECTIONS = 16;
    private static final int BLOCK_CELLS = 4096;
    private static final int BIOME_CELLS = 64;
    private static final int MAX_BLOCK_PALETTE = 4096;
    private static final int MAX_BIOME_PALETTE = 64;
    private static final int MIN_BLOCK_BITS = 4;
    private static final int MIN_BIOME_BITS = 1;
    private static final String EMPTY_BLOCK = "minecraft:air";

    private LegacySectionCodec() {
    }

    /** Legacy biome IDs, indexed by the integer stored in the chunk. */
    public interface BiomeIdResolver {
        String name(int id) throws CportFormatException;
    }

    /** True for the 1.14–1.17 data versions this codec understands. */
    public static boolean isSupportedDataVersion(int version) {
        return (version >= FIRST_DATA_VERSION_1_14 && version <= LAST_DATA_VERSION_1_15)
                || (version >= FIRST_NO_SPANNING_DATA_VERSION
                        && version <= LAST_DATA_VERSION_1_17);
    }

    /**
     * True when the version packs palette indices as one contiguous bit stream
     * (1.14/1.15). 1.16+ keeps every index inside a single long.
     */
    public static boolean usesStraddlingPacking(int version) {
        return isSupportedDataVersion(version) && version < FIRST_NO_SPANNING_DATA_VERSION;
    }

    /** Converts a complete Anvil root. Biome IDs are resolved against this snapshot. */
    public static NbtCompound toCanonical(NbtCompound root, String[] biomeNames)
            throws CportFormatException {
        if (biomeNames == null) {
            throw new IllegalArgumentException("biomeNames must not be null");
        }
        return toCanonical(root, new BiomeIdResolver() {
            @Override
            public String name(int id) throws CportFormatException {
                if (id < 0 || id >= biomeNames.length || biomeNames[id] == null
                        || biomeNames[id].isEmpty()) {
                    throw new CportFormatException("unknown legacy biome ID " + id);
                }
                return biomeNames[id];
            }
        });
    }

    /**
     * Converts an Anvil root containing {@code Level} to the canonical shape.
     *
     * <p>Entities embedded in the chunk (1.14–1.16) are lifted into the canonical
     * {@code Entities} list; 1.17 keeps them in the entity region, so the canonical
     * list is empty and the caller must merge the entity files. The target adapter
     * applies any data-version upgrade; {@code DataVersion} is retained verbatim.</p>
     */
    public static NbtCompound toCanonical(NbtCompound root, BiomeIdResolver biomes)
            throws CportFormatException {
        if (root == null || biomes == null) {
            throw new IllegalArgumentException("root and biomes must not be null");
        }
        NbtTag versionTag = root.get("DataVersion");
        if (!(versionTag instanceof NbtInt)) {
            throw new CportFormatException("legacy chunk must carry a TAG_Int 'DataVersion'");
        }
        int version = ((NbtInt) versionTag).value();
        if (!isSupportedDataVersion(version)) {
            throw new CportFormatException("unsupported legacy chunk DataVersion " + version);
        }
        NbtCompound level = requireCompound(root, "Level");
        requireFullStatus(level);

        NbtList rawSections = requireList(level, "Sections", "Level");
        int[] storedBiomes = requireBiomes(level);

        NbtCompound[] byY = new NbtCompound[SECTIONS];
        for (int i = 0; i < rawSections.size(); i++) {
            NbtCompound source = requireElement(rawSections, i, "Level.Sections");
            NbtCompound section = toCanonicalSection(source, i, version);
            int y = ((NbtByte) section.get("Y")).value();
            if (byY[y] != null) {
                throw new CportFormatException("Level.Sections[" + i
                        + "]: duplicate section Y=" + y);
            }
            section.put("biomes", biomeSection(storedBiomes, y, biomes));
            byY[y] = section;
        }
        for (int y = 0; y < SECTIONS; y++) {
            if (byY[y] == null) {
                throw new CportFormatException("legacy chunk is missing section Y=" + y);
            }
        }
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            sections.add(byY[y]);
        }

        NbtList entities = optionalCompoundList(level, "Entities", "Level.Entities");
        NbtList blockEntities = optionalCompoundList(level, "TileEntities",
                "Level.TileEntities");
        NbtCompound heightmaps = optionalCompound(level, "Heightmaps", "Level.Heightmaps");

        NbtCompound canonical = new NbtCompound();
        Set<String> used = new LinkedHashSet<String>();
        for (Map.Entry<String, NbtTag> entry : root.entries()) {
            if (!"Level".equals(entry.getKey())) {
                putUnique(canonical, used, entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<String, NbtTag> entry : level.entries()) {
            String key = entry.getKey();
            if ("Sections".equals(key) || "Biomes".equals(key) || "Entities".equals(key)
                    || "Heightmaps".equals(key) || "TileEntities".equals(key)
                    || "TileTicks".equals(key) || "LiquidTicks".equals(key)
                    || "Structures".equals(key) || "Status".equals(key)
                    || "isLightOn".equals(key) || "Lights".equals(key)) {
                continue;
            }
            putUnique(canonical, used, key, entry.getValue());
        }
        putUnique(canonical, used, "sections", sections);
        putUnique(canonical, used, "Entities", entities);
        putUnique(canonical, used, "block_entities", blockEntities);
        putUnique(canonical, used, "Heightmaps", heightmaps);

        NbtTag structures = level.get("Structures");
        if (structures != null) {
            putUnique(canonical, used, "structures", legacyStructures(structures));
        }
        NbtTag tileTicks = level.get("TileTicks");
        if (tileTicks != null) {
            putUnique(canonical, used, "block_ticks",
                    copyCompoundList(tileTicks, "Level.TileTicks"));
        }
        NbtTag liquidTicks = level.get("LiquidTicks");
        if (liquidTicks != null) {
            putUnique(canonical, used, "fluid_ticks",
                    copyCompoundList(liquidTicks, "Level.LiquidTicks"));
        }
        putUnique(canonical, used, "Status", new NbtString(ChunkCanonicalizer.STATUS));
        return canonical;
    }

    /**
     * Converts one legacy section. Biomes are not part of the result; the caller
     * supplies them from {@code Level.Biomes} with {@link #biomeSection}.
     *
     * @param index position in {@code Level.Sections} (diagnostics only)
     * @param dataVersion the chunk's {@code DataVersion}, selecting the packing rule
     */
    public static NbtCompound toCanonicalSection(NbtCompound source, int index,
            int dataVersion) throws CportFormatException {
        if (source == null) {
            throw new IllegalArgumentException("section must not be null");
        }
        if (!isSupportedDataVersion(dataVersion)) {
            throw new CportFormatException("unsupported legacy chunk DataVersion " + dataVersion);
        }
        String path = "Level.Sections[" + index + "]";
        int y = requireSectionY(source, path);

        NbtCompound blockStates;
        NbtTag paletteTag = source.get("Palette");
        if (paletteTag == null) {
            if (source.contains("BlockStates")) {
                throw new CportFormatException(path
                        + ": BlockStates is present without a Palette");
            }
            NbtList air = new NbtList();
            air.add(new NbtCompound().put("Name", new NbtString(EMPTY_BLOCK)));
            blockStates = new NbtCompound().put("palette", air);
        } else {
            if (!(paletteTag instanceof NbtList)) {
                throw new CportFormatException(path + ".Palette must be a list");
            }
            NbtList palette = (NbtList) paletteTag;
            if (palette.isEmpty()) {
                throw new CportFormatException(path
                        + ".Palette must not be empty (omit Palette for an empty section)");
            }
            if (palette.size() > MAX_BLOCK_PALETTE) {
                throw new CportFormatException(path + ".Palette has " + palette.size()
                        + " entries; at most " + MAX_BLOCK_PALETTE + " are possible");
            }
            validateBlockPalette(palette, path);

            int bits = blockBits(palette.size());
            boolean straddling = usesStraddlingPacking(dataVersion);
            long[] canonicalData = null;
            NbtTag raw = source.get("BlockStates");
            if (palette.size() > 1) {
                if (!(raw instanceof NbtLongArray)) {
                    throw new CportFormatException(path
                            + " needs a TAG_Long_Array 'BlockStates' for a multi-entry palette");
                }
                long[] packed = ((NbtLongArray) raw).value();
                int[] indices = unpackLegacy(packed, bits, straddling, path + ".BlockStates");
                for (int cell = 0; cell < BLOCK_CELLS; cell++) {
                    if (indices[cell] >= palette.size()) {
                        throw new CportFormatException(path + ".BlockStates: palette index "
                                + indices[cell] + " at cell " + cell
                                + " is out of range for a palette of " + palette.size());
                    }
                }
                canonicalData = PalettedContainerCodec.pack(indices, bits, BLOCK_CELLS);
            } else if (raw != null) {
                if (!(raw instanceof NbtLongArray)) {
                    throw new CportFormatException(path + ".BlockStates must be a long array");
                }
                verifySingleValue(((NbtLongArray) raw).value(), bits, straddling,
                        path + ".BlockStates");
            }
            blockStates = new NbtCompound().put("palette", palette);
            if (canonicalData != null) {
                blockStates.put("data", new NbtLongArray(canonicalData));
            }
        }

        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            String key = entry.getKey();
            if ("Y".equals(key) || "Palette".equals(key) || "BlockStates".equals(key)
                    || "BlockLight".equals(key) || "SkyLight".equals(key)
                    || "biomes".equals(key)) {
                continue;
            }
            out.put(key, entry.getValue());
        }
        out.put("Y", new NbtByte((byte) y));
        out.put("block_states", blockStates);
        return out;
    }

    /**
     * Converts the whole-column biome data into one canonical 4×4×4 biome container.
     *
     * @param biomes {@code Level.Biomes} (256 per-column ids, or 1024 per-cell ids)
     * @param sectionY section index {@code 0..15}
     * @param resolver numeric id → namespaced biome name
     */
    public static NbtCompound biomeSection(int[] biomes, int sectionY, BiomeIdResolver resolver)
            throws CportFormatException {
        if (biomes == null || resolver == null) {
            throw new IllegalArgumentException("biomes and resolver must not be null");
        }
        if (sectionY < 0 || sectionY >= SECTIONS) {
            throw new CportFormatException("unsupported legacy biome section Y=" + sectionY);
        }
        if (biomes.length != 256 && biomes.length != 1024) {
            throw new CportFormatException("Level.Biomes must have 256 or 1024 entries, found "
                    + biomes.length);
        }
        boolean perColumn = biomes.length == 256;
        int base = perColumn ? 0 : sectionY * BIOME_CELLS;
        NbtList palette = new NbtList();
        Map<String, Integer> ids = new LinkedHashMap<String, Integer>();
        int[] indices = new int[BIOME_CELLS];
        for (int cell = 0; cell < BIOME_CELLS; cell++) {
            int storedIndex;
            if (perColumn) {
                // 1.14: 256 per-block-column ids, z * 16 + x. Sample the middle of
                // the 4×4 area, matching Mojang's 1.15 data fixer.
                int x = (cell & 3) * 4 + 2;
                int z = ((cell >> 2) & 3) * 4 + 2;
                storedIndex = z * 16 + x;
            } else {
                // 1.15+: 1024 ids, sectionY * 64 + localY * 16 + localZ * 4 + localX.
                storedIndex = base + cell;
            }
            String name = resolver.name(biomes[storedIndex]);
            if (name == null || name.isEmpty()) {
                throw new CportFormatException("legacy biome resolver returned no name for id "
                        + biomes[storedIndex]);
            }
            Integer paletteIndex = ids.get(name);
            if (paletteIndex == null) {
                paletteIndex = Integer.valueOf(ids.size());
                ids.put(name, paletteIndex);
                palette.add(new NbtString(name));
                if (palette.size() > MAX_BIOME_PALETTE) {
                    throw new CportFormatException("a biome section cannot hold more than "
                            + MAX_BIOME_PALETTE + " palette entries");
                }
            }
            indices[cell] = paletteIndex.intValue();
        }
        NbtCompound out = new NbtCompound().put("palette", palette);
        if (palette.size() > 1) {
            int bits = biomeBits(palette.size());
            out.put("data", new NbtLongArray(
                    PalettedContainerCodec.pack(indices, bits, BIOME_CELLS)));
        }
        return out;
    }

    // ------------------------------------------------------------------ packing

    private static int blockBits(int paletteSize) {
        return Math.max(MIN_BLOCK_BITS,
                32 - Integer.numberOfLeadingZeros(paletteSize - 1));
    }

    private static int biomeBits(int paletteSize) {
        return Math.max(MIN_BIOME_BITS,
                32 - Integer.numberOfLeadingZeros(paletteSize - 1));
    }

    private static int[] unpackLegacy(long[] data, int bits, boolean straddling, String path)
            throws CportFormatException {
        int[] out = new int[BLOCK_CELLS];
        long mask = (1L << bits) - 1L;
        if (straddling) {
            int expected = (BLOCK_CELLS * bits + 63) >>> 6;
            if (data.length != expected) {
                throw new CportFormatException(path + ": long array length " + data.length
                        + ", expected " + expected + " for a contiguous " + bits
                        + "-bit stream over " + BLOCK_CELLS + " cells");
            }
            for (int cell = 0; cell < BLOCK_CELLS; cell++) {
                long bit = (long) cell * bits;
                int longIndex = (int) (bit >>> 6);
                int offset = (int) (bit & 63L);
                long value = data[longIndex] >>> offset;
                if (offset + bits > 64) {
                    if (longIndex + 1 >= data.length) {
                        throw new CportFormatException(path + ": truncated bit stream at cell "
                                + cell);
                    }
                    value |= data[longIndex + 1] << (64 - offset);
                }
                out[cell] = (int) (value & mask);
            }
            return out;
        }
        int perLong = 64 / bits;
        int expected = (BLOCK_CELLS + perLong - 1) / perLong;
        if (data.length != expected) {
            throw new CportFormatException(path + ": long array length " + data.length
                    + ", expected " + expected + " for " + bits + " bits per entry over "
                    + BLOCK_CELLS + " cells");
        }
        for (int cell = 0; cell < BLOCK_CELLS; cell++) {
            out[cell] = (int) ((data[cell / perLong] >>> ((cell % perLong) * bits)) & mask);
        }
        int usedBits = (BLOCK_CELLS % perLong) * bits;
        if (usedBits != 0 && (data[expected - 1] >>> usedBits) != 0) {
            throw new CportFormatException(path + ": unused high bits are not zero");
        }
        return out;
    }

    private static void verifySingleValue(long[] data, int bits, boolean straddling, String path)
            throws CportFormatException {
        int expected = straddling
                ? (BLOCK_CELLS * bits + 63) >>> 6
                : (BLOCK_CELLS + (64 / bits) - 1) / (64 / bits);
        if (data.length != expected) {
            throw new CportFormatException(path + ": long array length " + data.length
                    + ", expected " + expected + " for a single-value palette");
        }
        for (int i = 0; i < data.length; i++) {
            if (data[i] != 0L) {
                throw new CportFormatException(path
                        + ": a single-entry palette must store only index 0");
            }
        }
    }

    // ------------------------------------------------------------------ validation

    private static int requireSectionY(NbtCompound source, String path)
            throws CportFormatException {
        NbtTag tag = source.get("Y");
        if (!(tag instanceof NbtByte)) {
            throw new CportFormatException(path + " must carry a TAG_Byte 'Y'");
        }
        int y = ((NbtByte) tag).value();
        if (y < 0 || y >= SECTIONS) {
            throw new CportFormatException(path + ": Y=" + y
                    + " is out of range for the 16-section 256-height layout (0..15)");
        }
        return y;
    }

    private static void validateBlockPalette(NbtList palette, String path)
            throws CportFormatException {
        for (int i = 0; i < palette.size(); i++) {
            NbtTag tag = palette.get(i);
            if (!(tag instanceof NbtCompound)) {
                throw new CportFormatException(path + ".Palette[" + i + "] must be a compound");
            }
            NbtCompound entry = (NbtCompound) tag;
            String name = entry.getString("Name");
            if (name == null || name.isEmpty()) {
                throw new CportFormatException(path + ".Palette[" + i
                        + "] needs a non-empty string 'Name'");
            }
            NbtTag properties = entry.get("Properties");
            if (properties != null) {
                if (!(properties instanceof NbtCompound)) {
                    throw new CportFormatException(path + ".Palette[" + i
                            + "].Properties must be a compound");
                }
                for (Map.Entry<String, NbtTag> property
                        : ((NbtCompound) properties).entries()) {
                    if (!(property.getValue() instanceof NbtString)) {
                        throw new CportFormatException(path + ".Palette[" + i
                                + "].Properties." + property.getKey()
                                + " must be a string");
                    }
                }
            }
        }
    }

    private static void requireFullStatus(NbtCompound level) throws CportFormatException {
        NbtTag tag = level.get("Status");
        if (tag == null) {
            return;
        }
        if (!(tag instanceof NbtString)) {
            throw new CportFormatException("Level.Status must be a string");
        }
        String status = ((NbtString) tag).value();
        if (!"full".equals(status) && !ChunkCanonicalizer.STATUS.equals(status)) {
            throw new CportFormatException(
                    "legacy chunk is not fully generated: Level.Status=" + status);
        }
    }

    private static int[] requireBiomes(NbtCompound level) throws CportFormatException {
        NbtTag tag = level.get("Biomes");
        if (!(tag instanceof NbtIntArray)) {
            throw new CportFormatException("legacy chunk requires an int array 'Level.Biomes'");
        }
        int[] biomes = ((NbtIntArray) tag).value();
        if (biomes.length != 256 && biomes.length != 1024) {
            throw new CportFormatException("Level.Biomes must have 256 or 1024 entries, found "
                    + biomes.length);
        }
        return biomes;
    }

    private static NbtCompound optionalCompound(NbtCompound parent, String key, String path)
            throws CportFormatException {
        NbtTag tag = parent.get(key);
        if (tag == null) {
            return new NbtCompound();
        }
        if (!(tag instanceof NbtCompound)) {
            throw new CportFormatException(path + " must be a compound");
        }
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : ((NbtCompound) tag).entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static NbtList optionalCompoundList(NbtCompound parent, String key, String path)
            throws CportFormatException {
        NbtTag tag = parent.get(key);
        if (tag == null) {
            return new NbtList();
        }
        return copyCompoundList(tag, path);
    }

    private static NbtList copyCompoundList(NbtTag tag, String path) throws CportFormatException {
        if (!(tag instanceof NbtList)) {
            throw new CportFormatException(path + " must be a list of compounds");
        }
        NbtList source = (NbtList) tag;
        NbtList out = new NbtList();
        for (int i = 0; i < source.size(); i++) {
            NbtTag element = source.get(i);
            if (!(element instanceof NbtCompound)) {
                throw new CportFormatException(path + "[" + i + "] must be a compound");
            }
            out.add(element);
        }
        return out;
    }

    private static NbtTag legacyStructures(NbtTag raw) throws CportFormatException {
        if (!(raw instanceof NbtCompound)) {
            throw new CportFormatException("Level.Structures must be a compound");
        }
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : ((NbtCompound) raw).entries()) {
            String key = "Starts".equals(entry.getKey()) ? "starts" : entry.getKey();
            if (out.contains(key)) {
                throw new CportFormatException("Level.Structures has conflicting field '" + key
                        + "'");
            }
            out.put(key, entry.getValue());
        }
        return out;
    }

    private static NbtCompound requireCompound(NbtCompound root, String key)
            throws CportFormatException {
        NbtTag tag = root.get(key);
        if (!(tag instanceof NbtCompound)) {
            throw new CportFormatException("legacy chunk requires compound '" + key + "'");
        }
        return (NbtCompound) tag;
    }

    private static NbtList requireList(NbtCompound root, String key, String path)
            throws CportFormatException {
        NbtTag tag = root.get(key);
        if (!(tag instanceof NbtList)) {
            throw new CportFormatException(path + " requires list '" + key + "'");
        }
        return (NbtList) tag;
    }

    private static NbtCompound requireElement(NbtList list, int index, String path)
            throws CportFormatException {
        NbtTag tag = list.get(index);
        if (!(tag instanceof NbtCompound)) {
            throw new CportFormatException(path + "[" + index + "] must be a compound");
        }
        return (NbtCompound) tag;
    }

    private static void putUnique(NbtCompound out, Set<String> used, String key, NbtTag tag)
            throws CportFormatException {
        if (used.contains(key)) {
            throw new CportFormatException("legacy chunk has conflicting field '" + key + "'");
        }
        out.put(key, tag);
        used.add(key);
    }
}
