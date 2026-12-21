package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.chunkporter.core.anvil.ChunkCanonicalizer;
import com.chunkporter.core.anvil.PalettedContainerCodec;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
/**
 * Adapts Anvil chunk compounds from Minecraft <b>1.12.2</b> — the numeric block-id
 * era — to the canonical 1.18-style chunk NBT ({@code docs/cport-format.md} §7)
 * and back.
 *
 * <h2>Source layout (1.12.2, DataVersion 1343)</h2>
 * Root carries {@code DataVersion: int} and a {@code Level} compound:
 * <ul>
 *   <li>{@code Sections}: list of {@code {Y: byte, Blocks: byte[4096],
 *       Data: byte[2048] (nibble), Add: byte[2048] (nibble, optional),
 *       BlockLight, SkyLight}};</li>
 *   <li>{@code Biomes}: TAG_Byte_Array with 256 per-column ids
 *       (indexed {@code z * 16 + x});</li>
 *   <li>{@code TileEntities}, {@code Entities}, {@code TileTicks},
 *       {@code Heightmaps}, {@code Structures}, plus scalar metadata.</li>
 * </ul>
 * The effective block id of cell {@code i} is
 * {@code (Blocks[i] & 0xFF) | (addNibble(i) << 8)} — the {@code Add} nibble array is
 * mandatory to handle: modded block ids routinely exceed 255 and those sections are
 * exactly the ones where {@code Add} is present. Cell metadata is the 4-bit nibble
 * in {@code Data}.
 *
 * <h2>Conversion contract</h2>
 * <p>Core alone can never resolve numeric ids: the mapping is instance-specific,
 * especially under Forge whereFML registry assignment shifts between modpacks.
 * The caller therefore supplies a {@link StateResolver} snapshot (export: numeric
 * id + metadata → canonical {@code {Name, Properties}} — the full 1.12
 * {@code IBlockState} expansion, not a bare id→name map, so facing and subtypes
 * survive) and, on import, a {@link StateEncoder} over the <b>target instance</b>
 * registry. Unresolvable states/items are collected for the whole chunk and
 * reported as one {@link CportFormatException} listing every missing id, so a
 * corrupt or partial chunk is never produced.</p>
 *
 * <p>Id 0 is treated as {@code minecraft:air} without consulting the resolver
 * (metadata of air is always 0 in practice). Cell id 0 never enters the palette.</p>
 *
 * <h2>Reversibility notes</h2>
 * <ul>
 *   <li>Item conversion is delegated to {@link LegacyItemCodec}: items are stored
 *       as a versioned legacy representation (numeric id + Damage preserved), never
 *       flattened lossily.</li>
 *   <li>{@code Level.Biomes} (per-column, 256 ids) is retained <b>verbatim</b> as a
 *       root-level {@code Biomes} byte array in the canonical compound — the
 *       canonical per-section 4×4×4 containers are derived by middle-of-cell
 *       sampling (same rule as Mojang's 1.15 data fixer), which cannot reproduce
 *       intra-cell column changes. The verbatim array makes the same-era round trip
 *       exact; cross-era targets ignore the extra key like any unknown field.</li>
 *   <li>{@code Heightmaps} travel verbatim; lighting is stripped.</li>
 * </ul>
 *
 * <p>Malformed input (missing duplicate/odd section, wrong array lengths, unknown
 * biome, unsupported DataVersion) is rejected with {@link CportFormatException};
 * the input compound is never mutated.</p>
 */
public final class LegacyNumericCodec {

    /** First 1.12 data version (1.12.0). */
    public static final int FIRST_DATA_VERSION_1_12 = 1139;
    /** Last 1.12 data version (1.12.2). */
    public static final int LAST_DATA_VERSION_1_12 = 1343;

    private static final int SECTIONS = 16;
    private static final int CELLS = 4096;
    private static final int NIBBLE_BYTES = 2048;
    private static final int BIOME_BYTES = 256;
    private static final String AIR = "minecraft:air";

