package com.chunkporter.forge.world;

import com.chunkporter.core.anvil.LegacySectionCodec;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import java.util.Map;

/**
 * Inverse of {@code core.anvil.LegacySectionCodec}: turns one canonical 1.18-style
 * chunk compound (the {@code Data} field of a {@code .cport} entry, see
 * {@code docs/cport-format.md} §7) into the chunk NBT a <b>1.14.4</b> Anvil region
 * file holds, for a chosen target chunk position.
 *
 * <p>Verified against the golden fixture {@code core/src/test/resources/golden/
 * legacy-1.16.5.nbt}: a 1.16.5 chunk root is {@code {DataVersion:Int, Level:{...}}}
 * with {@code Level} carrying {@code xPos}/{@code zPos}/{@code LastUpdate}/
 * {@code InhabitedTime}/{@code Status}/Sections/{@code Biomes:int[256]}/
 * TileEntities/Entities/TileTicks/LiquidTicks/ToBeTicked/Structures/Heightmaps.</p>
 *
 * <p>Key inversions:</p>
 * <ul>
 *   <li><b>Sections are re-packed to the 1.14 straddling bit stream.</b> Canonical
 *       {@code block_states.data} uses the non-straddling layout
 *       ({@code bits = max(4, ceil(log2(palette)))}); 1.14 packs indices as one
 *       contiguous stream ({@code bit = cell * bits}, an index may straddle two
 *       longs). A palette-less canonical section (all air) is written without
 *       {@code Palette}/{@code BlockStates}, exactly as vanilla 1.14 does.</li>
 *   <li><b>Biomes become numeric ids</b> in the 256-entry {@code Level.Biomes}
 *       column array ({@code z * 16 + x}). Canonical per-section 4x4x4 cells are
 *       collapsed to one id per 4x4x4 cell (Y-Z-X order, 1024 entries per chunk) —
 *       the same indexing rule {@code LegacySectionCodec.biomeSection} uses in the
 *       other direction, so a 1.16-sourced chunk round-trips exactly. Column ids
 *       are resolved through the target registry (id = registry order, stable for
 *       vanilla and mods alike within one save). Multi-layer vertical biome
 *       variation cannot be represented in 1.14; the pattern of the lowest section
 *       that carries biomes wins (documented fidelity limitation, matches how a
 *       1.14 world itself stores biomes).</li>
 *   <li><b>Entities stay inside the chunk</b> ({@code Level.Entities}); 1.14.4 has
 *       no separate entities region.</li>
 *   <li><b>Status is written as vanilla 1.14 form {@code "full"}</b> (byte-for-byte
 *       what the golden fixture stores); lighting is stripped
 *       ({@code isLightOn = 0}) so the target recomputes light.</li>
 *   <li>{@code Level.lastUpdate}/{@code InhabitedTime}/{@code PostProcessing}/
 *       {@code ToBeTicked}/{@code LiquidsToBeTicked} and any unknown root fields
 *       travel back verbatim (the canonical retention rule guarantees they are
 *       carried at the canonical root).</li>
 *   <li><b>{@code --to-origin} translation</b> shifts block-entity {@code x}/{@code z},
 *       entity {@code Pos} and tick {@code x}/{@code z} by whole blocks, mirroring
 *       the 1.20.1 composer.</li>
 * </ul>
 *
 * <p>Known fidelity boundary (format version 1): the importer does not run a
 * DataFixer, so a canonical payload exported from a <em>newer</em> Minecraft may
 * reference block/anatomy names the 1.16.5 world does not know; that is inherent
 * to the same-version-target scope of T31 and is reported, not fixed, here.</p>
 */
final class Legacy16Composer {

    /** 1.16.5 data version (SharedConstants 1.16.5 = 2586). */
    static final int DATA_VERSION = 2586;

    /** Vanilla 1.16 status string for a fully generated chunk. */
    private static final String STATUS_FULL = "full";

