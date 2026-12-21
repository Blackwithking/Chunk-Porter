package com.chunkporter.legacy7.export;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.legacyid.Legacy7SectionCodec;
import com.chunkporter.core.legacyid.LegacyCaptureReplay;
import com.chunkporter.core.nbt.NbtCompound;

import com.chunkporter.legacy7.RegistrySnapshotAdapter;
import com.chunkporter.legacy7.capture.LegacyCaptureStore;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;

/**
 * Export pipeline for 1.7.10: replays the capture log, converts each chunk through
 * {@link Legacy7SectionCodec#toCanonical} (live registry snapshot) and writes the
 * {@code .cport} container. Missing states/items surface as the codec's batched
 * missing-ids error — nothing partial is ever written.
 */
public final class LegacyExportManager {

    private LegacyExportManager() {
    }

    /** Export summary shown to the player and written into {@code qa/T36/}. */
    public static final class Result {
        public final int chunks;
        public final Path file;
        public final long bytes;

        Result(int chunks, Path file, long bytes) {
            this.chunks = chunks;
            this.file = file;
            this.bytes = bytes;
        }
    }

    /**
     * Exports the captured chunks covered by {@code range} to {@code outFile}.
     * The container header mirrors the spec's range mode (radius/rect) and keeps
     * original coordinates (the source world IS the coordinate space).
     *
     * @param sourceName the captured source label (server address or save name)
     * @throws CportFormatException when captured chunks cannot be converted (e.g.
     *         deltas before a baseline, unresolvable ids) or the header is invalid
     */
    public static Result export(com.chunkporter.core.geometry.RangeSpec range, Path outFile,
            String sourceName, LocalDateTime capturedAt)
            throws CportFormatException, java.io.IOException {
        CportHeader header = headerOf(range, ModFingerprint.of(modList()));
        CportContainer container = new CportContainer(header);
        int exported = 0;
        for (com.chunkporter.core.geometry.ChunkPos pos : range.enumChunks()) {
            String key = pos.chunkX() + "," + pos.chunkZ();
            List<NbtCompound> records = LegacyCaptureStore.records(key);
            if (records.isEmpty()) {
                continue;
            }
            NbtCompound root = LegacyCaptureReplay.replay(records);
            NbtCompound canonical = Legacy7SectionCodec.toCanonical(root,
                    RegistrySnapshotAdapter.exportStateResolver(),
                    RegistrySnapshotAdapter.exportItemResolver(),
                    RegistrySnapshotAdapter.exportBiomeResolver());
            container.add(new ChunkEntry(pos.chunkX(), pos.chunkZ(), canonical));
            exported++;
        }
        if (exported == 0) {
            throw new CportFormatException("no captured chunks inside the export range");
        }
        CportWriter.write(container, outFile);
        return new Result(exported, outFile, java.nio.file.Files.size(outFile));
    }

    /** Builds the matching radius/rect header for the spec. */
    private static CportHeader headerOf(com.chunkporter.core.geometry.RangeSpec range,
            String fingerprint) throws CportFormatException {
        if (range instanceof com.chunkporter.core.geometry.RadiusSpec) {
            com.chunkporter.core.geometry.RadiusSpec radiusSpec =
                    (com.chunkporter.core.geometry.RadiusSpec) range;
            return CportHeader.radius("1.7.10", "forge", fingerprint,
                    LegacyCaptureStore.dimension(), radiusSpec.centerChunkX(),
                    radiusSpec.centerChunkZ(), radiusSpec.r(), "original");
        }
        com.chunkporter.core.geometry.RectSpec rectSpec =
                (com.chunkporter.core.geometry.RectSpec) range;
        return CportHeader.rect("1.7.10", "forge", fingerprint,
                LegacyCaptureStore.dimension(), rectSpec.minChunkX(), rectSpec.minChunkZ(),
                rectSpec.maxChunkX(), rectSpec.maxChunkZ(), "original");
    }

    /** Sorted {@code modid@version} fingerprint input, same rule as 1.20.1. */
    private static List<String> modList() {
        List<String> mods = new ArrayList<String>();
        for (ModContainer mod : Loader.instance().getActiveModList()) {
            mods.add(mod.getModId() + "@" + mod.getVersion());
        }
        java.util.Collections.sort(mods);
        return mods;
    }
}
