package com.chunkporter.core.anvil;

import com.chunkporter.core.cport.CportFormatException;

/**
 * Decoder for the 1.20.1 network form of a {@code PalettedContainer}.
 *
 * <p>Wire layout (verified against real capture dumps, see
 * {@code docs/anvil-parsing.md}):</p>
 *
 * <pre>
 * byte    bits             0 = single valued, 1..8 = indirect (blocks 4..8,
 *                          biomes 1..3), above the indirect maximum = direct
 * if bits == 0:
 *   VarInt single value    the only registry id in the container
 *   VarInt data length     always 0 for a single-valued container
 * else if indirect:
 *   VarInt palette length  >= 1
 *   VarInt palette ids     palette length entries
 *   VarInt long count      must match the size implied by bits/entry count
 *   long[] data            long count big-endian longs
 * else (direct):
 *   VarInt long count
 *   long[] data            each entry is a registry id, no palette on the wire
 * </pre>
 *
 * <p>The codec keeps registry ids (never a live registry), the decoded palette
 * indices and the original packed longs so an untouched container can be emitted
 * verbatim. {@link #canonicalData()} re-packs only when the palette changed, when the
 * wire used a direct palette, or when the wire bit width differs from the canonical
 * width implied by the palette size.</p>
 *
 * <p>All malformed input (truncation, wrong long count, palette index out of range,
 * zero-length indirect palette, absurd palette size) is reported as
 * {@link CportFormatException}.</p>
 */
public final class PalettedContainerCodec {

    /** Number of block cells in a section. */
    public static final int BLOCK_ENTRIES = 4096;

    /** Number of 4x4x4 biome cells in a section. */
    public static final int BIOME_ENTRIES = 64;

    private static final int BLOCK_MIN_BITS = 4;
    private static final int BLOCK_MAX_INDIRECT_BITS = 8;
    private static final int BLOCK_MAX_CANONICAL_BITS = 8;
    private static final int BIOME_MIN_BITS = 1;
    private static final int BIOME_MAX_INDIRECT_BITS = 3;
    private static final int BIOME_MAX_CANONICAL_BITS = 6;

    private final int entryCount;
    private final int minBits;
    private final int maxIndirectBits;
    private final int maxCanonicalBits;
    private final int maxPaletteEntries;
    private final int wireBits;
    private final boolean direct;

    private int[] palette;
    private int[] indices;
    private long[] packed;
    private boolean dirty;

    private PalettedContainerCodec(int entryCount, int minBits, int maxIndirectBits,
                                   int maxCanonicalBits, int maxPaletteEntries,
                                   int wireBits, boolean direct, int[] palette,
                                   int[] indices, long[] packed, boolean dirty) {
        this.entryCount = entryCount;
        this.minBits = minBits;
        this.maxIndirectBits = maxIndirectBits;
        this.maxCanonicalBits = maxCanonicalBits;
        this.maxPaletteEntries = maxPaletteEntries;
        this.wireBits = wireBits;
        this.direct = direct;
        this.palette = palette;
        this.indices = indices;
        this.packed = packed;
        this.dirty = dirty;
    }

    /**
     * How the packed data array length is framed on the wire.
     *
     * <p>1.20.1..1.21.1 write a VarInt long count before the packed longs (and a
     * zero long count after a single-valued palette). 26.3 writes the longs at a
     * fixed size derived from the bits byte and the cell count, with no length
     * prefix, and a single-valued container carries no trailing data array.</p>
     */
    public enum DataArrayFormat {
        /** 1.20.1..1.21.1: VarInt long count (and a zero length after single value). */
        VARINT_LENGTH,
        /** 26.x: fixed-size packed longs, no length prefix. */
        FIXED_SIZE
    }

    /** Reads the block-state container of one section (1.20.1..1.21.1 wire). */
    public static PalettedContainerCodec readBlocks(WireReader reader) throws CportFormatException {
        return readBlocks(reader, DataArrayFormat.VARINT_LENGTH);
    }

    /** Reads the block-state container of one section in the given wire format. */
    public static PalettedContainerCodec readBlocks(WireReader reader, DataArrayFormat format)
            throws CportFormatException {
        return read(reader, BLOCK_ENTRIES, BLOCK_MIN_BITS, BLOCK_MAX_INDIRECT_BITS,
                BLOCK_MAX_CANONICAL_BITS, 1 << BLOCK_MAX_INDIRECT_BITS, "block_states", format);
    }

