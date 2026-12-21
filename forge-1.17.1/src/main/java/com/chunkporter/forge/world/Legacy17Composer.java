package com.chunkporter.forge.world;

import com.chunkporter.core.anvil.LegacySectionCodec;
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
 * {@code docs/cport-format.md} §7) into the chunk NBT a <b>1.17.1</b> Anvil region
 * file holds, for a chosen target chunk position.
 *
 * <p>Shape: the 1.16/1.17 {@code {DataVersion, Level:{...}}} root (the {@code Level}
 * wrapper is only flattened in 1.18), sections Y 0..15, {@code Level.Biomes} as the
 * 1024-entry per-4×4×4-cell id array, {@code Status = "full"}, heightmaps copied
 * verbatim, and <b>no {@code Level.Entities}</b> — since 1.17 entities live in the
 * separate {@code entities/} region storage, which the caller writes through
 * {@link RegionWriterImpl#writeEntityChunk} (the 1.18 entities-region shape; its
 * {@code {DataVersion, Position, Entities}} layout is identical in 1.17.1).</p>
 *
 * <p>Two inversions differ from the 1.14/1.15 composers:</p>
 * <ul>
 *   <li><b>BlockStates pass through unchanged.</b> 1.16+ packs indices inside one
 *       long ({@code perLong = 64/bits}, unused high bits zero) — the same
 *       non-straddling layout the canonical form uses
 *       ({@code LegacySectionCodec.usesStraddlingPacking(2730) == false}), so the
 *       canonical {@code block_states.data} long array is already the vanilla
 *       1.17.1 array. A single-entry palette (or an all-air section) is written
 *       without {@code BlockStates}: vanilla's paletted-container serializer
 *       writes no data stream for a singleton container.</li>
 *   <li><b>Biomes become numeric ids</b> in the 1024-entry {@code Level.Biomes}
 *       column array ({@code sectionY * 64 + cell}), identical to 1.15/1.16 — the
 *       1.17 save still stores numeric biome ids from the global builtin registry
 *       (per-save dynamic registries only arrive in 1.18). Column ids are resolved
 *       through the target registry.</li>
 * </ul>
 *
 * <p>{@code --to-origin} translation shifts block-entity {@code x}/{@code z},
 * entity {@code Pos} and tick {@code x}/{@code z} by whole blocks, mirroring the
 * other composers. Known fidelity boundary (format version 1): the importer does
 * not run a DataFixer, so canonical payloads exported from newer Minecraft may
 * reference names the 1.17.1 world does not know — reported, not fixed, here.</p>
 */
final class Legacy17Composer {

    /** 1.17.1 data version (SharedConstants 1.17.1 = 2730). */
    static final int DATA_VERSION = 2730;

    /** Vanilla 1.17 status string for a fully generated chunk. */
    private static final String STATUS_FULL = "full";

    private static final String AIR = "minecraft:air";

    private Legacy17Composer() {
    }

    /**
     * Resolves the numeric biome id a 1.17.1 save stores for a biome name.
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
        // Entities are NOT written here: 1.17 keeps them in the entities/ region
        // storage, written by RegionWriterImpl.writeEntityChunk.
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

    /** The canonical entity list (empty when the exporter wrote none). */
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
     * validated the window) into 1.17 sections. {@code BlockStates} pass through
     * verbatim (both are non-straddling; see the class javadoc) and lighting is
     * dropped: {@code isLightOn=0} forces the target light engine to recompute.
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
                        if (!(dataTag instanceof NbtLongArray)) {
                            throw new IllegalArgumentException(
                                    "multi-entry canonical palette needs 'data' long array");
                        }
                        // Canonical data is already the 1.16+/1.17 non-straddling
                        // layout; the array passes through unchanged.
                        legacy.put("BlockStates", dataTag);
                    }
                    // single non-air palette: vanilla writes no data stream for a
                    // singleton container, so BlockStates is omitted.
                }
                // all-air: vanilla omits Palette/BlockStates entirely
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
     * Builds the 1.17 {@code Level.Biomes} int[1024] from the canonical per-section
     * biome containers: section {@code Y}'s 64 canonical cells ({@code cell =
     * y*16 + z*4 + x}) land at {@code Y * 64 + cell} — the exact index rule
     * {@code LegacySectionCodec.biomeSection} inverts, so a 1.17-sourced chunk
     * round-trips exactly. Identical to the 1.15/1.16 layout.
     */
    private static com.chunkporter.core.nbt.NbtIntArray buildBiomes(NbtList sections,
                                                                    BiomeIdLookup biomeIdOf) {
        int[] cells = new int[1024];
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical section must be a TAG_Compound");
            }
            NbtCompound section = (NbtCompound) tag;
            NbtTag yTag = section.get("Y");
            if (!(yTag instanceof NbtByte)) {
                throw new IllegalArgumentException("canonical section is missing its TAG_Byte Y");
            }
            int sectionY = ((NbtByte) yTag).value();
            if (sectionY < 0 || sectionY > 15) {
                throw new IllegalArgumentException("canonical section Y=" + sectionY
                        + " is outside the 1.17 window (0..15)");
            }
            NbtCompound chosen = section.getCompound("biomes");
            if (chosen == null) {
                throw new IllegalArgumentException("canonical section Y=" + sectionY
                        + " has no biome data");
            }
            NbtList palette = chosen.getList("palette");
            if (palette == null || palette.isEmpty()) {
                throw new IllegalArgumentException("canonical biomes palette of section Y="
                        + sectionY + " is empty");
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

            int base = sectionY * 64;
            NbtTag dataTag = chosen.get("data");
            if (dataTag == null) {
                // single biome everywhere in this section
                for (int cell = 0; cell < 64; cell++) {
                    cells[base + cell] = ids[0];
                }
            } else {
                if (!(dataTag instanceof NbtLongArray)) {
                    throw new IllegalArgumentException("canonical biomes data must be a TAG_Long_Array");
                }
                long[] data = ((NbtLongArray) dataTag).value();
                int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                int perLong = 64 / bits;
                long mask = (1L << bits) - 1L;
                for (int cell = 0; cell < 64; cell++) {
                    cells[base + cell] =
                            ids[(int) ((data[cell / perLong] >>> ((cell % perLong) * bits)) & mask)];
                }
            }
        }
        return new com.chunkporter.core.nbt.NbtIntArray(cells);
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
