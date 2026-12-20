package com.chunkporter.core.anvil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Replays the captured delta log onto the decoded baseline sections, in strictly
 * increasing sequence order.
 *
 * <p>Block updates resolve the numeric state id through the baseline's
 * {@link RegistrySnapshot}. When the state is not yet in the section palette it is
 * appended (the canonical palette keeps the wire order and grows at the end) and the
 * container is marked dirty; the canonicalizer re-packs the data array with the bit
 * width implied by the new palette size. Biome deltas replace whole containers;
 * block-entity deltas merge into the matching 1.18-style block entity.</p>
 */
public final class DeltaReplayer {

    private final int chunkX;
    private final int chunkZ;
    private final int minSectionY;
    private final int sectionCount;
    private final List<ChunkSectionCodec> sections;
    private final List<NbtCompound> blockEntities;
    private final RegistrySnapshot snapshot;
    private final PalettedContainerCodec.DataArrayFormat sectionFormat;
    private long lastSequence = Long.MIN_VALUE;

    public DeltaReplayer(int chunkX, int chunkZ, int minSectionY, int sectionCount,
                         List<ChunkSectionCodec> sections, List<NbtCompound> blockEntities,
                         RegistrySnapshot snapshot) {
        this(chunkX, chunkZ, minSectionY, sectionCount, sections, blockEntities, snapshot,
                PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH);
    }

    public DeltaReplayer(int chunkX, int chunkZ, int minSectionY, int sectionCount,
                         List<ChunkSectionCodec> sections, List<NbtCompound> blockEntities,
                         RegistrySnapshot snapshot,
                         PalettedContainerCodec.DataArrayFormat sectionFormat) {
        if (sections == null || blockEntities == null || snapshot == null) {
            throw new IllegalArgumentException("sections, blockEntities and snapshot are required");
        }
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.minSectionY = minSectionY;
        this.sectionCount = sectionCount;
        this.sections = sections;
        this.blockEntities = blockEntities;
        this.snapshot = snapshot;
        this.sectionFormat = sectionFormat == null
                ? PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH : sectionFormat;
    }

    /** Applies every delta in list order, requiring strictly increasing sequences. */
    public void applyAll(List<ChunkDelta> deltas) throws CportFormatException {
        for (ChunkDelta delta : deltas) {
            if (delta.sequence() <= lastSequence) {
                throw new CportFormatException("delta sequence " + delta.sequence()
                        + " is not greater than the previous sequence " + lastSequence);
            }
            lastSequence = delta.sequence();
            apply(delta);
        }
    }

    private void apply(ChunkDelta delta) throws CportFormatException {
        NbtCompound payload = delta.payload();
        switch (delta.kind()) {
            case BLOCK_UPDATE:
                applyBlockUpdate(AnvilNbt.requireInt(payload, "X"),
                        AnvilNbt.requireInt(payload, "Y"),
                        AnvilNbt.requireInt(payload, "Z"),
                        AnvilNbt.requireInt(payload, "StateId"));
                break;
            case SECTION_BLOCKS_UPDATE:
                applySectionBlocksUpdate(AnvilNbt.requireList(payload, "Updates"));
                break;
            case BLOCK_ENTITY_DATA:
                applyBlockEntityData(payload);
                break;
            case CHUNK_BIOMES:
                applyChunkBiomes(payload);
                break;
            default:
                throw new CportFormatException("unsupported DeltaKind " + delta.kind());
        }
    }

    private void applySectionBlocksUpdate(NbtList updates) throws CportFormatException {
        for (int i = 0; i < updates.size(); i++) {
            NbtCompound update = AnvilNbt.requireCompoundAt(updates, i, "Updates[" + i + "]");
            applyBlockUpdate(AnvilNbt.requireInt(update, "X"),
                    AnvilNbt.requireInt(update, "Y"),
                    AnvilNbt.requireInt(update, "Z"),
                    AnvilNbt.requireInt(update, "StateId"));
        }
    }