    /**
     * Reads the block-state container of one section in the pre-20w17a wire
     * format (1.14 - 1.16.5, see {@code docs/anvil-parsing.md}): the bit byte is
     * never 0 (a fully air section still uses the 4-bit linear palette), widths
     * at or below the indirect maximum keep an on-wire palette, wider ones use
     * the global palette (bare registry ids), and the packed indices form one
     * contiguous bit stream that may straddle a {@code long} boundary. The long
     * count is always framed by a VarInt. There is no per-section biome container
     * in this format; the caller supplies biome data separately.
     */
    public static PalettedContainerCodec readBlocksLegacyStraddling(WireReader reader)
            throws CportFormatException {
        String what = "block_states";
        int wireBits = reader.readUnsignedByte();
        if (wireBits > 32) {
            throw new CportFormatException(what + ": bits per entry " + wireBits
                    + " is out of range");
        }
        // Faithful to BlockStateContainer.setBits: any wire width <= 4 is the
        // 4-bit linear palette; widths above the indirect maximum select the
        // global palette, whose wire width is kept verbatim.
        int bits = wireBits <= 4 ? 4 : wireBits;
        int expectedLongs = (BLOCK_ENTRIES * bits + 63) >>> 6;
        if (wireBits > BLOCK_MAX_INDIRECT_BITS) {
            // Direct palette: the wire carries registry ids, not palette indices.
            int longCount = requireNonNegative(reader.readVarInt(), what + " long count");
            if (longCount != expectedLongs) {
                throw new CportFormatException(what + ": data array length " + longCount
                        + " does not match " + bits + " bits per entry over " + BLOCK_ENTRIES
                        + " cells (expected " + expectedLongs + ")");
            }
            long[] longs = readLongs(reader, longCount);
            int[] rawIds = unpackStraddling(longs, bits, BLOCK_ENTRIES, null, what);
            return fromDirect(BLOCK_ENTRIES, BLOCK_MIN_BITS, BLOCK_MAX_INDIRECT_BITS,
                    BLOCK_MAX_CANONICAL_BITS, 1 << BLOCK_MAX_INDIRECT_BITS, bits, rawIds);
        }
        int paletteSize = requireNonNegative(reader.readVarInt(), what + " palette length");
        if (paletteSize < 1) {
            throw new CportFormatException(what + ": palette length must be at least 1, found 0");
        }
        if (paletteSize > (1 << bits)) {
            throw new CportFormatException(what + ": palette length " + paletteSize
                    + " cannot be indexed with " + bits + " bit(s)");
        }
        int[] palette = new int[paletteSize];
        for (int i = 0; i < paletteSize; i++) {
            palette[i] = requireNonNegative(reader.readVarInt(), what + " palette id " + i);
        }
        int longCount = requireNonNegative(reader.readVarInt(), what + " long count");
        if (longCount != expectedLongs) {
            throw new CportFormatException(what + ": data array length " + longCount
                    + " does not match " + bits + " bits per entry over " + BLOCK_ENTRIES
                    + " cells (expected " + expectedLongs + ")");
        }
        long[] longs = readLongs(reader, longCount);
        int[] indices = unpackStraddling(longs, bits, BLOCK_ENTRIES, palette, what);
        // dirty = true: the wire packing straddles longs, so the canonical
        // (non-straddling) data must be re-packed from the decoded indices.
        return new PalettedContainerCodec(BLOCK_ENTRIES, BLOCK_MIN_BITS, BLOCK_MAX_INDIRECT_BITS,
                BLOCK_MAX_CANONICAL_BITS, 1 << BLOCK_MAX_INDIRECT_BITS, bits, false, palette,
                indices, longs, true);
    }

    /**
     * A single-valued block container (every cell the same registry id), used for
     * sections the server omitted from a legacy chunk packet.
     */
    public static PalettedContainerCodec singleValuedBlocks(int registryId) {
        return new PalettedContainerCodec(BLOCK_ENTRIES, BLOCK_MIN_BITS, BLOCK_MAX_INDIRECT_BITS,
                BLOCK_MAX_CANONICAL_BITS, 1 << BLOCK_MAX_INDIRECT_BITS, 0, false,
                new int[] {registryId}, new int[BLOCK_ENTRIES], null, false);
    }

    /**
     * Builds a biome container from per-cell biome registry ids (the legacy wire
     * tail form): the palette keeps first-encounter order, exactly like the
     * direct-palette decode above.
     */
    public static PalettedContainerCodec fromBiomeRegistryIds(int[] biomeIds)
            throws CportFormatException {
        if (biomeIds == null) {
            throw new IllegalArgumentException("biomeIds must not be null");
        }
        return fromDirect(BIOME_ENTRIES, BIOME_MIN_BITS, BIOME_MAX_INDIRECT_BITS,
                BIOME_MAX_CANONICAL_BITS, BIOME_ENTRIES, 0, biomeIds);
    }

