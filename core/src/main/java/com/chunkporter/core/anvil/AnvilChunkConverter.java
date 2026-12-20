package com.chunkporter.core.anvil;

import java.util.List;
import java.util.Map;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Converts a 1.18+ Anvil chunk compound as written to disk (or produced by
 * {@code ChunkSerializer.write}) into the canonical chunk shape of
 * {@code docs/cport-format.md} §7.
 *
 * <p>The conversion follows the canonical retention rule literally: <b>strip lighting,
 * pass everything else through</b>. Lighting lives in the top-level {@code isLightOn}
 * flag and in {@code BlockLight}/{@code SkyLight} arrays inside section compounds;
 * both are removed. Everything else — scheduled ticks, structures, heightmaps,
 * carving masks, blending data, {@code LastUpdate}/{@code InhabitedTime}, block
 * entities and any modded field — is copied verbatim.</p>
 *
 * <p>{@code Status} is forced to {@code minecraft:full} (a server exporter only
 * releases fully generated chunks) and {@code DataVersion} is written as the 1.20.1
 * data version. Sections that contain no {@code block_states} (light-only sections
 * emitted around a chunk's build limits) are dropped, because missing sections are
 * implicitly empty in canonical form.</p>
 *
 * <p>Entities are never read from the chunk compound: 1.20.1 stores them in the
 * dimension's {@code entities/} region, so the caller supplies the merged list and it
 * is written as {@code Entities}. A legacy lowercase {@code entities} list (which
 * {@code ChunkSerializer.write} emits as an empty list) is discarded to avoid two
 * competing representations.</p>
 */
public final class AnvilChunkConverter {

    /** Top-level lighting flag stripped from the exported chunk. */
    public static final String IS_LIGHT_ON = "isLightOn";

    /** Section light arrays stripped from the exported chunk. */
    public static final String BLOCK_LIGHT = "BlockLight";

    /** Section light arrays stripped from the exported chunk. */
    public static final String SKY_LIGHT = "SkyLight";

    /** Canonical entity list key. */
    public static final String ENTITIES = "Entities";

    /** Legacy 1.13..1.16 chunk entity list key; never part of canonical form. */
    public static final String LEGACY_ENTITIES = "entities";

    private AnvilChunkConverter() {
    }

    /**
     * Builds the canonical chunk compound.
     *
     * @param diskChunk an Anvil chunk compound (1.18+ shape, e.g. from
     *                  {@code ChunkSerializer.write})
     * @param entities  entities already bucketed to this chunk, in the vanilla
     *                  entity-region shape; {@code null} means "no entities"
     * @throws CportFormatException if the input is not a usable chunk compound
     *         (missing {@code sections}, malformed section, numeric biome palette)
     */
    public static NbtCompound toCanonical(NbtCompound diskChunk, List<NbtCompound> entities)
            throws CportFormatException {
        if (diskChunk == null) {
            throw new IllegalArgumentException("diskChunk must not be null");
        }
        NbtList rawSections = diskChunk.getList("sections");
        if (rawSections == null) {
            throw new CportFormatException("Anvil chunk is missing the 'sections' list");
        }

        NbtCompound canonical = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : diskChunk.entries()) {
            String key = entry.getKey();
            if (IS_LIGHT_ON.equals(key)
                    || "sections".equals(key)
                    || "Status".equals(key)
                    || "DataVersion".equals(key)
                    || LEGACY_ENTITIES.equals(key)
                    || ENTITIES.equals(key)) {
                continue;
            }
            canonical.put(key, entry.getValue());
        }

        canonical.put("sections", canonicalSections(rawSections));
        if (!canonical.contains("block_entities")) {
            canonical.put("block_entities", new NbtList());
        }
        if (!canonical.contains("Heightmaps")) {
            canonical.put("Heightmaps", new NbtCompound());
        }

        NbtList entityList = new NbtList();
        if (entities != null) {
            for (NbtCompound entity : entities) {
                if (entity == null) {
                    throw new IllegalArgumentException("entities must not contain null");
                }
                entityList.add(entity);
            }
        }
        canonical.put(ENTITIES, entityList);

        canonical.put("Status", new NbtString(ChunkCanonicalizer.STATUS));
        canonical.put("DataVersion", new NbtInt(ChunkCanonicalizer.DATA_VERSION));
        return canonical;
    }

    private static NbtList canonicalSections(NbtList rawSections) throws CportFormatException {
        NbtList sections = new NbtList();
        for (int i = 0; i < rawSections.size(); i++) {
            NbtTag raw = rawSections.get(i);
            if (!(raw instanceof NbtCompound)) {
                throw new CportFormatException("sections[" + i + "] must be a TAG_Compound");
            }
            NbtCompound section = (NbtCompound) raw;
            if (!(section.get("block_states") instanceof NbtCompound)) {
                // Light-only section emitted around the chunk's build limits.
                continue;
            }

            NbtCompound cleaned = new NbtCompound();
            for (Map.Entry<String, NbtTag> entry : section.entries()) {
                if (BLOCK_LIGHT.equals(entry.getKey()) || SKY_LIGHT.equals(entry.getKey())) {
                    continue;
                }
                if ("block_states".equals(entry.getKey()) && entry.getValue() instanceof NbtCompound) {
                    cleaned.put(entry.getKey(),
                            canonicalBlockStates((NbtCompound) entry.getValue(), i));
                    continue;
                }
                cleaned.put(entry.getKey(), entry.getValue());
            }
            validateSection(i, cleaned);
            sections.add(cleaned);
        }
        return sections;
    }

    /**
     * Normalizes a block-state container's palette to the canonical
     * {@code {Name, Properties}} form.
     *
     * <p>1.18..1.21.x disk chunks always use compound entries with {@code Name} and
     * optional {@code Properties}. 26.3 serializes {@code BlockState.CODEC} instead:
     * a default state may be a bare string and a state with properties is a
     * compound {@code {id: "ns:block", properties: {...}}}. The packed {@code data}
     * array and any other fields pass through unchanged.</p>
     */
    private static NbtCompound canonicalBlockStates(NbtCompound blockStates, int sectionIndex)
            throws CportFormatException {
        NbtList palette = blockStates.getList("palette");
        if (palette == null) {
            throw new CportFormatException("sections[" + sectionIndex
                    + "] block_states.palette must be a list");
        }
        NbtList normalized = new NbtList();
        for (int i = 0; i < palette.size(); i++) {
            NbtTag entry = palette.get(i);
            String name = null;
            NbtTag properties = null;
            if (entry instanceof NbtCompound) {
                NbtCompound compound = (NbtCompound) entry;
                name = compound.getString("Name");
                if (name != null && !name.isEmpty()) {
                    // Already canonical (1.18..1.21.x): keep the entry object untouched.
                    normalized.add(entry);
                    continue;
                }
                if (compound.entries().size() == 1 && compound.get("") instanceof NbtString) {
                    // 26.3 ListTag encodes a heterogeneous palette (strings + compounds)
                    // as a compound-typed list with non-compound values wrapped as
                    // {"": value} (ListTag#wrapIfNeeded / #tryUnwrap).
                    name = ((NbtString) compound.get("")).value();
                } else {
                    name = compound.getString("id");
                    properties = compound.getCompound("properties");
                    if (properties == null) {
                        properties = compound.getCompound("Properties");
                    }
                }
            } else if (entry instanceof NbtString) {
                name = ((NbtString) entry).value();
            } else {
                throw new CportFormatException("sections[" + sectionIndex
                        + "].block_states.palette[" + i + "] must be a string or compound");
            }
            if (name == null || name.isEmpty()) {
                throw new CportFormatException("sections[" + sectionIndex
                        + "].block_states.palette[" + i
                        + "] must carry a non-empty 'Name' (or 26.x 'id')");
            }
            NbtCompound canonical = new NbtCompound();
            canonical.put("Name", new NbtString(name));
            if (properties != null) {
                NbtCompound copy = new NbtCompound();
                for (Map.Entry<String, NbtTag> property : ((NbtCompound) properties).entries()) {
                    copy.put(property.getKey(), property.getValue());
                }
                canonical.put("Properties", copy);
            }
            normalized.add(canonical);
        }
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : blockStates.entries()) {
            if ("palette".equals(entry.getKey())) {
                continue;
            }
            out.put(entry.getKey(), entry.getValue());
        }
        out.put("palette", normalized);
        return out;
    }

    private static void validateSection(int index, NbtCompound section) throws CportFormatException {
        NbtTag y = section.get("Y");
        if (!(y instanceof NbtByte)) {
            throw new CportFormatException("sections[" + index + "] must carry a TAG_Byte 'Y'");
        }
        validateBlockPalette(index, section);
        validateBiomePalette(index, section);
    }

    private static void validateBlockPalette(int index, NbtCompound section)
            throws CportFormatException {
        NbtCompound blockStates = section.getCompound("block_states");
        if (blockStates == null) {
            throw new CportFormatException("sections[" + index + "] block_states must be a compound");
        }
        NbtList palette = blockStates.getList("palette");
        if (palette == null) {
            throw new CportFormatException("sections[" + index
                    + "] block_states.palette must be a list");
        }
        for (int i = 0; i < palette.size(); i++) {
            NbtTag entry = palette.get(i);
            if (!(entry instanceof NbtCompound)) {
                throw new CportFormatException("sections[" + index
                        + "].block_states.palette[" + i + "] must be a compound");
            }
            String name = ((NbtCompound) entry).getString("Name");
            if (name == null || name.isEmpty()) {
                throw new CportFormatException("sections[" + index
                        + "].block_states.palette[" + i + "] must carry a non-empty 'Name'");
            }
        }
    }

    private static void validateBiomePalette(int index, NbtCompound section)
            throws CportFormatException {
        NbtTag biomesTag = section.get("biomes");
        if (biomesTag == null) {
            return;
        }
        if (!(biomesTag instanceof NbtCompound)) {
            throw new CportFormatException("sections[" + index + "] biomes must be a compound");
        }
        NbtList palette = ((NbtCompound) biomesTag).getList("palette");
        if (palette == null) {
            throw new CportFormatException("sections[" + index
                    + "].biomes.palette must be a list");
        }
        for (int i = 0; i < palette.size(); i++) {
            NbtTag entry = palette.get(i);
            if (!(entry instanceof NbtString)) {
                throw new CportFormatException("sections[" + index
                        + "].biomes.palette[" + i + "] must be a namespaced string;"
                        + " numeric biome ids are not canonical");
            }
        }
    }
}
