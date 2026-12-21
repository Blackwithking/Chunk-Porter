package com.chunkporter.core.anvil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.chunkporter.core.cport.CportFormatException;

/**
 * One decoded {@code LevelChunkSection} from a 1.20.1 chunk packet: the non-air block
 * count (a wire sanity value only, not part of the canonical chunk), the block-state
 * container and the biome container.
 */
public final class ChunkSectionCodec {

    private final int nonEmptyBlockCount;
    private final PalettedContainerCodec blockStates;
    private PalettedContainerCodec biomes;

    public ChunkSectionCodec(int nonEmptyBlockCount, PalettedContainerCodec blockStates,
                             PalettedContainerCodec biomes) {
        this.nonEmptyBlockCount = nonEmptyBlockCount;
        this.blockStates = blockStates;
        this.biomes = biomes;
    }

    /**
     * Decodes exactly {@code sectionCount} sections from the concatenated section
     * bytes of a chunk packet.
     *
     * <p>Vanilla reads the same way: exactly {@code sectionCount} sections, without
     * validating the trailing region. Two real-world quirks of modded 1.20.1 senders
     * (observed in a 367-mod pack) are therefore tolerated: trailing bytes after the
     * last section (vanilla buffer over-allocation can leave zero padding, and some
     * modded senders append extra copies of the last section) and a
     * {@code nonEmptyBlockCount} above 4096 (vanilla stores it as a raw short and
     * never validates it; the block-state container still validates the actual
     * cells). Truncation and malformed containers remain hard errors, so a partial
     * chunk is never returned.</p>
     */
    public static List<ChunkSectionCodec> readAll(byte[] rawSectionBytes, int sectionCount)
            throws CportFormatException {
        return readAll(rawSectionBytes, sectionCount, PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH);
    }

    /** Reads the sections using the given paletted-container wire format. */
    public static List<ChunkSectionCodec> readAll(byte[] rawSectionBytes, int sectionCount,
                                                  PalettedContainerCodec.DataArrayFormat format)
            throws CportFormatException {
        if (rawSectionBytes == null) {
            throw new IllegalArgumentException("rawSectionBytes must not be null");
        }
        if (sectionCount <= 0) {
            throw new IllegalArgumentException("sectionCount must be positive");
        }
        WireReader reader = new WireReader(rawSectionBytes);
        List<ChunkSectionCodec> sections = new ArrayList<ChunkSectionCodec>(sectionCount);
        for (int i = 0; i < sectionCount; i++) {
            int blockCount = reader.readUnsignedShort();
            PalettedContainerCodec blocks = PalettedContainerCodec.readBlocks(reader, format);
            PalettedContainerCodec biomes = PalettedContainerCodec.readBiomes(reader, format);
            sections.add(new ChunkSectionCodec(blockCount, blocks, biomes));
        }
        return Collections.unmodifiableList(sections);
    }

    /** Non-empty block count as written on the wire (0..4096). */
    public int nonEmptyBlockCount() {
        return nonEmptyBlockCount;
    }

    public PalettedContainerCodec blockStates() {
        return blockStates;
    }

    public PalettedContainerCodec biomes() {
        return biomes;
    }

    /** Replaces the biome container (a {@code CHUNK_BIOMES} delta). */
    public void replaceBiomes(PalettedContainerCodec newBiomes) {
        this.biomes = newBiomes;
    }
}