    private LegacyNumericCodec() {
    }

    /** Resolves a numeric block id + metadata to the canonical state, or null. */
    public interface StateResolver {
        /** @return {@code {Name, Properties?}} or {@code null} when unknown */
        NbtCompound state(int blockId, int meta);
    }

    /** Resolves a canonical state to the target registry's numeric id + metadata. */
    public interface StateEncoder {
        /** @return {@code {id, meta}} or {@code null} when unknown */
        int[] encode(String name, NbtCompound properties);
    }

    /** Resolves a numeric biome id to a namespaced name, or null. */
    public interface BiomeNameResolver {
        /** @return the namespaced biome name or {@code null} when unknown */
        String name(int biomeId);
    }

    /** Resolves a namespaced biome name to the target's numeric id, or null. */
    public interface BiomeIdEncoder {
        /** @return the numeric biome id or {@code null} when unknown */
        Integer id(String biomeName);
    }

    /** True for the 1.12 data versions this codec understands. */
    public static boolean isSupportedDataVersion(int version) {
        return version >= FIRST_DATA_VERSION_1_12 && version <= LAST_DATA_VERSION_1_12;
    }

    // ------------------------------------------------------------------ export

    /**
     * Converts a full 1.12.2 Anvil root into the canonical chunk compound.
     *
     * @param states numeric block id + metadata → canonical state snapshot
     * @param items numeric item id → registry name snapshot (may resolve string ids)
     * @param biomes numeric biome id → namespaced name snapshot
     */
    public static NbtCompound toCanonical(NbtCompound root, StateResolver states,
            LegacyItemCodec.ItemIdResolver items, BiomeNameResolver biomes)
            throws CportFormatException {
        if (root == null || states == null || items == null || biomes == null) {
            throw new IllegalArgumentException("root and resolvers must not be null");
        }
        int version = requireDataVersion(root);
        NbtCompound level = requireCompound(root, "Level");
        NbtList rawSections = requireList(level, "Sections", "Level");
        NbtByteArray storedBiomes = requireBiomes(level);

        List<String> missing = new ArrayList<String>();
        NbtCompound[] byY = new NbtCompound[SECTIONS];
        for (int i = 0; i < rawSections.size(); i++) {
            NbtCompound source = requireElement(rawSections, i, "Level.Sections");
            NbtCompound section = toCanonicalSection(source, i, states, missing);
            int y = ((NbtByte) section.get("Y")).value();
            if (byY[y] != null) {
                throw new CportFormatException("Level.Sections[" + i
                        + "]: duplicate section Y=" + y);
            }
            section.put("biomes", biomeSection(storedBiomes.value(), y, biomes));
            byY[y] = section;
        }
        for (int y = 0; y < SECTIONS; y++) {
            if (byY[y] == null) {
                // 1.12 capture data may store only non-empty sections; treat a
                // missing Y as an all-air section rather than rejecting the chunk.
                byY[y] = airSection(y, storedBiomes.value(), biomes);
            }
        }
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            sections.add(byY[y]);
        }
        if (!missing.isEmpty()) {
            throw new CportFormatException("source registry is missing mapped states for: "
                    + String.join("; ", missing));
        }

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
                    || "TileTicks".equals(key) || "Structures".equals(key)) {
                continue;
            }
            putUnique(canonical, used, key, entry.getValue());
        }
        putUnique(canonical, used, "sections", sections);
        putUnique(canonical, used, "Biomes", storedBiomes);
        putUnique(canonical, used, "Entities", convertItemList(level.get("Entities"),
                items, "Level.Entities", missing));
        putUnique(canonical, used, "block_entities", convertItemList(level.get("TileEntities"),
                items, "Level.TileEntities", missing));
        NbtTag heightmaps = level.get("Heightmaps");
        if (heightmaps != null) {
            putUnique(canonical, used, "Heightmaps", heightmaps);
        }
        NbtTag tileTicks = level.get("TileTicks");
        if (tileTicks != null) {
            putUnique(canonical, used, "block_ticks", tileTicks);
        }
        NbtTag structures = level.get("Structures");
        if (structures != null) {
            putUnique(canonical, used, "structures", legacyStructures(structures));
        }
        putUnique(canonical, used, "Status", new NbtString(ChunkCanonicalizer.STATUS));
        if (!missing.isEmpty()) {
            throw new CportFormatException("source registry is missing: "
                    + String.join("; ", missing));
        }
        return canonical;
    }

    /**
     * Converts one legacy section to canonical form. Biomes are attached by the
     * caller. Missing states are collected into {@code missing} so one pass reports
     * every unknown id instead of only the first.
     */
    public static NbtCompound toCanonicalSection(NbtCompound source, int index,
            StateResolver states, List<String> missing) throws CportFormatException {
        String path = "Level.Sections[" + index + "]";
        NbtTag yTag = source.get("Y");
        if (!(yTag instanceof NbtByte)) {
            throw new CportFormatException(path + " must carry a TAG_Byte 'Y'");
        }
        int y = ((NbtByte) yTag).value();
        if (y < 0 || y >= SECTIONS) {
            throw new CportFormatException(path + ": Y=" + y + " is outside 0..15");
        }
        byte[] blocks = requireByteArray(source, "Blocks", CELLS, path);
        byte[] meta = requireByteArray(source, "Data", NIBBLE_BYTES, path);
        NbtTag addTag = source.get("Add");
        byte[] add;
        if (addTag == null) {
            add = new byte[NIBBLE_BYTES];
        } else {
            if (!(addTag instanceof NbtByteArray)) {
                throw new CportFormatException(path + ".Add must be a byte array");
            }
            add = ((NbtByteArray) addTag).value();
            if (add.length != NIBBLE_BYTES) {
                throw new CportFormatException(path + ".Add must have " + NIBBLE_BYTES
                        + " bytes, found " + add.length);
            }
        }

        NbtList palette = new NbtList();
        LinkedHashMap<String, Integer> paletteIndex = new LinkedHashMap<String, Integer>();
        int[] indices = new int[CELLS];
        for (int cell = 0; cell < CELLS; cell++) {
            int id = (blocks[cell] & 0xFF) | ((nibbleAt(add, cell)) << 8);
            if (id == 0) {
                indices[cell] = airIndex(palette, paletteIndex);
                continue;
            }
            int m = nibbleAt(meta, cell);
            NbtCompound state = states.state(id, m);
            if (state == null || state.getString("Name") == null
                    || state.getString("Name").isEmpty()) {
                missing.add(path + " cell " + cell + ": registry has no entry for block id "
                        + id + " data " + m);
                indices[cell] = airIndex(palette, paletteIndex);
                continue;
            }
            String key = stateKey(state); // dedupe by full {Name, Properties}
            Integer idx = paletteIndex.get(key);
            if (idx == null) {
                idx = Integer.valueOf(paletteIndex.size());
                paletteIndex.put(key, idx);
                palette.add(state);
            }
            indices[cell] = idx.intValue();
        }

        NbtCompound blockStates = new NbtCompound().put("palette", palette);
        if (palette.size() > 1) {
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            blockStates.put("data",
                    new NbtLongArray(PalettedContainerCodec.pack(indices, bits, CELLS)));
        }

        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            String key = entry.getKey();
            if ("Y".equals(key) || "Blocks".equals(key) || "Data".equals(key)
                    || "Add".equals(key) || "BlockLight".equals(key)
                    || "SkyLight".equals(key) || "AddSkyLight".equals(key)
                    || "biomes".equals(key)) {
                continue;
            }
            out.put(key, entry.getValue());
        }
        out.put("Y", new NbtByte((byte) y));
        out.put("block_states", blockStates);
        return out;
    }

    /** Builds an all-air canonical section (used for absent legacy sections). */
    private static NbtCompound airSection(int y, byte[] biomes, BiomeNameResolver resolver)
            throws CportFormatException {
        NbtCompound out = new NbtCompound();
        out.put("Y", new NbtByte((byte) y));
        NbtList airPalette = new NbtList();
        airPalette.add(new NbtCompound().put("Name", new NbtString(AIR)));
        out.put("block_states", new NbtCompound().put("palette", airPalette));
        out.put("biomes", biomeSection(biomes, y, resolver));
        return out;
    }

    /**
     * Builds the canonical per-section biome container from the 1.12 per-column
     * array (256 ids, {@code z * 16 + x}) by sampling the middle of each 4×4 area —
     * the same rule as Mojang's own 1.15 data fixer.
     */
    public static NbtCompound biomeSection(byte[] biomes, int sectionY,
            BiomeNameResolver resolver) throws CportFormatException {
        if (biomes.length != BIOME_BYTES) {
            throw new CportFormatException("Level.Biomes must have " + BIOME_BYTES
                    + " per-column entries, found " + biomes.length);
        }
        NbtList palette = new NbtList();
        LinkedHashMap<String, Integer> ids = new LinkedHashMap<String, Integer>();
        int[] indices = new int[64];
        for (int cell = 0; cell < 64; cell++) {
            int x = (cell & 3) * 4 + 2;
            int z = ((cell >> 2) & 3) * 4 + 2;
            int id = biomes[z * 16 + x] & 0xFF;
            String name = resolver.name(id);
            if (name == null || name.isEmpty()) {
                throw new CportFormatException("unknown legacy biome ID " + id);
            }
            Integer idx = ids.get(name);
            if (idx == null) {
                idx = Integer.valueOf(ids.size());
                ids.put(name, idx);
                palette.add(new NbtString(name));
            }
            indices[cell] = idx.intValue();
        }
        NbtCompound out = new NbtCompound().put("palette", palette);
        if (palette.size() > 1) {
            int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            out.put("data", new NbtLongArray(PalettedContainerCodec.pack(indices, bits, 64)));
        }
        return out;
    }

    // ------------------------------------------------------------------ import

    /**
     * Rebuilds a 1.12.2 Anvil root from the canonical compound using the
     * <b>target instance</b> registries. Emitted {@code Level.Biomes} prefers a
     * retained verbatim root {@code Biomes} byte array (same-era round trip);
     * otherwise it is rebuilt from the Y=0 section's biome container. Sections that
     * are entirely air are omitted, as vanilla does. The written DataVersion is the
     * canonical value when it already belongs to the 1.12 band, else
     * {@link #LAST_DATA_VERSION_1_12} (the 1.12.2 target).
     */
    public static NbtCompound fromCanonical(NbtCompound canonical, StateEncoder states,
            LegacyItemCodec.ItemIdEncoder items, BiomeIdEncoder biomeEncoder)
            throws CportFormatException {
        if (canonical == null || states == null || items == null) {
            throw new IllegalArgumentException("canonical and encoders must not be null");
        }
        List<String> missing = new ArrayList<String>();
        NbtList canonicalSections = requireList(canonical, "sections", "canonical");
        NbtCompound[] perY = new NbtCompound[SECTIONS];
        for (int i = 0; i < canonicalSections.size(); i++) {
            NbtCompound section = requireElement(canonicalSections, i, "sections");
            NbtCompound rebuilt = fromCanonicalSection(section, i, states, missing);
            if (rebuilt != null) {
                perY[((NbtByte) rebuilt.get("Y")).value()] = rebuilt;
            }
        }
        if (!missing.isEmpty()) {
            throw new CportFormatException("target registry is missing mapped blocks/items: "
                    + String.join("; ", missing));
        }
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            if (perY[y] != null) {
                sections.add(perY[y]);
            }
        }

        NbtCompound level = new NbtCompound();
        NbtCompound root = new NbtCompound();
        Set<String> used = new LinkedHashSet<String>();
        for (Map.Entry<String, NbtTag> entry : canonical.entries()) {
            String key = entry.getKey();
            if ("sections".equals(key)) {
                continue;
            }
            if ("block_entities".equals(key)) {
                putUnique(level, used, "TileEntities", LegacyItemCodec.restoreTree(
                        entry.getValue(), items, "block_entities", missing));
            } else if ("Entities".equals(key)) {
                putUnique(level, used, "Entities", LegacyItemCodec.restoreTree(
                        entry.getValue(), items, "Entities", missing));
            } else if ("block_ticks".equals(key)) {
                putUnique(level, used, "TileTicks", entry.getValue());
            } else if ("structures".equals(key)) {
                putUnique(level, used, "Structures", restoreStructures(entry.getValue()));
            } else if ("Heightmaps".equals(key)) {
                putUnique(level, used, "Heightmaps", entry.getValue());
            } else if ("Biomes".equals(key)) {
                putUnique(root, used, "Biomes", entry.getValue());
            } else if ("Status".equals(key)) {
                // 1.12 has no chunk Status field; drop it.
            } else if ("DataVersion".equals(key)) {
                putUnique(root, used, key, entry.getValue());
            } else {
                // every other canonical root key came from Level on export —
                // chunk scalars, heightmaps, mod extras — restore it there.
                putUnique(level, used, key, entry.getValue());
            }
        }
        if (!missing.isEmpty()) {
            throw new CportFormatException("target registry is missing: "
                    + String.join("; ", missing));
        }

        level.put("Sections", sections);
        NbtTag biomesTag = root.get("Biomes");
        if (biomesTag instanceof NbtByteArray
                && ((NbtByteArray) biomesTag).length() == BIOME_BYTES) {
            level.put("Biomes", biomesTag);
            root.remove("Biomes");
        } else {
            level.put("Biomes", biomesFromSections(canonicalSections, biomeEncoder));
        }
        if (!root.contains("DataVersion")) {
            root.put("DataVersion", new NbtInt(LAST_DATA_VERSION_1_12));
        }

        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : root.entries()) {
            if ("Level".equals(entry.getKey())) {
                throw new CportFormatException("canonical chunk has a conflicting 'Level' field");
            }
            out.put(entry.getKey(), entry.getValue());
        }
        out.put("Level", level);
        return out;
    }

    /**
     * Rebuilds {@code Blocks}/{@code Data}/{@code Add} for one canonical section.
     * All-air sections yield {@code null} (vanilla omits them). Missing ids are
     * collected so the whole chunk is reported before any error is thrown.
     */
    public static NbtCompound fromCanonicalSection(NbtCompound section, int index,
            StateEncoder states, List<String> missing) throws CportFormatException {
        String path = "sections[" + index + "]";
        NbtTag yTag = section.get("Y");
        if (!(yTag instanceof NbtByte)) {
            throw new CportFormatException(path + " must carry a TAG_Byte 'Y'");
        }
        int y = ((NbtByte) yTag).value();
        if (y < 0 || y >= SECTIONS) {
            throw new CportFormatException(path + ": Y=" + y + " is outside 0..15");
        }
        NbtCompound blockStates = requireCompound(section, "block_states");
        NbtTag paletteTag = blockStates.get("palette");
        if (!(paletteTag instanceof NbtList)) {
            throw new CportFormatException(path + ".block_states.palette must be a list");
        }
        NbtList palette = (NbtList) paletteTag;
        if (palette.isEmpty()) {
            throw new CportFormatException(path + ".block_states.palette must not be empty");
        }
        int[] encoded = new int[palette.size()];
        for (int i = 0; i < palette.size(); i++) {
            NbtTag entryTag = palette.get(i);
            if (!(entryTag instanceof NbtCompound)) {
                throw new CportFormatException(path + ".block_states.palette[" + i
                        + "] must be a compound");
            }
            NbtCompound entry = (NbtCompound) entryTag;
            String name = entry.getString("Name");
            if (name == null || name.isEmpty()) {
                throw new CportFormatException(path + ".block_states.palette[" + i
                        + "] needs a non-empty string 'Name'");
            }
            if (AIR.equals(name) && !paletteEntryHasProperties(entry)) {
                // canonical air is deterministic; it never needs the encoder
                encoded[i] = 0;
                continue;
            }
            int[] pair = states.encode(name, entry.getCompound("Properties"));
            if (pair == null) {
                missing.add(path + " palette[" + i + "]: target registry has no id for '"
                        + name + "'");
                encoded[i] = 0;
                continue;
            }
            encoded[i] = pair[0] | (pair[1] << 16);
        }

        int[] ids = new int[CELLS];
        if (palette.size() == 1) {
            java.util.Arrays.fill(ids, encoded[0]);
        } else {
            NbtTag dataTag = blockStates.get("data");
            if (!(dataTag instanceof NbtLongArray)) {
                throw new CportFormatException(path
                        + " needs a TAG_Long_Array 'block_states.data' for a multi-entry palette");
            }
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            int[] cellIdx = PalettedContainerCodec.unpack(((NbtLongArray) dataTag).value(),
                    bits, CELLS, path + ".block_states.data");
            for (int cell = 0; cell < CELLS; cell++) {
                if (cellIdx[cell] >= palette.size()) {
                    throw new CportFormatException(path + ".block_states.data: index "
                            + cellIdx[cell] + " at cell " + cell + " is out of range");
                }
                ids[cell] = encoded[cellIdx[cell]];
            }
        }

        if (!anyHigh(ids)) {
            // an all-air section is omitted, as vanilla does
            boolean allAir = true;
            for (int id : ids) {
                if (id != 0) {
                    allAir = false;
                    break;
                }
            }
            if (allAir) {
                return null;
            }
        }

        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : section.entries()) {
            String key = entry.getKey();
            if ("Y".equals(key) || "block_states".equals(key) || "biomes".equals(key)
                    || "BlockLight".equals(key) || "SkyLight".equals(key)) {
                continue;
            }
            out.put(key, entry.getValue());
        }
        NbtCompound arrays = buildLegacySection(y, ids);
        for (Map.Entry<String, NbtTag> entry : arrays.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    /**
     * Builds the {@code Y}/{@code Blocks}/{@code Data}/{@code Add} section compound
     * from per-cell values packed as {@code (meta << 16) | blockId}. The {@code Add}
     * nibble array is emitted only when at least one id exceeds 255 (vanilla omits
     * all-zero {@code Add} arrays).
     */
    public static NbtCompound buildLegacySection(int y, int[] idMetaPerCell) {
        if (idMetaPerCell == null || idMetaPerCell.length != CELLS) {
            throw new IllegalArgumentException("idMetaPerCell must hold " + CELLS + " cells");
        }
        boolean anyHigh = anyHigh(idMetaPerCell);
        byte[] blocks = new byte[CELLS];
        byte[] meta = new byte[NIBBLE_BYTES];
        byte[] add = new byte[NIBBLE_BYTES];
        for (int cell = 0; cell < CELLS; cell++) {
            int id = idMetaPerCell[cell] & 0xFFFF;
            int m = (idMetaPerCell[cell] >>> 16) & 0xF;
            blocks[cell] = (byte) (id & 0xFF);
            meta[cell / 2] |= (byte) (m << ((cell % 2) * 4));
            if (anyHigh) {
                add[cell / 2] |= (byte) (((id >>> 8) & 0xF) << ((cell % 2) * 4));
            }
        }
        NbtCompound out = new NbtCompound();
        out.put("Y", new NbtByte((byte) y));
        out.put("Blocks", new NbtByteArray(blocks));
        out.put("Data", new NbtByteArray(meta));
        if (anyHigh) {
            out.put("Add", new NbtByteArray(add));
        }
        return out;
    }

    /** True when at least one packed value carries a block id above 255. */
    private static boolean anyHigh(int[] idMetaPerCell) {
        for (int value : idMetaPerCell) {
            if ((value & 0xFFFF) > 0xFF) {
                return true;
            }
        }
        return false;
    }

    private static boolean paletteEntryHasProperties(NbtCompound entry) {
        NbtTag props = entry.get("Properties");
        return props instanceof NbtCompound && ((NbtCompound) props).size() > 0;
    }

    // ------------------------------------------------------------------ helpers

    private static int nibbleAt(byte[] nibbles, int cell) {
        int b = nibbles[cell / 2] & 0xFF;
        return (cell % 2 == 0) ? (b & 0x0F) : ((b >>> 4) & 0x0F);
    }

    private static int airIndex(NbtList palette, LinkedHashMap<String, Integer> index) {
        Integer idx = index.get(AIR);
        if (idx == null) {
            idx = Integer.valueOf(index.size());
            index.put(AIR, idx);
            NbtCompound air = new NbtCompound().put("Name", new NbtString(AIR));
            palette.add(air);
        }
        return idx.intValue();
    }

    private static String stateKey(NbtCompound state) {
        StringBuilder sb = new StringBuilder(state.getString("Name"));
        NbtTag props = state.get("Properties");
        if (props instanceof NbtCompound) {
            List<String> parts = new ArrayList<String>();
            for (Map.Entry<String, NbtTag> e : ((NbtCompound) props).entries()) {
                parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
            }
            java.util.Collections.sort(parts);
            for (String p : parts) {
                sb.append('|').append(p);
            }
        }
        return sb.toString();
    }

    private static NbtTag convertItemList(NbtTag tag, LegacyItemCodec.ItemIdResolver items,
            String path, List<String> missing) throws CportFormatException {
        if (tag instanceof NbtList) {
            NbtList out = new NbtList();
            NbtList source = (NbtList) tag;
            for (int i = 0; i < source.size(); i++) {
                NbtTag element = source.get(i);
                if (!(element instanceof NbtCompound)) {
                    throw new CportFormatException(path + "[" + i + "] must be a compound");
                }
                out.add(LegacyItemCodec.convertTree(element, items, path + "[" + i + "]",
                        missing));
            }
            return out;
        }
        if (tag == null) {
            return new NbtList();
        }
        throw new CportFormatException(path + " must be a list");
    }

    /**
     * Rebuilds the per-column biome byte array from the Y=0 canonical biome
     * container when no verbatim root {@code Biomes} array is available (cross-era
     * import). Requires a biome name → numeric id encoder; the rebuilt array is the
     * middle-of-4×4 sample expanded to the column's own 4×4 area (exact per-column
     * values are unrecoverable — the verbatim array carries them when present).
     */
    private static NbtByteArray biomesFromSections(NbtList sections,
            BiomeIdEncoder biomeEncoder) throws CportFormatException {
        if (biomeEncoder == null) {
            throw new CportFormatException("canonical chunk has no verbatim 'Biomes' array; "
                    + "1.12.2 per-column numeric biomes cannot be rebuilt without a "
                    + "target biome encoder");
        }
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound section = requireElement(sections, i, "sections");
            if (((NbtByte) section.get("Y")).value() != 0) {
                continue;
            }
            NbtCompound biomes = section.getCompound("biomes");
            NbtList palette = biomes.getList("palette");
            int[] cellValues = new int[64];
            if (palette.size() > 1) {
                int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                cellValues = PalettedContainerCodec.unpack(
                        biomes.get("data") instanceof NbtLongArray
                                ? ((NbtLongArray) biomes.get("data")).value() : new long[0],
                        bits, 64, "sections[0].biomes.data");
            }
            int[] nameToId = new int[palette.size()];
            for (int p = 0; p < palette.size(); p++) {
                String name = ((NbtString) palette.get(p)).value();
                Integer id = biomeEncoder.id(name);
                if (id == null || id < 0 || id > 255) {
                    throw new CportFormatException("target biome registry has no 1.12 id for '"
                            + name + "'");
                }
                nameToId[p] = id.intValue();
            }
            byte[] out = new byte[BIOME_BYTES];
            for (int cell = 0; cell < 64; cell++) {
                int id = nameToId[cellValues[cell]];
                int x = (cell & 3) * 4 + 2;
                int z = ((cell >> 2) & 3) * 4 + 2;
                // write the sampled id across the whole 4×4 block the cell covers
                for (int dx = 0; dx < 4; dx++) {
                    for (int dz = 0; dz < 4; dz++) {
                        out[(z - 2 + dz) * 16 + (x - 2 + dx)] = (byte) id;
                    }
                }
            }
            return new NbtByteArray(out);
        }
        throw new CportFormatException("canonical chunk must contain section Y=0");
    }

    private static NbtTag legacyStructures(NbtTag raw) throws CportFormatException {
        if (!(raw instanceof NbtCompound)) {
            throw new CportFormatException("Level.Structures must be a compound");
        }
        NbtCompound out = new NbtCompound();
        Set<String> seen = new LinkedHashSet<String>();
        for (Map.Entry<String, NbtTag> entry : ((NbtCompound) raw).entries()) {
            String key = "Starts".equals(entry.getKey()) ? "starts" : entry.getKey();
            if (!seen.add(key)) {
                throw new CportFormatException("Level.Structures has conflicting field '"
                        + key + "'");
            }
            out.put(key, entry.getValue());
        }
        return out;
    }

    private static NbtTag restoreStructures(NbtTag raw) throws CportFormatException {
        if (!(raw instanceof NbtCompound)) {
            throw new CportFormatException("canonical structures must be a compound");
        }
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : ((NbtCompound) raw).entries()) {
            String key = "starts".equals(entry.getKey()) ? "Starts" : entry.getKey();
            out.put(key, entry.getValue());
        }
        return out;
    }

    private static int requireDataVersion(NbtCompound root) throws CportFormatException {
        NbtTag tag = root.get("DataVersion");
        if (!(tag instanceof NbtInt)) {
            throw new CportFormatException("legacy chunk must carry a TAG_Int 'DataVersion'");
        }
        int version = ((NbtInt) tag).value();
        if (!isSupportedDataVersion(version)) {
            throw new CportFormatException("unsupported 1.12-era DataVersion " + version);
        }
        return version;
    }

    private static NbtByteArray requireBiomes(NbtCompound level) throws CportFormatException {
        NbtTag tag = level.get("Biomes");
        if (!(tag instanceof NbtByteArray)) {
            throw new CportFormatException("legacy chunk requires a byte array 'Level.Biomes'");
        }
        if (((NbtByteArray) tag).length() != BIOME_BYTES) {
            throw new CportFormatException("Level.Biomes must have " + BIOME_BYTES
                    + " entries, found " + ((NbtByteArray) tag).length());
        }
        return (NbtByteArray) tag;
    }

    private static byte[] requireByteArray(NbtCompound source, String key, int length,
            String path) throws CportFormatException {
        NbtTag tag = source.get(key);
        if (!(tag instanceof NbtByteArray)) {
            throw new CportFormatException(path + " requires a byte array '" + key + "'");
        }
        if (((NbtByteArray) tag).length() != length) {
            throw new CportFormatException(path + "." + key + " must have " + length
                    + " bytes, found " + ((NbtByteArray) tag).length());
        }
        return ((NbtByteArray) tag).value();
    }

    private static NbtCompound requireCompound(NbtCompound parent, String key)
            throws CportFormatException {
        NbtTag tag = parent.get(key);
        if (!(tag instanceof NbtCompound)) {
            throw new CportFormatException("chunk requires compound '" + key + "'");
        }
        return (NbtCompound) tag;
    }

    private static NbtList requireList(NbtCompound parent, String key, String path)
            throws CportFormatException {
        NbtTag tag = parent.get(key);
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
            throw new CportFormatException("chunk has conflicting field '" + key + "'");
        }
        used.add(key);
        out.put(key, tag);
    }
}
