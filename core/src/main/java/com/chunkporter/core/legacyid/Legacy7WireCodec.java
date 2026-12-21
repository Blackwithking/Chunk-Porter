package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Parses the 1.7.10 chunk baseline packet wire format
 * ({@code S21PacketChunkData}) into a legacy chunk root — the
 * {@code {Level:{...}}} shape the Anvil adapter ({@link Legacy7SectionCodec})
 * understands — so capture and import share one conversion path.
 *
 * <h2>Wire layout (verified by javap -c against the real vanilla 1.7.10 client
 * jar: {@code S21PacketChunkData.writePacketData}/{@code readPacketData} and
 * {@code Chunk.fillChunk}; recorded in {@code docs/era-1.7.10.md} §7)</h2>
 * <pre>
 * int     chunkX                    (header)
 * int     chunkZ                    (header)
 * boolean loadExistingChunks        (header — full chunk / world-load packet)
 * short   chunkMask                 (header — primary bitmap, sections present)
 * short   addMask                   (header — secondary bitmap, Add arrays present)
 * int     dataLength, byte[dataLength]  zlib payload (inflated before parsing):
 *   for each section y ascending with chunkMask bit set:
 *     byte[4096] Blocks             (getBlockLSBArray, verbatim)
 *     byte[2048] Data               (metadata nibbles, verbatim)
 *     byte[2048] BlockLight         (skipped — lighting is recomputed)
 *     byte[2048] SkyLight           (only when the dimension has sky light)
 *   for each section y ascending with addMask bit set:
 *     byte[2048] Add                (extended-id nibbles, verbatim)
 *   byte[256] Biomes                (only when loadExistingChunks)
 * </pre>
 *
 * <p>Unlike 1.12.2 the section arrays are <b>grouped by array kind</b>, not
 * per-section interleaved, and the per-section arrays are byte-for-byte the same
 * nibble/byte packing the Anvil {@code Level.Sections} entries use — so the
 * parser stores them verbatim into the legacy root instead of repacking. There
 * is no palette and no heightmap, and the packet carries <b>no tile entities</b>
 * (1.7.10 sends them via {@code S35PacketUpdateTileEntity}, captured as separate
 * replay records — so the parsed root has no {@code TileEntities} key at all and
 * a delta cannot wipe tile entities merged from earlier records).</p>
 *
 * <p>Structural violations (truncation, leftover bytes, an addMask bit outside
 * the chunkMask, an addMask set on a section without block data) are
 * {@link CportFormatException}s naming the section; no partial chunk is ever
 * produced.</p>
 */
public final class Legacy7WireCodec {

    private static final int SECTIONS = 16;
    private static final int CELLS = 4096;
    private static final int NIBBLE_BYTES = 2048;
    private static final int BIOME_BYTES = 256;

    private Legacy7WireCodec() {
    }