    private void applyBlockUpdate(int x, int y, int z, int stateId) throws CportFormatException {
        if ((x >> 4) != chunkX || (z >> 4) != chunkZ) {
            throw new CportFormatException("block update at (" + x + ", " + y + ", " + z
                    + ") belongs to chunk (" + (x >> 4) + ", " + (z >> 4) + "), not ("
                    + chunkX + ", " + chunkZ + ")");
        }
        int sectionIndex = (y >> 4) - minSectionY;
        if (sectionIndex < 0 || sectionIndex >= sectionCount) {
            throw new CportFormatException("block update Y=" + y + " is outside the captured "
                    + sectionCount + " section(s) starting at Y=" + minSectionY);
        }
        if (snapshot.blockName(stateId) == null) {
            throw new CportFormatException("block state id " + stateId
                    + " is not present in the registry snapshot");
        }
        PalettedContainerCodec blockStates = sections.get(sectionIndex).blockStates();
        int paletteIndex = blockStates.indexOfPaletteId(stateId);
        if (paletteIndex < 0) {
            paletteIndex = blockStates.addPaletteId(stateId);
        }
        int cell = (((y & 15) << 8) | ((z & 15) << 4) | (x & 15));
        blockStates.setIndex(cell, paletteIndex);
    }

    private void applyBlockEntityData(NbtCompound payload) throws CportFormatException {
        int x = AnvilNbt.requireInt(payload, "X");
        int y = AnvilNbt.requireInt(payload, "Y");
        int z = AnvilNbt.requireInt(payload, "Z");
        String type = AnvilNbt.requireString(payload, "Type");
        NbtCompound data = AnvilNbt.requireCompound(payload, "Data");

        int existingIndex = findBlockEntity(x, y, z);
        NbtCompound merged = new NbtCompound();
        if (existingIndex >= 0) {
            for (Map.Entry<String, NbtTag> entry : blockEntities.get(existingIndex).entries()) {
                merged.put(entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<String, NbtTag> entry : data.entries()) {
            merged.put(entry.getKey(), entry.getValue());
        }
        if (!merged.contains("id") && type != null && !type.isEmpty()) {
            merged.put("id", new NbtString(type));
        }
        merged.put("x", new NbtInt(x));
        merged.put("y", new NbtInt(y));
        merged.put("z", new NbtInt(z));

        if (existingIndex >= 0) {
            blockEntities.set(existingIndex, merged);
        } else {
            blockEntities.add(merged);
        }
    }

    private int findBlockEntity(int x, int y, int z) {
        for (int i = 0; i < blockEntities.size(); i++) {
            NbtCompound entity = blockEntities.get(i);
            NbtTag px = entity.get("x");
            NbtTag py = entity.get("y");
            NbtTag pz = entity.get("z");
            if (px instanceof NbtInt && py instanceof NbtInt && pz instanceof NbtInt
                    && ((NbtInt) px).value() == x
                    && ((NbtInt) py).value() == y
                    && ((NbtInt) pz).value() == z) {
                return i;
            }
        }
        return -1;
    }

    private void applyChunkBiomes(NbtCompound payload) throws CportFormatException {
        int x = AnvilNbt.requireInt(payload, "X");
        int z = AnvilNbt.requireInt(payload, "Z");
        if (x != chunkX || z != chunkZ) {
            throw new CportFormatException("chunk_biomes delta for chunk (" + x + ", " + z
                    + ") does not match captured chunk (" + chunkX + ", " + chunkZ + ")");
        }
        byte[] raw = AnvilNbt.requireBytes(payload, "RawBiomes");
        WireReader reader = new WireReader(raw);
        List<PalettedContainerCodec> replacements = new ArrayList<PalettedContainerCodec>(sectionCount);
        for (int i = 0; i < sectionCount; i++) {
            replacements.add(PalettedContainerCodec.readBiomes(reader, sectionFormat));
        }
        if (reader.remaining() > 0) {
            throw new CportFormatException("chunk_biomes payload has " + reader.remaining()
                    + " trailing byte(s) after " + sectionCount + " biome container(s)");
        }
        for (int i = 0; i < sectionCount; i++) {
            sections.get(i).replaceBiomes(replacements.get(i));
        }
    }
}
