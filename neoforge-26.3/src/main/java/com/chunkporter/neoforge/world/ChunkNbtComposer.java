package com.chunkporter.neoforge.world;

import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import java.util.Map;

/**
 * Turns one canonical 1.18-style chunk compound (the {@code Data} field of a
 * {@code .cport} entry, see {@code docs/cport-format.md} §7) into the chunk NBT a
 * 26.3 Anvil region file holds, for a chosen target chunk position.
 *
 * <p>What changes between canonical and target form:</p>
 *
 * <ul>
 *   <li><b>Position fields are added.</b> {@code xPos}/{@code zPos} are the target
 *       chunk coordinates and {@code yPos} is the lowest section Y (the dimension's
 *       minimum section), which vanilla's {@code ChunkSerializer} requires.</li>
 *   <li><b>Entities are removed.</b> Since 1.17 entities live in the separate
 *       {@code entities/} region storage; the caller writes them through
 *       {@link RegionWriterImpl#writeEntityChunk}. The legacy top-level
 *       {@code Entities} list is therefore never part of a written chunk.</li>
 *   <li><b>Lighting is off.</b> {@code isLightOn = false} forces the target light
 *       engine to recompute every section, which is what the relight wait in
 *       {@link RelightWaiter} observes.</li>
 *   <li><b>{@code --to-origin} translation</b> shifts block-entity {@code x}/{@code z},
 *       entity {@code Pos} and scheduled-tick {@code x}/{@code z} by a whole number of
 *       blocks. Section contents are position-independent, so they pass through
 *       untouched.</li>
 *   <li><b>Everything else passes through</b> (heightmaps, {@code Status},
 *       {@code DataVersion}, structures, ticks, carving masks, ...), exactly as the
 *       canonical retention rule demands.</li>
 * </ul>
 *
 * <p>Known limitation, deliberate for format version 1: the canonical exporter never
 * emits {@code block_ticks}, {@code fluid_ticks} or a non-empty {@code structures}
 * compound, so a shifted import cannot misplace them in practice; if a future
 * exporter does emit them, the ticks are translated but structure references are
 * copied verbatim (structure-start relocation is out of scope for T13).</p>
 */
final class ChunkNbtComposer {

    /** 26.3 world data version (DataVersion 5023, protocol 777). */
    static final int DATA_VERSION = 5023;

    private ChunkNbtComposer() {
    }

