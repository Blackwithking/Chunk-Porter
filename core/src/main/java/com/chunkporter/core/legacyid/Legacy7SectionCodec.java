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
 * Adapts Anvil chunk compounds from Minecraft <b>1.7.10</b> — the pre-IBlockState
 * numeric-id era — to the canonical 1.18-style chunk NBT
 * ({@code docs/cport-format.md} §7) and back. Layout facts verified against the
 * real vanilla 1.7.10 client jar are recorded in {@code docs/era-1.7.10.md}.
 *
 * <h2>Source layout (1.7.10, no DataVersion)</h2>
 * Root carries only a {@code Level} compound (1.7.10 is pre-DataVersion):
 * <ul>
 *   <li>{@code Sections}: list of {@code {Y: byte, Blocks: byte[4096],
 *       Data: byte[2048] (nibble), Add: byte[2048] (nibble, optional),
 *       BlockLight, SkyLight}} — identical geometry to 1.12.2;</li>
 *   <li>{@code Biomes}: byte[256] per column ({@code z*16+x});</li>
 *   <li>{@code HeightMap}: byte[256] per column (no {@code Heightmaps}
 *       long-array compound in this era);</li>
 *   <li>{@code TileEntities}, {@code Entities}, {@code TileTicks} (plural already
 *       in 1.7.10), plus the scalars {@code xPos}, {@code zPos},
 *       {@code LastUpdate}, {@code TerrainPopulated}, {@code LightPopulated},
 *       {@code InhabitedTime}. No {@code Status}, no {@code Structures}
 *       compound.</li>
 * </ul>
 *
 * <h2>Conversion contract</h2>
 * <p>Like the 1.12.2 codec, core alone never resolves numeric ids: the caller
 * supplies a {@link StateResolver} snapshot on export and a {@link StateEncoder}
 * over the <b>target instance</b> registry on import, and every unresolvable
 * id/meta/item/biome across the chunk is batched into one
 * {@link CportFormatException} — a corrupt or partial chunk is never produced
 * and the input compound is never mutated. A root carrying a
 * {@code DataVersion} tag is rejected: that is the 1.12.2 shape and belongs to
 * {@link LegacyNumericCodec}.</p>
 *
 * <h2>Metadata: the {@code cport_legacy_meta} contract</h2>
 * <p>1.7.10 has no {@code IBlockState} system — the meaning of the 4-bit
 * metadata is per-Block code, so a full {@code Properties} expansion is not
 * always possible. The era resolver may therefore add a
 * {@code cport_legacy_meta: TAG_Int} field to its returned palette entry for any
 * metadata it cannot express as properties. The codec treats
 * {@code (Name, Properties, cport_legacy_meta)} as the palette identity (two
 * metadata values of the same block stay distinct palette entries) and keeps the
 * marker in the canonical palette verbatim — metadata is never dropped. On
 * import the {@link StateEncoder} receives the raw marker value
 * ({@code -1} when absent) and can re-encode exact metadata without re-deriving
 * it.</p>
 *
 * <h2>Reversibility notes</h2>
 * <ul>
 *   <li>Items are delegated to {@link LegacyItemCodec} (versioned legacy
 *       representation, numeric id + Damage preserved).</li>
 *   <li>{@code Biomes} and {@code HeightMap} byte arrays are retained
 *       <b>verbatim</b> at the canonical root (same-era round trip is exact);
 *       per-section biome containers are derived by middle-of-4×4 sampling via
 *       {@link LegacyNumericCodec#biomeSection}. A canonical chunk without the
 *       verbatim {@code HeightMap} gets a rebuilt topmost-non-air array — an
 *       approximation, since 1.7.10's height map tracks sky-light opacity.</li>
 *   <li>Tile-entity ids are the era's short un-namespaced strings
 *       ({@code "Chest"}, {@code "Trap"}, ...) and travel verbatim; the
 *       short-id → namespaced table is the loader glue's (T36).</li>
 * </ul>
 */
public final class Legacy7SectionCodec {

    /** Marker field a 1.7.10 resolver may set for metadata it cannot expand. */
    public static final String LEGACY_META_KEY = "cport_legacy_meta";

    private static final int SECTIONS = 16;
    private static final int CELLS = 4096;
    private static final int NIBBLE_BYTES = 2048;
    private static final int BIOME_BYTES = 256;
    private static final int HEIGHTMAP_BYTES = 256;
    private static final String AIR = "minecraft:air";

    private Legacy7SectionCodec() {
    }

    /**
     * Resolves a numeric block id + metadata to the canonical palette entry, or
     * null. The returned compound may carry {@link #LEGACY_META_KEY} (TAG_Int)
     * for metadata the glue cannot express as {@code Properties}.
     */
    public interface StateResolver {
        /** @return {@code {Name, Properties?, cport_legacy_meta?}} or {@code null} when unknown */
        NbtCompound state(int blockId, int meta);
    }

    /**
     * Resolves a canonical palette entry to the target registry's numeric id +
     * metadata. {@code legacyMeta} is the raw marker value carried by the palette
     * entry, or {@code -1} when the entry has no marker (fully expanded state).
     */
    public interface StateEncoder {
        /** @return {@code {id, meta}} or {@code null} when unknown */
        int[] encode(String name, NbtCompound properties, int legacyMeta);
    }

    /**
     * True when the root has the 1.7.10 shape: a {@code Level} compound and no
     * {@code DataVersion} anywhere (1.12.2 and later all carry one).
     */
    public static boolean isLegacy7Chunk(NbtCompound root) {
        if (root == null || !root.contains("Level")
                || !(root.get("Level") instanceof NbtCompound)) {
            return false;
        }
        if (root.contains("DataVersion")) {
            return false;
        }
        return !((NbtCompound) root.get("Level")).contains("DataVersion");
    }

    // ------------------------------------------------------------------ export

    /**
     * Converts a full 1.7.10 Anvil root into the canonical chunk compound.
     *
     * @param states numeric block id + metadata → canonical palette entry snapshot
     * @param items numeric item id → registry name snapshot
     * @param biomes numeric biome id → namespaced name snapshot
     */
    public static NbtCompound toCanonical(NbtCompound root, StateResolver states,
            LegacyItemCodec.ItemIdResolver items, LegacyNumericCodec.BiomeNameResolver biomes)
            throws CportFormatException {
        if (root == null || states == null || items == null || biomes == null) {
            throw new IllegalArgumentException("root and resolvers must not be null");
        }
        requireNoDataVersion(root, null);
        NbtCompound level = requireCompound(root, "Level");
        requireNoDataVersion(level, "Level");
        NbtByteArray storedBiomes = requireByteArray(level, "Biomes", BIOME_BYTES, "Level");
        // HeightMap is optional: the 1.7.10 S21 packet carries none (the client
        // regenerates it), so a wire-derived root converts without one; a root
        // that does carry one must have the era's byte[256] shape.
        NbtTag storedHeightMap = level.get("HeightMap");
        if (storedHeightMap != null) {
            requireByteArray(level, "HeightMap", HEIGHTMAP_BYTES, "Level");
        }
        NbtList rawSections = requireList(level, "Sections", "Level");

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
            section.put("biomes", LegacyNumericCodec.biomeSection(storedBiomes.value(), y, biomes));
            byY[y] = section;
        }
        for (int y = 0; y < SECTIONS; y++) {
            if (byY[y] == null) {
                // capture documents may store only non-empty sections; treat a
                // missing Y as an all-air section rather than rejecting the chunk.
                byY[y] = airSection(y, storedBiomes.value(), biomes);
            }
        }
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            sections.add(byY[y]);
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
                    || "HeightMap".equals(key) || "TileEntities".equals(key)
                    || "TileTicks".equals(key)) {
                continue;
            }
            // scalars (xPos, zPos, LastUpdate, TerrainPopulated, LightPopulated,
            // InhabitedTime) and mod extras travel with the chunk
            putUnique(canonical, used, key, entry.getValue());
        }
        putUnique(canonical, used, "sections", sections);
        putUnique(canonical, used, "Biomes", storedBiomes);
        if (storedHeightMap != null) {
            putUnique(canonical, used, "HeightMap", storedHeightMap);
        }
        putUnique(canonical, used, "Entities", convertItemList(level.get("Entities"),
                items, "Level.Entities", missing));
        putUnique(canonical, used, "block_entities", convertItemList(level.get("TileEntities"),
                items, "Level.TileEntities", missing));
        NbtTag tileTicks = level.get("TileTicks");
        if (tileTicks != null) {
            putUnique(canonical, used, "block_ticks", tileTicks);
        }
        putUnique(canonical, used, "Status", new NbtString(ChunkCanonicalizer.STATUS));
        if (!missing.isEmpty()) {
            throw new CportFormatException("source registry is missing: "
                    + String.join("; ", missing));
        }
        return canonical;
    }

    /**
     * Converts one legacy 1.7.10 section to canonical form. Palette entries keep
     * the resolver's {@code cport_legacy_meta} marker verbatim and the palette
     * identity includes it, so unexpandable metadata never collapses. Biomes are
     * attached by the caller; missing states are collected into {@code missing}
     * so one pass reports every unknown id.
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
        byte[] blocks = requireByteArray(source, "Blocks", CELLS, path).value();
        byte[] meta = requireByteArray(source, "Data", NIBBLE_BYTES, path).value();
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
            int id = (blocks[cell] & 0xFF) | (nibbleAt(add, cell) << 8);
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
            String key = stateKey(state); // dedupe by {Name, Properties, cport_legacy_meta}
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
                    || "SkyLight".equals(key)) {
                continue;
            }
            out.put(key, entry.getValue());
        }
        out.put("Y", new NbtByte((byte) y));
        out.put("block_states", blockStates);
        return out;
    }

    /** Builds an all-air canonical section (used for absent legacy sections). */
    private static NbtCompound airSection(int y, byte[] biomes,
            LegacyNumericCodec.BiomeNameResolver resolver) throws CportFormatException {
        NbtCompound out = new NbtCompound();
        out.put("Y", new NbtByte((byte) y));
        NbtList airPalette = new NbtList();
        airPalette.add(new NbtCompound().put("Name", new NbtString(AIR)));
        out.put("block_states", new NbtCompound().put("palette", airPalette));
        out.put("biomes", LegacyNumericCodec.biomeSection(biomes, y, resolver));
        return out;
    }

    // ------------------------------------------------------------------ import

    /**
     * Rebuilds a 1.7.10 Anvil root ({@code {Level: ...}}) from the canonical
     * compound using the <b>target instance</b> registries. {@code Biomes} prefers
     * a retained verbatim root array (same-era round trip) and falls back to the
     * Y=0 biome containers; {@code HeightMap} prefers the verbatim array and falls
     * back to a topmost-non-air rebuild (see {@code docs/era-1.7.10.md} §6 — an
     * approximation of the sky-light-opacity height map). Sections that are
     * entirely air are omitted, as vanilla does. The root carries no
     * {@code DataVersion}: 1.7.10 is pre-DataVersion.
     */
    public static NbtCompound fromCanonical(NbtCompound canonical,
            StateEncoder states, LegacyItemCodec.ItemIdEncoder items,
            LegacyNumericCodec.BiomeIdEncoder biomeEncoder) throws CportFormatException {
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
        Set<String> used = new LinkedHashSet<String>();
        NbtTag biomesTag = null;
        NbtTag heightMapTag = null;
        for (Map.Entry<String, NbtTag> entry : canonical.entries()) {
            String key = entry.getKey();
            if ("Level".equals(key)) {
                throw new CportFormatException("canonical chunk has a conflicting 'Level' field");
            }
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
            } else if ("Biomes".equals(key)) {
                biomesTag = entry.getValue();
            } else if ("HeightMap".equals(key)) {
                heightMapTag = entry.getValue();
            } else if ("Status".equals(key)) {
                // 1.7.10 has no chunk Status field; drop it.
            } else {
                // every other canonical root key came from Level on export —
                // chunk scalars and mod extras — restore it there.
                putUnique(level, used, key, entry.getValue());
            }
        }
        if (!missing.isEmpty()) {
            throw new CportFormatException("target registry is missing: "
                    + String.join("; ", missing));
        }

        level.put("Sections", sections);
        if (biomesTag instanceof NbtByteArray
                && ((NbtByteArray) biomesTag).length() == BIOME_BYTES) {
            level.put("Biomes", biomesTag);
        } else {
            level.put("Biomes", biomesFromSections(canonicalSections, biomeEncoder));
        }
        if (heightMapTag instanceof NbtByteArray
                && ((NbtByteArray) heightMapTag).length() == HEIGHTMAP_BYTES) {
            level.put("HeightMap", heightMapTag);
        } else {
            level.put("HeightMap", rebuildHeightMap(canonicalSections));
        }

        NbtCompound out = new NbtCompound();
        out.put("Level", level);
        return out;
    }

    /**
     * Rebuilds {@code Blocks}/{@code Data}/{@code Add} for one canonical section.
     * All-air sections yield {@code null} (vanilla omits them). Missing ids are
     * collected so the whole chunk is reported before any error is thrown. The
     * era encoder receives the palette entry's {@code cport_legacy_meta} marker
     * ({@code -1} when absent) so exact metadata survives re-encoding.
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
            int legacyMeta;
            try {
                legacyMeta = legacyMetaOf(entry);
            } catch (IllegalArgumentException e) {
                throw new CportFormatException(path + ".block_states.palette[" + i
                        + "]: " + e.getMessage());
            }
            if (AIR.equals(name) && !paletteEntryHasState(entry)) {
                // canonical air is deterministic; it never needs the encoder
                encoded[i] = 0;
                continue;
            }
            int[] pair = states.encode(name, entry.getCompound("Properties"), legacyMeta);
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

        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : section.entries()) {
            String key = entry.getKey();
            if ("Y".equals(key) || "block_states".equals(key) || "biomes".equals(key)
                    || "BlockLight".equals(key) || "SkyLight".equals(key)) {
                continue;
            }
            out.put(key, entry.getValue());
        }
        NbtCompound arrays = LegacyNumericCodec.buildLegacySection(y, ids);
        for (Map.Entry<String, NbtTag> entry : arrays.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    /** The {@code cport_legacy_meta} marker value of a palette entry, or {@code -1}. */
    public static int legacyMetaOf(NbtCompound paletteEntry) {
        NbtTag tag = paletteEntry.get(LEGACY_META_KEY);
        if (tag instanceof NbtInt) {
            int v = ((NbtInt) tag).value();
            if (v < 0 || v > 15) {
                throw new IllegalArgumentException(LEGACY_META_KEY + " must be 0..15");
            }
            return v;
        }
        return -1;
    }

    /** Rebuilds a per-column {@code HeightMap} from the canonical sections. */
    private static NbtByteArray rebuildHeightMap(NbtList canonicalSections)
            throws CportFormatException {
        // per column: topmost non-air cell y + 1 (0 when empty); approximation of
        // the sky-light-opacity height map, see docs/era-1.7.10.md §6
        int[] heights = new int[HEIGHTMAP_BYTES];
        // iterate sections top-down so the first non-air hit wins
        for (int sy = SECTIONS - 1; sy >= 0; sy--) {
            NbtCompound section = null;
            for (int i = 0; i < canonicalSections.size(); i++) {
                NbtCompound s = requireElement(canonicalSections, i, "sections");
                if (((NbtByte) s.get("Y")).value() == sy) {
                    section = s;
                    break;
                }
            }
            if (section == null) {
                continue;
            }
            NbtCompound blockStates = requireCompound(section, "block_states");
            NbtList palette = blockStates.getList("palette");
            if (palette.size() > 1) {
                int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                int[] cellIdx = PalettedContainerCodec.unpack(
                        blockStates.get("data") instanceof NbtLongArray
                                ? ((NbtLongArray) blockStates.get("data")).value()
                                : new long[0],
                        bits, CELLS, "sections[" + sy + "].block_states.data");
                for (int cell = 0; cell < CELLS; cell++) {
                    NbtCompound entry = (NbtCompound) palette.get(cellIdx[cell]);
                    if (AIR.equals(entry.getString("Name"))
                            && !paletteEntryHasState(entry)) {
                        continue;
                    }
                    int x = cell & 15;
                    int z = (cell >> 4) & 15;
                    int cellY = cell >> 8;
                    int h = (sy << 4) + cellY + 1;
                    int column = z * 16 + x;
                    if (h > heights[column]) {
                        heights[column] = h;
                    }
                }
            } else {
                NbtCompound entry = (NbtCompound) palette.get(0);
                if (AIR.equals(entry.getString("Name")) && !paletteEntryHasState(entry)) {
                    continue;
                }
                for (int column = 0; column < HEIGHTMAP_BYTES; column++) {
                    int h = (sy << 4) + 16;
                    if (h > heights[column]) {
                        heights[column] = h;
                    }
                }
            }
        }
        byte[] out = new byte[HEIGHTMAP_BYTES];
        for (int i = 0; i < HEIGHTMAP_BYTES; i++) {
            if (heights[i] > 255) {
                throw new CportFormatException("rebuilt HeightMap column " + i
                        + " overflows the 1.7.10 byte height range");
            }
            out[i] = (byte) heights[i];
        }
        return new NbtByteArray(out);
    }

    /**
     * Rebuilds the per-column biome byte array from the Y=0 canonical biome
     * container when no verbatim root {@code Biomes} array is available
     * (cross-era import) — same contract as the 1.12.2 codec.
     */
    private static NbtByteArray biomesFromSections(NbtList sections,
            LegacyNumericCodec.BiomeIdEncoder biomeEncoder) throws CportFormatException {
        if (biomeEncoder == null) {
            throw new CportFormatException("canonical chunk has no verbatim 'Biomes' array; "
                    + "1.7.10 per-column numeric biomes cannot be rebuilt without a "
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
                    throw new CportFormatException("target biome registry has no 1.7.10 id for '"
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

    private static boolean paletteEntryHasState(NbtCompound entry) {
        NbtTag props = entry.get("Properties");
        if (props instanceof NbtCompound && ((NbtCompound) props).size() > 0) {
            return true;
        }
        return entry.contains(LEGACY_META_KEY);
    }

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
        NbtTag marker = state.get(LEGACY_META_KEY);
        sb.append('|').append(marker instanceof NbtInt
                ? Integer.toString(((NbtInt) marker).value()) : "no-marker");
        return sb.toString();
    }

    private static void requireNoDataVersion(NbtCompound parent, String path)
            throws CportFormatException {
        NbtTag tag = parent.get("DataVersion");
        if (tag != null) {
            int version = tag instanceof NbtInt ? ((NbtInt) tag).value() : -1;
            throw new CportFormatException((path == null ? "chunk" : path)
                    + " carries a DataVersion (" + version + "): that is not a 1.7.10"
                    + " chunk; use the 1.12.2 codec (LegacyNumericCodec)");
        }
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

    private static NbtByteArray requireByteArray(NbtCompound source, String key, int length,
            String path) throws CportFormatException {
        NbtTag tag = source.get(key);
        if (!(tag instanceof NbtByteArray)) {
            throw new CportFormatException(path + " requires a byte array '" + key + "'");
        }
        if (((NbtByteArray) tag).length() != length) {
            throw new CportFormatException(path + "." + key + " must have " + length
                    + " bytes, found " + ((NbtByteArray) tag).length());
        }
        return (NbtByteArray) tag;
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
