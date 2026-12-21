package com.chunkporter.legacy7.imports;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.anvil.AnvilRegionWriter;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.legacyid.LegacyImportPipeline;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;

import com.chunkporter.legacy7.RegistrySnapshotAdapter;

/**
 * Import write-back for 1.7.10: reads a {@code .cport} file, converts every chunk
 * from canonical form through the <b>target instance</b> registry encoders
 * ({@code RegistrySnapshotAdapter}), and only after all chunks converted cleanly
 * writes them into the region files. Any unresolvable id aborts the import with
 * one batched error before a single region byte is touched — a corrupt or partial
 * chunk is never written (same contract as the T33/T34 adapter evidence).
 *
 * <p>The region layout is identical to every Anvil era, so the actual write goes
 * through the shared core {@link AnvilRegionWriter}.</p>
 */
public final class LegacyImportManager {

    private LegacyImportManager() {
    }

    /** Import summary (chat feedback + {@code qa/T36/} evidence). */
    public static final class Result {
        public final int chunks;
        public final Path worldDir;

        Result(int chunks, Path worldDir) {
            this.chunks = chunks;
            this.worldDir = worldDir;
        }
    }

    /**
     * Imports the container into the world directory (its {@code region/}
     * subfolder). The canonical chunks keep their original coordinates
     * ({@code CoordMode original}); the written {@code Level.xPos}/{@code zPos} are
     * forced to match the container's chunk entries.
     */
    public static Result importCport(Path cportFile, Path worldDir)
            throws CportFormatException, IOException {
        com.chunkporter.core.cport.CportContainer container = CportReader.read(cportFile);

        // pass 1 (core): convert everything — collects all missing ids into one
        // error before any region byte is touched
        List<NbtCompound> converted = LegacyImportPipeline.convertAllLegacy7(container,
                RegistrySnapshotAdapter.importStateEncoder(),
                new com.chunkporter.core.legacyid.LegacyItemCodec.ItemIdEncoder() {
                    public Integer id(String itemName) {
                        return RegistrySnapshotAdapter.importItemEncoder().id(itemName);
                    }
                },
                new com.chunkporter.core.legacyid.LegacyNumericCodec.BiomeIdEncoder() {
                    public Integer id(String biomeName) {
                        return RegistrySnapshotAdapter.importBiomeEncoder().id(biomeName);
                    }
                });

        // pass 2: write region files, grouped per region file
        Path regionDir = worldDir.resolve("region");
        Files.createDirectories(regionDir);
        for (Map.Entry<String, List<NbtCompound>> region : LegacyImportPipeline
                .groupByRegion(converted).entrySet()) {
            String[] coords = region.getKey().split(",");
            int regionX = Integer.parseInt(coords[0]);
            int regionZ = Integer.parseInt(coords[1]);
            Map<Integer, NbtCompound> batch = new LinkedHashMap<Integer, NbtCompound>();
            for (NbtCompound root : region.getValue()) {
                NbtCompound level = root.getCompound("Level");
                int chunkX = ((NbtInt) level.get("xPos")).value();
                int chunkZ = ((NbtInt) level.get("zPos")).value();
                batch.put(Integer.valueOf(AnvilRegionWriter.localIndex(chunkX, chunkZ)), root);
            }
            AnvilRegionWriter.writeChunks(regionDir, regionX, regionZ, batch,
                    new LinkedHashMap<Integer, Long>());
        }
        return new Result(converted.size(), worldDir);
    }
}