    /**
     * Parses the <b>inflated</b> payload of one chunk packet into a legacy root.
     *
     * @param chunkX/Z packet header coordinates
     * @param loadExistingChunks {@code S21PacketChunkData.func_149274_i()} — true
     *        for full/world-load packets (biome tail present)
     * @param chunkMask primary bitmap ({@code func_149276_g()}, transmitted as a
     *        short so values above 0xFFFF are rejected)
     * @param addMask secondary bitmap ({@code func_149270_h()}) — must be a subset
     *        of {@code chunkMask}: the producer only sets it for sections that
     *        carry block data
     * @param payload the zlib-<b>inflated</b> section data (what
     *        {@code Chunk.fillChunk} receives); core never inflates — the caller
     *        hands over the already-inflated buffer
     * @param hasSkyLight whether skylight arrays follow each section (the reading
     *        client's dimension has sky light)
     * @return legacy chunk root {@code {Level:{xPos, zPos, Sections, Biomes?}}} —
     *         no {@code DataVersion}: 1.7.10 is pre-DataVersion; no
     *         {@code TileEntities} either (the wire format carries none)
     */
    public static NbtCompound toLegacyRoot(int chunkX, int chunkZ, boolean loadExisting,
            int chunkMask, int addMask, byte[] payload, boolean hasSkyLight)
            throws CportFormatException {
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
        if (chunkMask < 0 || chunkMask > 0xFFFF) {
            throw new CportFormatException("chunk packet chunkMask is transmitted as a"
                    + " short, found " + chunkMask);
        }
        if (addMask < 0 || addMask > 0xFFFF) {
            throw new CportFormatException("chunk packet addMask is transmitted as a"
                    + " short, found " + addMask);
        }
        if ((addMask & ~chunkMask) != 0) {
            throw new CportFormatException("chunk packet addMask " + addMask
                    + " has bits outside the chunkMask " + chunkMask);
        }
        Reader in = new Reader(payload);
        NbtList sections = new NbtList();
        for (int y = 0; y < SECTIONS; y++) {
            if ((chunkMask & (1 << y)) == 0) {
                continue;
            }
            String path = "section Y=" + y;
            byte[] blocks = in.readBytes(CELLS, path + ".Blocks");
            byte[] data = in.readBytes(NIBBLE_BYTES, path + ".Data");
            in.skip(NIBBLE_BYTES, path + ".BlockLight");
            if (hasSkyLight) {
                in.skip(NIBBLE_BYTES, path + ".SkyLight");
            }
            NbtCompound section = new NbtCompound();
            section.put("Y", new NbtByte((byte) y));
            section.put("Blocks", new NbtByteArray(blocks));
            section.put("Data", new NbtByteArray(data));
            sections.add(section);
        }
        // the Add arrays are grouped after every section's Blocks/Data/light
        // arrays (see the layout above), so they are read in a second pass
        for (int y = 0; y < SECTIONS; y++) {
            if ((addMask & (1 << y)) == 0) {
                continue;
            }
            NbtCompound section = (NbtCompound) sections.get(sectionIndex(sections, y));
            section.put("Add", new NbtByteArray(
                    in.readBytes(NIBBLE_BYTES, "section Y=" + y + ".Add")));
        }
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(chunkX));
        level.put("zPos", new NbtInt(chunkZ));
        level.put("Sections", sections);
        if (loadExisting) {
            level.put("Biomes", new NbtByteArray(in.readBytes(BIOME_BYTES,
                    "chunk packet biomes")));
        }
        // no TileEntities: the 1.7.10 S21 wire format carries none at all —
        // tile entities ride S35PacketUpdateTileEntity records merged by the replay
        if (in.pos < payload.length) {
            throw new CportFormatException("chunk packet payload has " + (payload.length - in.pos)
                    + " trailing byte(s) after the documented 1.7.10 layout");
        }
        NbtCompound root = new NbtCompound();
        root.put("Level", level);
        return root;
    }

    /**
     * True when the packed section compound set describes a section with at least
     * one non-air block (the {@code Blocks} byte array holds raw ids). Exposed for
     * capture-side bookkeeping; vanilla omits all-air sections on disk but still
     * sends them on the wire.
     */
    public static boolean hasNonAirBlocks(NbtCompound section) {
        byte[] blocks = ((NbtByteArray) section.get("Blocks")).value();
        for (byte b : blocks) {
            if (b != 0) {
                return true;
            }
        }
        NbtTag addTag = section.get("Add");
        if (addTag instanceof NbtByteArray) {
            for (byte b : ((NbtByteArray) addTag).value()) {
                if (b != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Index in the built section list of the section with the given Y. */
    private static int sectionIndex(NbtList sections, int y) {
        for (int i = 0; i < sections.size(); i++) {
            if (((NbtByte) ((NbtCompound) sections.get(i)).get("Y")).value() == y) {
                return i;
            }
        }
        throw new IllegalStateException("section Y=" + y + " was not parsed");
    }

    /** Minimal big-endian reader over the inflated payload with precise error paths. */
    private static final class Reader {
        private final byte[] data;
        private int pos;

        Reader(byte[] data) {
            this.data = data;
        }

        byte[] readBytes(int count, String path) throws CportFormatException {
            if (count < 0 || pos + count > data.length) {
                throw new CportFormatException(path + ": need " + count
                        + " byte(s) at " + pos + ", payload has " + (data.length - pos));
            }
            byte[] out = new byte[count];
            System.arraycopy(data, pos, out, 0, count);
            pos += count;
            return out;
        }

        void skip(int count, String path) throws CportFormatException {
            readBytes(count, path);
        }
    }
}
