package com.chunkporter.core.anvil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.cport.CportFormatException;

/**
 * Decoder for the masked chunk-packet section wire format of 1.14.4 through 1.17.1,
 * the versions before 1.18 moved the biomes into per-section containers.
 *
 * <p>Differences from the 1.20.1 form that {@link CanonicalChunkParser} decodes
 * (all verified against the mapped jars, see {@code docs/anvil-parsing.md} and
 * {@code qa/F6/} / {@code qa/F7/}):</p>
 *
 * <ul>
 *   <li>Each section carries only a block-state container - there is no
 *       per-section biome container. Biomes travel as one flat big-endian int
 *       array: 1.14.4 appends 256 per-column ids ({@code z * 16 + x}) to the
 *       section buffer itself; 1.15.2, 1.16.5 and 1.17.1 keep a separate
 *       1024-entry biome container in the packet whose ids the capture layer
 *       appends after the section body.</li>
 *   <li>1.14/1.15 pack palette indices as one contiguous bit stream that may
 *       straddle a long ({@link PalettedContainerCodec#unpackStraddling});
 *       1.16.5/1.17.1 pack each cell inside one long (the 1.16+ form that
 *       {@link PalettedContainerCodec#readBlocks} already decodes). No version
 *       of this era has the {@code bits == 0} single-value encoding.</li>
 *   <li>The server writes only the sections named by the packet's
 *       {@code availableSections} mask (empty sections are skipped), so the
 *       capture layer of these versions prepends the 4-byte big-endian mask
 *       to {@code rawSectionBytes}. Sections missing from the wire are air.</li>
 * </ul>
 *
 * <p>Every value is validated; malformed input (truncation, wrong long count,
 * palette index out of range, missing or mis-sized biome tail, unknown air
 * state) is a {@link CportFormatException} and no partial chunk is ever
 * produced.</p>
 */
public final class LegacyWireChunkCodec {

    /** How each buffered section's block-state container is framed. */
    public enum SectionFormat {
        /** 1.14.4 / 1.15.2: one container per section, straddling contiguous bit stream. */
        STRADDLING_1_14,
        /** 1.16.5 / 1.17.1: one container per section, 1.16+ non-straddling VARINT_LENGTH form. */
        VARINT_1_16
    }

    /** How the chunk's biome ids are laid out behind the section body. */
    public enum BiomeTail {
        /**
         * 1.14.4: 256 per-column ids, {@code z * 16 + x}; each 4x4x4 cell takes
         * the middle of its 4x4 area, the same choice Mojang's 1.15 data fixer
         * makes (see {@code LegacySectionCodec#biomeSection}).
         */
        COLUMN_256,
        /**
         * 1.15.2: 1024 per-cell ids,
         * {@code sectionY * 64 + localY * 16 + localZ * 4 + localX}.
         */
        CELL_1024
    }

    private static final int MAX_LEGACY_SECTIONS = 16;
    private static final int BIOME_CELLS = 64;
    private static final String AIR_BLOCK = "minecraft:air";

    private LegacyWireChunkCodec() {
    }

    /**
     * Decodes {@code [4-byte mask][sections...][biome tail]} into one codec per
     * section, biomes included. Sections whose mask bit is unset become
     * single-valued air containers.
     *
     * @param rawSectionBytes the capture layer's prefixed section bytes
     * @param sectionCount number of sections in the dimension (16 for 1.14/1.15)
     * @param tail how the biome id tail is laid out
     * @param snapshot resolves the numeric ids used inside the bytes
     */
    public static List<ChunkSectionCodec> readAll(byte[] rawSectionBytes, int sectionCount,
                                                  BiomeTail tail, RegistrySnapshot snapshot)
            throws CportFormatException {
        return readAll(rawSectionBytes, sectionCount, tail, snapshot,
                SectionFormat.STRADDLING_1_14);
    }

