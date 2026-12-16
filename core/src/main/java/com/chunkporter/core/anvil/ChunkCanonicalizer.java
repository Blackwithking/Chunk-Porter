package com.chunkporter.core.anvil;

import java.util.List;
import java.util.Map;

import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Builds the canonical 1.18-style chunk NBT from decoded sections, block entities and
 * heightmaps, resolving every numeric id through the baseline's
 * {@link RegistrySnapshot}.
 *
 * <p>Output shape (see {@code docs/cport-format.md} §7): {@code sections},
 * {@code block_entities}, {@code Entities} (empty — the capture layer records
 * entities separately), {@code Heightmaps}, {@code Status = minecraft:full} and
 * {@code DataVersion = 3465} (the 1.20.1 data version). Lighting is never emitted,
 * and section compounds contain only {@code Y}, {@code block_states} and
 * {@code biomes}.</p>
 */
public final class ChunkCanonicalizer {

    /** The 1.20.1 data version, retained for wire compatibility with region readers. */
    public static final int DATA_VERSION = 3465;

    /** Exporters only release fully generated chunks. */
    public static final String STATUS = "minecraft:full";

    private final RegistrySnapshot snapshot;
    private final int minSectionY;

    public ChunkCanonicalizer(RegistrySnapshot snapshot, int minSectionY) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        this.snapshot = snapshot;
        this.minSectionY = minSectionY;
    }

    public NbtCompound canonicalize(List<ChunkSectionCodec> sections,
                                    List<NbtCompound> blockEntities,
                                    NbtCompound heightmaps) throws CportFormatException {
        NbtCompound root = new NbtCompound();

        NbtList sectionList = new NbtList();
        for (int i = 0; i < sections.size(); i++) {
            sectionList.add(canonicalSection(minSectionY + i, sections.get(i)));
        }
        root.put("sections", sectionList);

        NbtList entityList = new NbtList();
        for (NbtCompound blockEntity : blockEntities) {
            entityList.add(blockEntity);
        }
        root.put("block_entities", entityList);

        root.put("Entities", new NbtList());

        NbtCompound heightmapCopy = new NbtCompound();
        if (heightmaps != null) {
            for (Map.Entry<String, NbtTag> entry : heightmaps.entries()) {
                heightmapCopy.put(entry.getKey(), entry.getValue());
            }
        }
        root.put("Heightmaps", heightmapCopy);

        root.put("Status", new NbtString(STATUS));
        root.put("DataVersion", new NbtInt(DATA_VERSION));
        return root;
    }

    private NbtCompound canonicalSection(int sectionY, ChunkSectionCodec section)
            throws CportFormatException {
        NbtCompound out = new NbtCompound();
        out.put("Y", new NbtByte((byte) sectionY));
        out.put("block_states", canonicalBlockStates(section.blockStates()));
        out.put("biomes", canonicalBiomes(section.biomes()));
        return out;
    }

    private NbtCompound canonicalBlockStates(PalettedContainerCodec container)
            throws CportFormatException {
        NbtList palette = new NbtList();
        for (int i = 0; i < container.paletteSize(); i++) {
            palette.add(blockPaletteEntry(container.paletteId(i)));
        }
        NbtCompound out = new NbtCompound();
        out.put("palette", palette);
        long[] data = container.canonicalData();
        if (data != null) {
            out.put("data", new NbtLongArray(data));
        }
        return out;
    }

    private NbtCompound blockPaletteEntry(int stateId) throws CportFormatException {
        String name = snapshot.blockName(stateId);
        if (name == null || name.isEmpty()) {
            throw new CportFormatException("block state id " + stateId
                    + " is not present in the registry snapshot");
        }
        NbtCompound entry = new NbtCompound();
        entry.put("Name", new NbtString(name));
        NbtCompound properties = snapshot.blockProperties(stateId);
        if (properties != null && properties.size() > 0) {
            NbtCompound copy = new NbtCompound();
            for (Map.Entry<String, NbtTag> property : properties.entries()) {
                copy.put(property.getKey(), property.getValue());
            }
            entry.put("Properties", copy);
        }
        return entry;
    }

    private NbtCompound canonicalBiomes(PalettedContainerCodec container)
            throws CportFormatException {
        NbtList palette = new NbtList();
        for (int i = 0; i < container.paletteSize(); i++) {
            int biomeId = container.paletteId(i);
            String name = snapshot.biomeName(biomeId);
            if (name == null || name.isEmpty()) {
                throw new CportFormatException("biome id " + biomeId
                        + " is not present in the registry snapshot");
            }
            palette.add(new NbtString(name));
        }
        NbtCompound out = new NbtCompound();
        out.put("palette", palette);
        long[] data = container.canonicalData();
        if (data != null) {
            out.put("data", new NbtLongArray(data));
        }
        return out;
    }
}
