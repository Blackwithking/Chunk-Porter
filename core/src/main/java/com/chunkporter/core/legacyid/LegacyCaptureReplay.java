package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;

/**
 * Replays the ordered capture log of one chunk (1.12.2 chunk packets + tile-entity
 * packets) into a single legacy chunk root. The record list comes from the capture
 * store (in-game hook or fixture tool) and each record is
 * {@code {Kind: int, Seq: int, X: int, Z: int, [Y: int,] Data: compound}}:
 * <ul>
 *   <li>{@link #KIND_BASELINE} — {@code Data} is the legacy root of a full chunk
 *       packet ({@code DataVersion, Level:{xPos, zPos, Sections, Biomes?,
 *       TileEntities}});</li>
 *   <li>{@link #KIND_CHUNK_DELTA} — {@code Data} is the legacy root of a later chunk
 *       packet (full renewal or partial bitmask); sections with matching Y replace
 *       the stored ones, a new biome array / tile entity list replaces the stored
 *       one;</li>
 *   <li>{@link #KIND_TILE_ENTITY} — a single {@code SPacketUpdateTileEntity};
 *       {@code Data} is the block entity compound, merged by absolute position.</li>
 * </ul>
 *
 * <p>Records are applied in strictly increasing {@code Seq} order (violations are
 * rejected). A delta or tile entity that arrives with no stored baseline is an
 * error — half-captured chunks are never exported. The replay never mutates its
 * input records; the returned root shares section compounds with the latest
 * record that contributed them.</p>
 */
public final class LegacyCaptureReplay {

    /** Full chunk packet (baseline or renewed full chunk). */
    public static final int KIND_BASELINE = 0;
    /** Later chunk packet: full renewal or partial (section bitmask) update. */
    public static final int KIND_CHUNK_DELTA = 1;
    /** {@code SPacketUpdateTileEntity} record. */
    public static final int KIND_TILE_ENTITY = 2;

    private LegacyCaptureReplay() {
    }

    /**
     * Replays the records of one chunk into the final legacy root.
     *
     * @param records records of the chunk (any order; sorted by {@code Seq} here)
     * @throws CportFormatException on sequence violations, kinds outside the
     *         contract, or deltas before the first baseline
     */
    public static NbtCompound replay(List<NbtCompound> records) throws CportFormatException {
        if (records == null || records.isEmpty()) {
            throw new IllegalArgumentException("records must not be empty");
        }
        List<NbtCompound> sorted = new ArrayList<NbtCompound>(records);
        Collections.sort(sorted, new Comparator<NbtCompound>() {
            public int compare(NbtCompound a, NbtCompound b) {
                return intOf(a, "Seq", -1) - intOf(b, "Seq", -1);
            }
        });
        for (int i = 1; i < sorted.size(); i++) {
            if (seq(sorted.get(i)) == seq(sorted.get(i - 1))) {
                throw new CportFormatException("duplicate capture sequence " + seq(sorted.get(i)));
            }
        }
        NbtCompound current = null;
        for (NbtCompound record : sorted) {
            int kind = intOf(record, "Kind", -1);
            if (kind == KIND_BASELINE) {
                current = rootOf(record);
            } else if (kind == KIND_CHUNK_DELTA) {
                if (current == null) {
                    throw new CportFormatException("chunk " + posLabel(record)
                            + ": chunk delta at seq " + seq(record)
                            + " arrived before any full chunk baseline");
                }
                LegacyWireCodec.mergeDelta(current, rootOf(record));
            } else if (kind == KIND_TILE_ENTITY) {
                if (current == null) {
                    throw new CportFormatException("chunk " + posLabel(record)
                            + ": tile entity at seq " + seq(record)
                            + " arrived before any full chunk baseline");
                }
                NbtCompound data = record.getCompound("Data");
                if (data == null || data.size() == 0) {
                    throw new CportFormatException("chunk " + posLabel(record)
                            + ": tile entity record at seq " + seq(record)
                            + " has no block entity payload");
                }
                LegacyWireCodec.mergeTileEntity(current, intOf(record, "X", 0),
                        intOf(record, "Y", 0), intOf(record, "Z", 0), data);
            } else {
                throw new CportFormatException("chunk " + posLabel(record)
                        + ": unknown capture record kind " + kind);
            }
        }
        return current;
    }

    /**
     * Convenience: replays a whole capture log grouped per chunk, keyed
     * {@code "<x>,<z>"}.
     *
     * @return legacy roots keyed by {@code "<x>,<z>"}
     */
    public static Map<String, NbtCompound> replayAll(
            Map<String, List<NbtCompound>> perChunk) throws CportFormatException {
        Map<String, NbtCompound> out = new LinkedHashMap<String, NbtCompound>();
        for (Map.Entry<String, List<NbtCompound>> entry : perChunk.entrySet()) {
            out.put(entry.getKey(), replay(entry.getValue()));
        }
        return out;
    }

    private static NbtCompound rootOf(NbtCompound record) throws CportFormatException {
        NbtCompound data = record.getCompound("Data");
        if (data == null || data.size() == 0) {
            throw new CportFormatException("chunk " + posLabel(record)
                    + ": capture record at seq " + seq(record)
                    + " has no payload");
        }
        return data;
    }

    private static int seq(NbtCompound record) throws CportFormatException {
        int value = intOf(record, "Seq", -1);
        if (value < 0) {
            throw new CportFormatException("capture record for chunk " + posLabel(record)
                    + " is missing a non-negative 'Seq'");
        }
        return value;
    }

    private static int intOf(NbtCompound compound, String key, int fallback) {
        com.chunkporter.core.nbt.NbtTag tag = compound.get(key);
        return tag instanceof com.chunkporter.core.nbt.NbtInt
                ? ((com.chunkporter.core.nbt.NbtInt) tag).value() : fallback;
    }

    private static String posLabel(NbtCompound record) {
        return intOf(record, "X", 0) + "," + intOf(record, "Z", 0);
    }
}
