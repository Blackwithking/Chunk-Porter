package com.chunkporter.core.legacyid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;

/**
 * Core half of the legacy import pipeline (1.12.2 and 1.7.10 eras): converts
 * <b>every</b> chunk of a {@link CportContainer} from canonical form into the
 * legacy root shape through the supplied <b>target registry</b> encoders before
 * anything is written to disk. Any unresolvable block/item/biome aborts with the
 * codec's batched missing-ids error after all chunks were tried — the caller can
 * never observe a half-converted import. This pure-Java class is shared by the
 * in-game module glue (which then writes the region files) and the offline
 * harness.
 */
public final class LegacyImportPipeline {

    private LegacyImportPipeline() {
    }

    /** Converts one canonical chunk into an era legacy root. */
    public interface RootConverter {
        NbtCompound convert(ChunkEntry entry) throws CportFormatException;
    }

    /**
     * Converts all container chunks with an era-specific converter.
     *
     * @return legacy roots keyed by the container's {@code ChunkEntry} order
     * @throws CportFormatException when any chunk fails to convert (all chunks
     *         are tried first so the error lists every missing id)
     */
    public static List<NbtCompound> convertAll(CportContainer container,
            RootConverter converter) throws CportFormatException {
        if (container == null || converter == null) {
            throw new IllegalArgumentException("container and converter must not be null");
        }
        List<String> failures = new ArrayList<String>();
        List<NbtCompound> converted = new ArrayList<NbtCompound>();
        for (ChunkEntry entry : container.chunks()) {
            try {
                NbtCompound root = converter.convert(entry);
                NbtCompound level = root.getCompound("Level");
                if (level == null) {
                    throw new CportFormatException("converted chunk root has no 'Level' compound");
                }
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
     * 1.12.2 flow: converts every chunk through
     * {@link LegacyNumericCodec#fromCanonical}.
     */
    public static List<NbtCompound> convertAll(CportContainer container,
            LegacyNumericCodec.StateEncoder states, LegacyItemCodec.ItemIdEncoder items,
            LegacyNumericCodec.BiomeIdEncoder biomes) throws CportFormatException {
        return convertAll(container, rootConverter(states, items, biomes));
    }

    /** 1.12.2 converter (exposed for tests and callers that iterate per chunk). */
    public static RootConverter rootConverter(LegacyNumericCodec.StateEncoder states,
            LegacyItemCodec.ItemIdEncoder items, LegacyNumericCodec.BiomeIdEncoder biomes) {
        return new RootConverter() {
            public NbtCompound convert(ChunkEntry entry) throws CportFormatException {
                return LegacyNumericCodec.fromCanonical(entry.data(), states, items, biomes);
            }
        };
    }

    /**
     * 1.7.10 flow: converts every chunk through
     * {@link Legacy7SectionCodec#fromCanonical}.
     */
    public static List<NbtCompound> convertAllLegacy7(CportContainer container,
            Legacy7SectionCodec.StateEncoder states, LegacyItemCodec.ItemIdEncoder items,
            LegacyNumericCodec.BiomeIdEncoder biomes) throws CportFormatException {
        return convertAll(container, legacy7RootConverter(states, items, biomes));
    }

    /** 1.7.10 converter (exposed for tests and callers that iterate per chunk). */
    public static RootConverter legacy7RootConverter(Legacy7SectionCodec.StateEncoder states,
            LegacyItemCodec.ItemIdEncoder items, LegacyNumericCodec.BiomeIdEncoder biomes) {
        return new RootConverter() {
            public NbtCompound convert(ChunkEntry entry) throws CportFormatException {
                return Legacy7SectionCodec.fromCanonical(entry.data(), states, items, biomes);
            }
        };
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