    /**
     * Builds the region-file chunk compound.
     *
     * @param canonical     canonical {@code Data} compound
     * @param targetX       target chunk X (already shifted)
     * @param targetZ       target chunk Z (already shifted)
     * @param blockShiftX   block offset applied to coordinates ({@code shiftChunksX * 16})
     * @param blockShiftZ   block offset applied to coordinates ({@code shiftChunksZ * 16})
     */
    static NbtCompound chunkTag(NbtCompound canonical, int targetX, int targetZ,
                                int blockShiftX, int blockShiftZ) {
        NbtList sections = requireList(canonical, "sections", "canonical chunk");
        NbtList blockEntities = optionalList(canonical, "block_entities");
        NbtCompound heightmaps = optionalCompound(canonical, "Heightmaps");

        NbtCompound out = new NbtCompound();
        out.put("DataVersion", new NbtInt(DATA_VERSION));
        out.put("xPos", new NbtInt(targetX));
        out.put("zPos", new NbtInt(targetZ));
        out.put("yPos", new NbtInt(minSectionY(sections)));
        out.put("Status", new NbtString(canonical.getString("Status") == null
                ? "minecraft:full" : canonical.getString("Status")));
        out.put("LastUpdate", new NbtLong(0L));
        out.put("InhabitedTime", new NbtLong(0L));
        out.put("sections", translateSections(sections));
        out.put("block_entities", translateBlockEntities(blockEntities, blockShiftX, blockShiftZ));
        out.put("Heightmaps", heightmaps);
        out.put("structures", canonical.getCompound("structures") == null
                ? emptyStructures() : canonical.getCompound("structures"));
        out.put("block_ticks", translateTicks(canonical, "block_ticks", blockShiftX, blockShiftZ));
        out.put("fluid_ticks", translateTicks(canonical, "fluid_ticks", blockShiftX, blockShiftZ));
        out.put("PostProcessing", new NbtList());
        out.put("isLightOn", new NbtByte((byte) 0));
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

    /** Lowest section Y of a canonical section list (the target {@code yPos}). */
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

    /**
     * Rewrites canonical 1.18-style section palettes into the 26.3 block-state
     * codec shape: {@code {id: "ns:block", properties: {...}}} (properties omitted
     * for default states). 26.3 also accepts a bare string for a default state, but
     * a palette mixing strings and compounds cannot be represented by homogeneous
     * core NBT lists, and the compound form is valid for both cases.
     * The packed {@code data} array and biomes pass through unchanged.
     */
    private static NbtList translateSections(NbtList sections) {
        NbtList out = new NbtList();
        for (NbtTag tag : sections) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical section must be a TAG_Compound");
            }
            NbtCompound section = copy((NbtCompound) tag);
            NbtCompound blockStates = optionalCompound(section, "block_states");
            if (section.contains("block_states")) {
                section.put("block_states", translateBlockStates(blockStates));
            }
            out.add(section);
        }
        return out;
    }

    private static NbtCompound translateBlockStates(NbtCompound blockStates) {
        NbtList palette = requireList(blockStates, "palette", "block_states");
        NbtList translated = new NbtList();
        for (NbtTag tag : palette) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical block palette entry must be a TAG_Compound");
            }
            NbtCompound entry = (NbtCompound) tag;
            String name = entry.getString("Name");
            if (name == null || name.isEmpty()) {
                throw new IllegalArgumentException("canonical block palette entry is missing 'Name'");
            }
            NbtCompound properties = entry.getCompound("Properties");
            // Core NbtList is homogeneous; emit compound entries ({id, properties?})
            // for every state. 26.3 BlockState.CODEC accepts this via FULL_CODEC
            // (id dispatch + lenient optional properties) for default states too.
            NbtCompound state = new NbtCompound();
            state.put("id", new NbtString(name));
            if (properties != null && !properties.entries().isEmpty()) {
                state.put("properties", properties);
            }
            translated.add(state);
        }
        NbtCompound out = copy(blockStates);
        out.put("palette", translated);
        return out;
    }

    private static NbtCompound emptyStructures() {
        NbtCompound structures = new NbtCompound();
        structures.put("starts", new NbtCompound());
        structures.put("References", new NbtCompound());
        return structures;
    }

    private static NbtList translateBlockEntities(NbtList blockEntities, int dx, int dz) {
        NbtList out = new NbtList();
        for (NbtTag tag : blockEntities) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical block entity must be a TAG_Compound");
            }
            NbtCompound blockEntity = copy((NbtCompound) tag);
            if (dx != 0 || dz != 0) {
                shiftInt(blockEntity, "x", dx);
                shiftInt(blockEntity, "z", dz);
            }
            out.add(blockEntity);
        }
        return out;
    }

    private static NbtList translateTicks(NbtCompound canonical, String key, int dx, int dz) {
        NbtList ticks = optionalList(canonical, key);
        NbtList out = new NbtList();
        for (NbtTag tag : ticks) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical " + key + " entry must be a TAG_Compound");
            }
            NbtCompound tick = copy((NbtCompound) tag);
            if (dx != 0 || dz != 0) {
                shiftInt(tick, "x", dx);
                shiftInt(tick, "z", dz);
            }
            out.add(tick);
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
        double x = value(pos.get(0));
        double y = value(pos.get(1));
        double z = value(pos.get(2));
        NbtList moved = new NbtList();
        moved.add(new NbtDouble(x + dx));
        moved.add(new NbtDouble(y));
        moved.add(new NbtDouble(z + dz));
        entity.put("Pos", moved);
    }

    private static double value(NbtTag tag) {
        if (!(tag instanceof NbtDouble)) {
            throw new IllegalArgumentException("entity Pos must contain TAG_Double values");
        }
        return ((NbtDouble) tag).value();
    }

    private static void shiftInt(NbtCompound compound, String key, int delta) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtInt) {
            compound.put(key, new NbtInt(((NbtInt) tag).value() + delta));
        }
    }

    /** Shallow copy: scalar/array tags are immutable, nested compound/list tags are shared. */
    private static NbtCompound copy(NbtCompound source) {
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static NbtList requireList(NbtCompound compound, String key, String what) {
        NbtList list = optionalList(compound, key);
        if (!compound.contains(key)) {
            throw new IllegalArgumentException(what + " is missing the mandatory '" + key + "' list");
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

    private static NbtCompound optionalCompound(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag == null) {
            return new NbtCompound();
        }
        if (!(tag instanceof NbtCompound)) {
            throw new IllegalArgumentException("canonical chunk field '" + key
                    + "' must be a TAG_Compound, found " + tag.type());
        }
        return (NbtCompound) tag;
    }
}
