package com.chunkporter.core.anvil;

import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;

/**
 * The public entry point of the 1.20.1 packet → canonical chunk parser.
 *
 * <p>{@link #toCanonical(CapturedChunk)} decodes the baseline's raw section bytes,
 * replays the recorded delta log in order, and returns the {@code Data} compound of a
 * {@code .cport} chunk entry (see {@code docs/cport-format.md} §7). Numeric ids are
 * always resolved through the baseline's {@code RegistrySnapshot}; no live registry is
 * ever consulted.</p>
 *
 * <p>The section count and the lowest section Y come from the dimension's height, not
 * from the payload length, so the overworld defaults ({@code -4} and {@code 24}) are
 * exposed as constants and can be overridden for other dimensions.</p>
 */
public final class CanonicalChunkParser {

    /** Lowest section Y of the 1.20.1 overworld. */
    public static final int DEFAULT_MIN_SECTION_Y = -4;

    /** Number of sections in the 1.20.1 overworld (height 384). */
    public static final int DEFAULT_SECTION_COUNT = 24;

    private CanonicalChunkParser() {
    }

    /** Parses an overworld captured chunk ({@code Y = -4..19}). */
    public static NbtCompound toCanonical(CapturedChunk chunk) throws CportFormatException {
        return toCanonical(chunk, DEFAULT_MIN_SECTION_Y, DEFAULT_SECTION_COUNT);
    }

    /**
     * Parses a captured chunk with an explicit section window.
     *
     * @param minSectionY lowest section Y of the dimension (overworld {@code -4})
     * @param sectionCount number of sections in the dimension height (overworld 24)
     */
    public static NbtCompound toCanonical(CapturedChunk chunk, int minSectionY, int sectionCount)
            throws CportFormatException {
        return toCanonical(chunk, minSectionY, sectionCount,
                PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH);
    }

    /**
     * Parses a captured chunk with an explicit section window and paletted-container
     * wire format (26.3 captures omit the long-array length prefix).
     */
    public static NbtCompound toCanonical(CapturedChunk chunk, int minSectionY, int sectionCount,
                                          PalettedContainerCodec.DataArrayFormat sectionFormat)
            throws CportFormatException {
        if (chunk == null) {
            throw new IllegalArgumentException("chunk must not be null");
        }
        if (sectionCount <= 0) {
            throw new IllegalArgumentException("sectionCount must be positive");
        }
        ChunkBaseline baseline = chunk.baseline();
        List<ChunkSectionCodec> sections = new ArrayList<ChunkSectionCodec>(
                ChunkSectionCodec.readAll(baseline.rawSectionBytes(), sectionCount, sectionFormat));
        List<NbtCompound> blockEntities = new ArrayList<NbtCompound>(baseline.blockEntities());
        new DeltaReplayer(baseline.x(), baseline.z(), minSectionY, sectionCount, sections,
                blockEntities, baseline.snapshot(), sectionFormat).applyAll(chunk.deltas());
        return new ChunkCanonicalizer(baseline.snapshot(), minSectionY)
                .canonicalize(sections, blockEntities, baseline.heightmaps());
    }

    /**
     * Parses a 1.14.4 - 1.17.1 captured chunk. The section wire format predates
     * the 1.18 per-section biome containers (one block container per section,
     * biome ids in a flat tail) and the capture layer of these versions
     * prepends the packet's section mask; see {@link LegacyWireChunkCodec}.
     *
     * @param minSectionY lowest section Y of the dimension (0 for 1.14-1.17)
     * @param sectionCount number of sections in the dimension (16 for 1.14-1.17)
     * @param biomeTail how the biome id tail is laid out
     */
    public static NbtCompound toCanonicalLegacy(CapturedChunk chunk, int minSectionY,
                                                int sectionCount,
                                                LegacyWireChunkCodec.BiomeTail biomeTail)
            throws CportFormatException {
        return toCanonicalLegacy(chunk, minSectionY, sectionCount, biomeTail,
                LegacyWireChunkCodec.SectionFormat.STRADDLING_1_14);
    }

    /**
     * Parses a 1.14.4 - 1.17.1 captured chunk with an explicit section container
     * format (1.14/1.15 straddling bit stream, 1.16.5/1.17.1 plain 1.16+ form).
     */
    public static NbtCompound toCanonicalLegacy(CapturedChunk chunk, int minSectionY,
                                                int sectionCount,
                                                LegacyWireChunkCodec.BiomeTail biomeTail,
                                                LegacyWireChunkCodec.SectionFormat sectionFormat)
            throws CportFormatException {
        if (chunk == null) {
            throw new IllegalArgumentException("chunk must not be null");
        }
        if (sectionCount <= 0) {
            throw new IllegalArgumentException("sectionCount must be positive");
        }
        ChunkBaseline baseline = chunk.baseline();
        List<ChunkSectionCodec> sections = LegacyWireChunkCodec.readAll(
                baseline.rawSectionBytes(), sectionCount, biomeTail, baseline.snapshot(),
                sectionFormat);
        List<NbtCompound> blockEntities = new ArrayList<NbtCompound>(baseline.blockEntities());
        // The capture delta kinds of this era (BLOCK_UPDATE, SECTION_BLOCKS_UPDATE,
        // BLOCK_ENTITY_DATA) never read a wire container, so the delta replayer's
        // container format is irrelevant here.
        new DeltaReplayer(baseline.x(), baseline.z(), minSectionY, sectionCount, sections,
                blockEntities, baseline.snapshot()).applyAll(chunk.deltas());
        return new ChunkCanonicalizer(baseline.snapshot(), minSectionY)
                .canonicalize(sections, blockEntities, baseline.heightmaps());
    }
}