    /**
     * Decodes {@code [4-byte mask][sections...][biome tail]} into one codec per
     * section, biomes included. Sections whose mask bit is unset become
     * single-valued air containers.
     *
     * @param rawSectionBytes the capture layer's prefixed section bytes
     * @param sectionCount number of sections in the dimension (16 for 1.14-1.17)
     * @param tail how the biome id tail is laid out
     * @param snapshot resolves the numeric ids used inside the bytes
     * @param format how each buffered section's block-state container is framed
     */
    public static List<ChunkSectionCodec> readAll(byte[] rawSectionBytes, int sectionCount,
                                                  BiomeTail tail, RegistrySnapshot snapshot,
                                                  SectionFormat format)
            throws CportFormatException {
        if (rawSectionBytes == null) {
            throw new IllegalArgumentException("rawSectionBytes must not be null");
        }
        if (sectionCount <= 0 || sectionCount > MAX_LEGACY_SECTIONS) {
            throw new IllegalArgumentException("sectionCount must be in 1.." + MAX_LEGACY_SECTIONS
                    + ", found " + sectionCount);
        }
        if (tail == null || snapshot == null || format == null) {
            throw new IllegalArgumentException("tail, snapshot and format must not be null");
        }
        WireReader reader = new WireReader(rawSectionBytes);
        int mask = reader.readInt();
        if ((mask >>> sectionCount) != 0) {
            throw new CportFormatException("legacy chunk section mask 0x"
                    + Integer.toHexString(mask) + " names sections beyond the " + sectionCount
                    + " expected");
        }
        int airStateId = -1;
        PalettedContainerCodec[] blocks = new PalettedContainerCodec[sectionCount];
        int[] blockCounts = new int[sectionCount];
        for (int i = 0; i < sectionCount; i++) {
            if ((mask & (1 << i)) != 0) {
                blockCounts[i] = reader.readUnsignedShort();
                blocks[i] = format == SectionFormat.STRADDLING_1_14
                        ? PalettedContainerCodec.readBlocksLegacyStraddling(reader)
                        : PalettedContainerCodec.readBlocks(reader,
                                PalettedContainerCodec.DataArrayFormat.VARINT_LENGTH);
            } else {
                if (airStateId < 0) {
                    airStateId = findAirBlockStateId(snapshot);
                }
                blocks[i] = PalettedContainerCodec.singleValuedBlocks(airStateId);
            }
        }
        int[] biomeIds = readBiomeTail(reader, tail);
        List<ChunkSectionCodec> sections = new ArrayList<ChunkSectionCodec>(sectionCount);
        for (int i = 0; i < sectionCount; i++) {
            sections.add(new ChunkSectionCodec(blockCounts[i], blocks[i],
                    biomeContainer(tail, biomeIds, i)));
        }
        return Collections.unmodifiableList(sections);
    }

    private static int[] readBiomeTail(WireReader reader, BiomeTail tail)
            throws CportFormatException {
        int expected = tail == BiomeTail.COLUMN_256 ? 256 : 1024;
        int remaining = reader.remaining();
        if (remaining != expected * 4) {
            throw new CportFormatException("legacy chunk biome tail: expected " + (expected * 4)
                    + " byte(s) for " + expected + " id(s) (" + tail
                    + "), found " + remaining + " trailing byte(s)");
        }
        int[] ids = new int[expected];
        for (int i = 0; i < expected; i++) {
            ids[i] = reader.readInt();
        }
        return ids;
    }

    private static PalettedContainerCodec biomeContainer(BiomeTail tail, int[] biomeIds,
                                                         int sectionY) throws CportFormatException {
        int[] cells = new int[BIOME_CELLS];
        if (tail == BiomeTail.COLUMN_256) {
            // 1.14: 256 per-column ids (z * 16 + x); sample the middle of the
            // 4x4 area, the same choice Mojang's 1.15 data fixer makes.
            for (int cell = 0; cell < BIOME_CELLS; cell++) {
                int x = (cell & 3) * 4 + 2;
                int z = ((cell >> 2) & 3) * 4 + 2;
                cells[cell] = biomeIds[z * 16 + x];
            }
        } else {
            // 1.15: 1024 per-cell ids, sectionY * 64 + cell.
            int base = sectionY * BIOME_CELLS;
            for (int cell = 0; cell < BIOME_CELLS; cell++) {
                cells[cell] = biomeIds[base + cell];
            }
        }
        return PalettedContainerCodec.fromBiomeRegistryIds(cells);
    }

    private static int findAirBlockStateId(RegistrySnapshot snapshot)
            throws CportFormatException {
        for (int i = 0; i < snapshot.blockStateCount(); i++) {
            if (AIR_BLOCK.equals(snapshot.blockName(i))) {
                return i;
            }
        }
        throw new CportFormatException("the registry snapshot has no " + AIR_BLOCK
                + " block state; the sections missing from a legacy chunk packet "
                + "cannot be filled");
    }
}