    /** Reads the biome container of one section (1.20.1..1.21.1 wire). */
    public static PalettedContainerCodec readBiomes(WireReader reader) throws CportFormatException {
        return readBiomes(reader, DataArrayFormat.VARINT_LENGTH);
    }

    /** Reads the biome container of one section in the given wire format. */
    public static PalettedContainerCodec readBiomes(WireReader reader, DataArrayFormat format)
            throws CportFormatException {
        return read(reader, BIOME_ENTRIES, BIOME_MIN_BITS, BIOME_MAX_INDIRECT_BITS,
                BIOME_MAX_CANONICAL_BITS, BIOME_ENTRIES, "biomes", format);
    }

    private static PalettedContainerCodec read(WireReader reader, int entryCount, int minBits,
                                               int maxIndirectBits, int maxCanonicalBits,
                                               int maxPaletteEntries, String what,
                                               DataArrayFormat format)
            throws CportFormatException {
        int bits = reader.readUnsignedByte();
        if (bits > 32) {
            throw new CportFormatException(what + ": bits per entry " + bits + " is out of range");
        }
        if (bits == 0) {
            int value = requireNonNegative(reader.readVarInt(), what + " single palette value");
            if (format == DataArrayFormat.VARINT_LENGTH) {
                int dataLength = requireNonNegative(reader.readVarInt(), what + " data length");
                if (dataLength != 0) {
                    throw new CportFormatException(what
                            + ": single-valued palette must have a zero data array length, found "
                            + dataLength);
                }
            }
            int[] oneValue = {value};
            return new PalettedContainerCodec(entryCount, minBits, maxIndirectBits,
                    maxCanonicalBits, maxPaletteEntries, 0, false, oneValue,
                    new int[entryCount], null, false);
        }

        int longCount;
        if (bits > maxIndirectBits) {
            // Direct palette: the wire carries registry ids, not palette indices.
            longCount = readLongCount(reader, entryCount, bits, what, format);
            long[] longs = readLongs(reader, longCount);
            int[] rawIds = unpack(longs, bits, entryCount, null, what);
            return fromDirect(entryCount, minBits, maxIndirectBits, maxCanonicalBits,
                    maxPaletteEntries, bits, rawIds);
        }

        int paletteSize = requireNonNegative(reader.readVarInt(), what + " palette length");
        if (paletteSize < 1) {
            throw new CportFormatException(what + ": palette length must be at least 1, found 0");
        }
        if (paletteSize > (1 << bits)) {
            throw new CportFormatException(what + ": palette length " + paletteSize
                    + " cannot be indexed with " + bits + " bit(s)");
        }
        int[] palette = new int[paletteSize];
        for (int i = 0; i < paletteSize; i++) {
            palette[i] = requireNonNegative(reader.readVarInt(), what + " palette id " + i);
        }
        longCount = readLongCount(reader, entryCount, bits, what, format);
        long[] longs = readLongs(reader, longCount);
        int[] indices = unpack(longs, bits, entryCount, palette, what);
        return new PalettedContainerCodec(entryCount, minBits, maxIndirectBits,
                maxCanonicalBits, maxPaletteEntries, bits, false, palette, indices, longs, false);
    }

    private static int readLongCount(WireReader reader, int entryCount, int bits, String what,
                                     DataArrayFormat format) throws CportFormatException {
        int expected = expectedLongCount(entryCount, bits);
        if (format == DataArrayFormat.FIXED_SIZE) {
            return expected;
        }
        int longCount = requireNonNegative(reader.readVarInt(), what + " long count");
        checkLongCount(longCount, entryCount, bits, what);
        return longCount;
    }

    private static int expectedLongCount(int entryCount, int bits) {
        int perLong = 64 / bits;
        return (entryCount + perLong - 1) / perLong;
    }

    /**
     * Unpacks a canonical (non-straddling) packed index array. Validates the array
     * length against the implied long count; every index stays inside one long per
     * the canonical packing rule.
     */
    public static int[] unpack(long[] data, int bits, int entryCount, String what)
            throws CportFormatException {
        if (bits < 1 || bits > 32) {
            throw new CportFormatException(what + ": bits per entry " + bits + " is out of range");
        }
        int perLong = 64 / bits;
        int expected = (entryCount + perLong - 1) / perLong;
        if (data.length != expected) {
            throw new CportFormatException(what + ": data array length " + data.length
                    + " does not match " + bits + " bits per entry over " + entryCount
                    + " cells (expected " + expected + ")");
        }
        return unpack(data, bits, entryCount, null, what);
    }

