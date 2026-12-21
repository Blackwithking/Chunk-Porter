package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;

/**
 * Core half of the 1.12.2 import pipeline: converts <b>every</b> chunk of a
 * {@link CportContainer} from canonical form into the legacy 1.12 root shape
 * through the supplied <b>target registry</b> encoders before anything is written
 * to disk. Any unresolvable block/item/biome aborts with the codec's batched
 * missing-ids error after all chunks were tried — the caller can never observe a
 * half-converted import. This pure-Java class is shared by the in-game module
 * glue (which then writes the region files) and the offline harness.
 */
public final class LegacyImportPipeline {

    private LegacyImportPipeline() {
    }

    /**
     * Converts all container chunks.
     *
     * @return legacy roots keyed by the container's {@code ChunkEntry} order
     * @throws CportFormatException when any chunk fails to convert (all chunks
     *         are tried first so the error lists every missing id)
     */
    public static List<NbtCompound> convertAll(CportContainer container,
            LegacyNumericCodec.StateEncoder states, LegacyItemCodec.ItemIdEncoder items,
            LegacyNumericCodec.BiomeIdEncoder biomes) throws CportFormatException {
        if (container == null || states == null || items == null) {
            throw new IllegalArgumentException("container and encoders must not be null");
        }
        List<String> failures = new ArrayList<String>();
        List<NbtCompound> converted = new ArrayList<NbtCompound>();
        for (com.chunkporter.core.cport.ChunkEntry entry : container.chunks()) {
            try {
                NbtCompound root = LegacyNumericCodec.fromCanonical(entry.data(),
                        states, items, biomes);
                NbtCompound level = (NbtCompound) root.get("Level");
                level.put("xPos", new NbtInt(entry.x()));
                level.put("zPos", new NbtInt(entry.z()));
                converted.add(root);
            } catch (CportFormatException e) {
                failures.add("chunk " + entry.x() + "," + entry.z() + ": " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new CportFormatException("import failed for " + failures.size()
                    + " chunk(s): " + String.join(" | ", failures));
        }
        return converted;
    }

    /**
     * Groups converted chunks by region file coordinates
     * {@code (chunkX >> 5, chunkZ >> 5)}, preserving chunk order.
     *
     * @return entries keyed {@code "rX,rZ"} with the chunk compounds
     */
    public static Map<String, List<NbtCompound>> groupByRegion(List<NbtCompound> chunks) {
        Map<String, List<NbtCompound>> out = new LinkedHashMap<String, List<NbtCompound>>();
        for (NbtCompound root : chunks) {
            NbtCompound level = (NbtCompound) root.get("Level");
            int x = ((NbtInt) level.get("xPos")).value();
            int z = ((NbtInt) level.get("zPos")).value();
            String key = (x >> 5) + "," + (z >> 5);
            List<NbtCompound> list = out.get(key);
            if (list == null) {
                list = new ArrayList<NbtCompound>();
                out.put(key, list);
            }
            list.add(root);
        }
        return out;
    }
}