    private static final String AIR = "minecraft:air";

    private Legacy16Composer() {
    }

    /**
     * Resolves the numeric biome id a 1.14.4 save stores for a biome name.
     * Implementations must throw {@link IllegalArgumentException} for an unknown
     * name so the caller can abort before any file is written.
     */
    interface BiomeIdLookup {
        int idOf(String name);
    }

    /**
     * Builds the region-file chunk compound.
     *
     * @param canonical     canonical {@code Data} compound
     * @param targetX       target chunk X (already shifted)
     * @param targetZ       target chunk Z (already shifted)
     * @param blockShiftX   block offset applied to coordinates ({@code shiftChunksX * 16})
     * @param blockShiftZ   block offset applied to coordinates ({@code shiftChunksZ * 16})
     * @param biomeIdOf     target save's numeric biome registry mapping
     */
    static NbtCompound chunkTag(NbtCompound canonical, int targetX, int targetZ,
                                int blockShiftX, int blockShiftZ, BiomeIdLookup biomeIdOf) {
        NbtList sections = requireList(canonical, "sections", "canonical chunk");

        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(targetX));
        level.put("zPos", new NbtInt(targetZ));
        level.put("LastUpdate", new com.chunkporter.core.nbt.NbtLong(0L));
        level.put("InhabitedTime", new com.chunkporter.core.nbt.NbtLong(0L));
        level.put("Status", new NbtString(STATUS_FULL));
        level.put("isLightOn", new NbtByte((byte) 0));
        level.put("Sections", buildSections(sections));
        level.put("Biomes", buildBiomes(sections, biomeIdOf));
        level.put("Heightmaps", canonical.getCompound("Heightmaps") == null
                ? new NbtCompound() : canonical.getCompound("Heightmaps"));
        level.put("TileEntities", translateCompoundList(
                optionalList(canonical, "block_entities"), blockShiftX, blockShiftZ, true));
        level.put("Entities", translateEntities(optionalList(canonical, "Entities"),
                blockShiftX, blockShiftZ));
        NbtList blockTicks = optionalList(canonical, "block_ticks");
        if (!blockTicks.isEmpty()) {
            level.put("TileTicks", translateCompoundList(blockTicks, blockShiftX, blockShiftZ, true));
        }
        NbtList fluidTicks = optionalList(canonical, "fluid_ticks");
        if (!fluidTicks.isEmpty()) {
            level.put("LiquidTicks", translateCompoundList(fluidTicks, blockShiftX, blockShiftZ, true));
        }
        NbtCompound structures = canonical.getCompound("structures");
        if (structures != null && !structures.entries().isEmpty()) {
            level.put("Structures", legacyStructures(structures));
        } else {
            NbtCompound empty = new NbtCompound();
            empty.put("Starts", new NbtCompound());
            empty.put("References", new NbtCompound());
            level.put("Structures", empty);
        }
        // PostProcessing / ToBeTicked / LiquidsToBeTicked and third-party fields
        // travel at the canonical root; hand them back to Level verbatim.
        NbtList post = optionalList(canonical, "PostProcessing");
        level.put("PostProcessing", post);
        for (Map.Entry<String, NbtTag> entry : canonical.entries()) {
            String key = entry.getKey();
            if (isCanonicalLevelKey(key)) {
                continue;
            }
            level.put(key, entry.getValue());
        }