    private static PalettedContainerCodec fromDirect(int entryCount, int minBits,
                                                     int maxIndirectBits, int maxCanonicalBits,
                                                     int maxPaletteEntries, int bits,
                                                     int[] registryIds)
            throws CportFormatException {
        // Keep first-encounter order so the canonical palette is deterministic.
        int[] palette = new int[Math.min(registryIds.length, maxPaletteEntries)];
        int[] indices = new int[entryCount];
        int size = 0;
        for (int i = 0; i < registryIds.length; i++) {
            int id = registryIds[i];
            int found = -1;
            for (int p = 0; p < size; p++) {
                if (palette[p] == id) {
                    found = p;
                    break;
                }
            }
            if (found < 0) {
                if (size >= maxPaletteEntries) {
                    throw new CportFormatException("a section cannot hold more than "
                            + maxPaletteEntries + " distinct palette entries");
                }
                if (size == palette.length) {
                    palette = java.util.Arrays.copyOf(palette,
                            Math.min(maxPaletteEntries, Math.max(1, size * 2)));
                }
                found = size;
                palette[size++] = id;
            }
            indices[i] = found;
        }
        int[] trimmed = java.util.Arrays.copyOf(palette, size);
        return new PalettedContainerCodec(entryCount, minBits, maxIndirectBits,
                maxCanonicalBits, maxPaletteEntries, bits, true, trimmed, indices, null, true);
    }

    /**
     * Unpacks the pre-20w17a contiguous (straddling) bit stream: cell {@code i}
     * starts at bit {@code i * bits} of the stream and may span two longs. The
     * array must hold exactly {@code ceil(entryCount * bits / 64)} longs.
     */
    public static int[] unpackStraddling(long[] data, int bits, int entryCount, int[] palette,
                                         String what) throws CportFormatException {
        if (bits < 1 || bits > 32) {
            throw new CportFormatException(what + ": bits per entry " + bits + " is out of range");
        }
        int expected = (entryCount * bits + 63) >>> 6;
        if (data.length != expected) {
            throw new CportFormatException(what + ": data array length " + data.length
                    + " does not match " + bits + " bits per entry over " + entryCount
                    + " cells (expected " + expected + ")");
        }
        long mask = (1L << bits) - 1L;
        int[] values = new int[entryCount];
        for (int i = 0; i < entryCount; i++) {
            long bit = (long) i * (long) bits;
            int longIndex = (int) (bit >>> 6);
            int offset = (int) (bit & 63L);
            long value = data[longIndex] >>> offset;
            if (offset + bits > 64) {
                if (longIndex + 1 >= data.length) {
                    throw new CportFormatException(what + ": truncated bit stream at cell " + i);
                }
                value |= data[longIndex + 1] << (64 - offset);
            }
            int entry = (int) (value & mask);
            if (palette != null && entry >= palette.length) {
                throw new CportFormatException(what + ": palette index " + entry
                        + " at cell " + i + " is out of range for a palette of "
                        + palette.length + " entry/entries");
            }
            if (palette == null && entry < 0) {
                throw new CportFormatException(what + ": negative direct registry id " + entry);
            }
            values[i] = entry;
        }
        return values;
    }

    private static int[] unpack(long[] longs, int bits, int entryCount, int[] palette, String what)
            throws CportFormatException {
        int perLong = 64 / bits;
        long mask = (bits >= 64) ? -1L : (1L << bits) - 1L;
        int[] values = new int[entryCount];
        for (int i = 0; i < entryCount; i++) {
            int longIndex = i / perLong;
            int bitIndex = (i % perLong) * bits;
            int value = (int) ((longs[longIndex] >>> bitIndex) & mask);
            if (palette != null && value >= palette.length) {
                throw new CportFormatException(what + ": palette index " + value
                        + " at cell " + i + " is out of range for a palette of "
                        + palette.length + " entry/entries");
            }
            if (palette == null && value < 0) {
                throw new CportFormatException(what + ": negative direct registry id " + value);
            }
            values[i] = value;
        }
        return values;
    }

    private static void checkLongCount(int longCount, int entryCount, int bits, String what)
            throws CportFormatException {
        int perLong = 64 / bits;
        int expected = (entryCount + perLong - 1) / perLong;
        if (longCount != expected) {
            throw new CportFormatException(what + ": data array length " + longCount
                    + " does not match " + bits + " bits per entry over " + entryCount
                    + " cells (expected " + expected + ")");
        }
    }