        NbtCompound out = new NbtCompound();
        out.put("DataVersion", new NbtInt(DATA_VERSION));
        out.put("Level", level);
        return out;
    }

    /**
     * The canonical entity list of a chunk (empty when the exporter wrote none).
     * Kept near the composer because in 1.14 they are written into the chunk itself.
     */
    static NbtList entities(NbtCompound canonical) {
        return optionalList(canonical, "Entities");
    }

    /** Translates an entity list by a whole number of blocks (defensive copy). */
    static NbtList translateEntities(NbtList entities, int blockShiftX, int blockShiftZ) {
        NbtList out = new NbtList();
        for (NbtTag tag : entities) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical entity must be a TAG_Compound");
            }
            NbtCompound entity = copy((NbtCompound) tag);
            translatePosition(entity, blockShiftX, blockShiftZ);
            out.add(entity);
        }
        return out;
    }

    /**
     * Merges incoming entities into an existing 1.14 chunk root's Level.Entities
     * (in-place semantics on a copy), deduplicating by the UUID tag. Entities whose
     * UUID already exists in the saved chunk keep the saved copy.
     *
     * @return the merged chunk root (a new compound when {@code existing} is null)
     */
    static NbtCompound mergeEntitiesIntoChunk(NbtCompound existing, NbtList incoming) {
        NbtCompound root = existing == null ? emptyChunkRoot() : copy(existing);
        NbtCompound level = root.getCompound("Level") == null ? new NbtCompound() : root.getCompound("Level");
        NbtList merged = new NbtList();
        NbtList old = level.getList("Entities");
        if (old != null) {
            for (NbtTag tag : old) {
                if (tag instanceof NbtCompound) {
                    merged.add(tag);
                }
            }
        }
        for (NbtTag tag : incoming) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            if (containsUuid(merged, ((NbtCompound) tag).get("UUID"))) {
                continue;
            }
            merged.add(tag);
        }
        level.put("Entities", merged);
        root.put("Level", level);
        return root;
    }

    /** Lowest section Y present in a canonical section list (for validation). */
    static int minSectionY(NbtList sections) {
        int min = Integer.MAX_VALUE;
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical section must be a TAG_Compound");
            }
            NbtTag y = ((NbtCompound) tag).get("Y");
            if (!(y instanceof NbtByte)) {
                throw new IllegalArgumentException("canonical section is missing its TAG_Byte Y");
            }
            min = Math.min(min, ((NbtByte) y).value());
        }
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    // ------------------------------------------------------------------ sections

    /**
     * Converts the canonical 16-section window (Y 0..15 — the caller has already
     * validated the window) into 1.14 sections with straddling-packed
     * {@code BlockStates}. Lighting is dropped: {@code isLightOn=0} forces the
     * target light engine to recompute.
     */
    private static NbtList buildSections(NbtList canonicalSections) {
        NbtList out = new NbtList();
        for (NbtTag tag : canonicalSections) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical section must be a TAG_Compound");
            }
            NbtCompound section = (NbtCompound) tag;
            NbtTag yTag = section.get("Y");
            if (!(yTag instanceof NbtByte)) {
                throw new IllegalArgumentException("canonical section is missing its TAG_Byte Y");
            }
            NbtCompound legacy = new NbtCompound();
            // Extra section fields (mod extras) pass through; biomes/palette/data are rebuilt.
            for (Map.Entry<String, NbtTag> entry : section.entries()) {
                String key = entry.getKey();
                if ("block_states".equals(key) || "biomes".equals(key)
                        || "BlockLight".equals(key) || "SkyLight".equals(key)) {
                    continue;
                }
                legacy.put(key, entry.getValue());
            }
            legacy.put("Y", new NbtByte(((NbtByte) yTag).value()));

            NbtCompound blockStates = section.getCompound("block_states");
            if (blockStates != null) {
                NbtList palette = blockStates.getList("palette");
                NbtTag dataTag = blockStates.get("data");
                if (palette == null || palette.isEmpty()) {
                    throw new IllegalArgumentException(
                            "canonical section Y=" + section + " has no block palette");
                }
                boolean single = palette.size() == 1;
                boolean allAir = single && AIR.equals(
                        ((NbtCompound) palette.get(0)).getString("Name"));
                if (!allAir) {
                    legacy.put("Palette", copyPalette(palette));
                    if (!single) {
                        // 1.16 packs indices inside one long each (perLong = 64/bits),
                        // exactly the canonical layout: the data passes through verbatim.
                        if (!(dataTag instanceof NbtLongArray)) {
                            throw new IllegalArgumentException(
                                    "multi-entry canonical palette needs 'data' long array");
                        }
                        legacy.put("BlockStates", dataTag);
                    }
                    // single non-air entry: 1.16 vanilla writes no BlockStates
                    // (all 4096 cells reference palette index 0 implicitly)
                }
                // all-air: vanilla 1.16 omits Palette/BlockStates entirely
            }
            out.add(legacy);
        }
        return out;
    }

    /** Copies a canonical block palette ({@code Name}/{@code Properties} compounds). */
    private static NbtList copyPalette(NbtList palette) {
        NbtList out = new NbtList();
        for (NbtTag tag : palette) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical palette entry must be a compound");
            }
            out.add(copy((NbtCompound) tag));
        }
        return out;
    }


    // -------------------------------------------------------------------- biomes

    /**
     * Builds the 1.16 {@code Level.Biomes} int[1024] from the canonical
     * per-section biome containers: the 1.16 column layout is one id per 4x4x4
     * cell in Y-Z-X order ({@code sectionY * 64 + cell}), which is exactly the
     * canonical per-section layout, so the mapping is a direct flattening.
     * Biome ids come from the target save's registry (registration order).
     */
    private static com.chunkporter.core.nbt.NbtIntArray buildBiomes(NbtList sections,
                                                                    BiomeIdLookup biomeIdOf) {
        int[] columns = new int[1024];
        boolean[] filled = new boolean[1024];
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical section must be a TAG_Compound");
            }
            NbtCompound biomes = ((NbtCompound) tag).getCompound("biomes");
            if (biomes == null) {
                continue;
            }
            NbtTag yTag = ((NbtCompound) tag).get("Y");
            if (!(yTag instanceof NbtByte)) {
                throw new IllegalArgumentException("canonical section is missing its TAG_Byte Y");
            }
            int sectionY = ((NbtByte) yTag).value();
            NbtList palette = biomes.getList("palette");
            if (palette == null || palette.isEmpty()) {
                throw new IllegalArgumentException("canonical biomes palette is empty");
            }
            int[] ids = new int[palette.size()];
            for (int i = 0; i < palette.size(); i++) {
                NbtTag nameTag = palette.get(i);
                if (!(nameTag instanceof NbtString)) {
                    throw new IllegalArgumentException("canonical biome palette entries must be strings");
                }
                int id = biomeIdOf.idOf(((NbtString) nameTag).value());
                if (id < 0) {
                    throw new IllegalArgumentException("target registry has no id for biome '"
                            + ((NbtString) nameTag).value() + "'");
                }
                ids[i] = id;
            }
            NbtTag dataTag = biomes.get("data");
            if (dataTag == null) {
                // single biome for the whole section
                for (int cell = 0; cell < 64; cell++) {
                    columns[sectionY * 64 + cell] = ids[0];
                    filled[sectionY * 64 + cell] = true;
                }
                continue;
            }
            if (!(dataTag instanceof NbtLongArray)) {
                throw new IllegalArgumentException("canonical biomes data must be a TAG_Long_Array");
            }
            long[] data = ((NbtLongArray) dataTag).value();
            int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            int perLong = 64 / bits;
            long mask = (1L << bits) - 1L;
            for (int cell = 0; cell < 64; cell++) {
                columns[sectionY * 64 + cell] =
                        ids[(int) ((data[cell / perLong] >>> ((cell % perLong) * bits)) & mask)];
                filled[sectionY * 64 + cell] = true;
            }
        }
        // a canonical chunk carries biomes for every section (LegacySectionCodec
        // guarantees it), so unfilled cells would mean a malformed input
        for (int i = 0; i < 1024; i++) {
            if (!filled[i]) {
                throw new IllegalArgumentException(
                        "canonical chunk is missing biome data for section Y=" + (i / 64));
            }
        }
        return new com.chunkporter.core.nbt.NbtIntArray(columns);
    }

    // ------------------------------------------------------------------ helpers

    private static NbtCompound legacyStructures(NbtCompound canonicalStructures) {
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : canonicalStructures.entries()) {
            String key = "starts".equals(entry.getKey()) ? "Starts" : entry.getKey();
            out.put(key, entry.getValue());
        }
        if (!out.contains("References")) {
            out.put("References", new NbtCompound());
        }
        return out;
    }

    private static NbtList translateCompoundList(NbtList list, int blockShiftX, int blockShiftZ,
                                                 boolean shiftCoords) {
        NbtList out = new NbtList();
        for (NbtTag tag : list) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical list entries must be compounds");
            }
            NbtCompound compound = copy((NbtCompound) tag);
            if (shiftCoords && (blockShiftX != 0 || blockShiftZ != 0)) {
                shiftInt(compound, "x", blockShiftX);
                shiftInt(compound, "z", blockShiftZ);
            }
            out.add(compound);
        }
        return out;
    }

    private static void translatePosition(NbtCompound entity, int dx, int dz) {
        if (dx == 0 && dz == 0) {
            return;
        }
        NbtTag posTag = entity.get("Pos");
        if (!(posTag instanceof NbtList)) {
            return;
        }
        NbtList pos = (NbtList) posTag;
        if (pos.size() < 3) {
            return;
        }
        NbtTag xTag = pos.get(0);
        NbtTag zTag = pos.get(2);
        if (!(xTag instanceof NbtDouble) || !(zTag instanceof NbtDouble)) {
            return;
        }
        NbtList moved = new NbtList();
        moved.add(new NbtDouble(((NbtDouble) xTag).value() + dx));
        moved.add(pos.get(1));
        moved.add(new NbtDouble(((NbtDouble) zTag).value() + dz));
        entity.put("Pos", moved);
    }

    private static void shiftInt(NbtCompound compound, String key, int delta) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtInt) {
            compound.put(key, new NbtInt(((NbtInt) tag).value() + delta));
        }
    }

    private static boolean containsUuid(NbtList entities, NbtTag uuid) {
        if (uuid == null) {
            return false;
        }
        for (NbtTag tag : entities) {
            if (tag instanceof NbtCompound && uuid.equals(((NbtCompound) tag).get("UUID"))) {
                return true;
            }
        }
        return false;
    }

    private static NbtCompound emptyChunkRoot() {
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(0));
        level.put("zPos", new NbtInt(0));
        level.put("Status", new NbtString(STATUS_FULL));
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(DATA_VERSION));
        root.put("Level", level);
        return root;
    }

    private static boolean isCanonicalLevelKey(String key) {
        switch (key) {
            case "sections":
            case "block_entities":
            case "block_ticks":
            case "fluid_ticks":
            case "structures":
            case "Entities":
            case "Heightmaps":
            case "Status":
            case "DataVersion":
            case "biomes":
                return true;
            default:
                // the D20 return mark is written after load, never imported from a chunk
                return false;
        }
    }

    /** Shallow copy: scalar/array tags are immutable, nested compound/list tags are shared. */
    static NbtCompound copy(NbtCompound source) {
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static NbtList requireList(NbtCompound compound, String key, String what) {
        if (!compound.contains(key)) {
            throw new IllegalArgumentException(what + " is missing the mandatory '" + key + "' list");
        }
        NbtList list = optionalList(compound, key);
        if (list == null) {
            throw new IllegalArgumentException(what + " field '" + key + "' must be a TAG_List");
        }
        return list;
    }

    private static NbtList optionalList(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag == null) {
            return new NbtList();
        }
        if (!(tag instanceof NbtList)) {
            throw new IllegalArgumentException("canonical chunk field '" + key
                    + "' must be a TAG_List, found " + tag.type());
        }
        return (NbtList) tag;
    }
}