    private static long[] readLongs(WireReader reader, int count) throws CportFormatException {
        long[] values = new long[count];
        for (int i = 0; i < count; i++) {
            values[i] = reader.readLong();
        }
        return values;
    }

    private static int requireNonNegative(int value, String what) throws CportFormatException {
        if (value < 0) {
            throw new CportFormatException(what + " must not be negative, found " + value);
        }
        return value;
    }

    // ------------------------------------------------------------------ accessors

    /** Number of cells in this container (4096 for blocks, 64 for biomes). */
    public int entryCount() {
        return entryCount;
    }

    /** Bit width used on the wire (0 for a single-valued container). */
    public int wireBits() {
        return wireBits;
    }

    public boolean isSingleValued() {
        return palette.length <= 1;
    }

    public int paletteSize() {
        return palette.length;
    }

    /** Registry id at a palette index. */
    public int paletteId(int paletteIndex) {
        return palette[paletteIndex];
    }

    /** Defensive copy of the palette (registry ids). */
    public int[] paletteIds() {
        return palette.clone();
    }

    /** Defensive copy of the per-cell palette indices (4096 or 64 entries). */
    public int[] values() {
        return indices.clone();
    }

    /** Palette index stored in a cell (0..entryCount-1). */
    public int indexAt(int cell) {
        return indices[cell];
    }

    /** True when a mutation has made the original packed array unusable. */
    public boolean isDirty() {
        return dirty;
    }

    /** Returns the palette index for a registry id, or -1 when absent. */
    public int indexOfPaletteId(int registryId) {
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == registryId) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Appends a registry id to the palette and returns its new palette index.
     *
     * @throws CportFormatException when the palette cannot grow (section palette is
     *         full for the canonical format)
     */
    public int addPaletteId(int registryId) throws CportFormatException {
        if (palette.length >= maxPaletteEntries) {
            throw new CportFormatException("a section cannot hold more than "
                    + maxPaletteEntries + " distinct palette entries (cannot add registry id "
                    + registryId + ")");
        }
        palette = java.util.Arrays.copyOf(palette, palette.length + 1);
        palette[palette.length - 1] = registryId;
        dirty = true;
        return palette.length - 1;
    }

    /** Stores a palette index in a cell. */
    public void setIndex(int cell, int paletteIndex) {
        if (cell < 0 || cell >= indices.length) {
            throw new IllegalArgumentException("cell out of range: " + cell);
        }
        if (paletteIndex < 0 || paletteIndex >= palette.length) {
            throw new IllegalArgumentException("palette index out of range: " + paletteIndex);
        }
        indices[cell] = paletteIndex;
        dirty = true;
    }

    /** The canonical bit width implied by the current palette size. */
    public int canonicalBits() {
        if (palette.length <= 1) {
            return 0;
        }
        int needed = 32 - Integer.numberOfLeadingZeros(palette.length - 1);
        return Math.max(minBits, needed);
    }

    /**
     * The canonical {@code data} long array, or {@code null} for a single-valued
     * palette (canonical form omits the array entirely).
     *
     * <p>When nothing changed and the wire packing already matches the canonical bit
     * width, the original longs are returned verbatim (the preferred pass-through);
     * otherwise the indices are re-packed.</p>
     */
    public long[] canonicalData() throws CportFormatException {
        if (palette.length <= 1) {
            return null;
        }
        int bits = canonicalBits();
        if (bits > maxCanonicalBits) {
            throw new CportFormatException("palette of " + palette.length
                    + " entries needs " + bits + " bits, which canonical form cannot store");
        }
        if (!dirty && !direct && wireBits == bits) {
            return packed.clone();
        }
        return pack(indices, bits, entryCount);
    }

    /**
     * Packs palette indices into big-endian longs, LSB first, never spanning a long
     * boundary (the Anvil/1.16+ rule).
     */
    public static long[] pack(int[] indices, int bits, int entryCount) {
        int perLong = 64 / bits;
        int longCount = (entryCount + perLong - 1) / perLong;
        long[] longs = new long[longCount];
        long cellMask = (1L << bits) - 1L;
        for (int i = 0; i < entryCount; i++) {
            int value = indices[i];
            if ((value & ~cellMask) != 0) {
                throw new IllegalArgumentException("value " + value + " does not fit in "
                        + bits + " bits");
            }
            longs[i / perLong] |= ((long) value) << ((i % perLong) * bits);
        }
        return longs;
    }
}
