package com.chunkporter.forge.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.anvil.LegacySectionCodec;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.forge.capture.McNbt;
import org.apache.logging.log4j.LogManager;
import net.minecraftforge.versions.mcp.MCPVersion;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.entity.Entity;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ChunkSerializer;
import net.minecraft.world.DimensionType;
import net.minecraft.util.registry.Registry;
import net.minecraft.util.registry.WorldGenRegistries;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.versions.forge.ForgeVersion;
import org.apache.logging.log4j.Logger;

/**
 * Server-side export pipeline for {@code /chunkporter export} (1.14.4): every chunk
 * in the requested range is force-loaded, serialized with
 * {@code ChunkSerializer.write} (block states, per-column biome ids, block entities,
 * embedded entities, scheduled ticks, structures, heightmaps and every other
 * persistent field), and converted to the canonical chunk shape through the core
 * {@link LegacySectionCodec}, then written as a {@code .cport} container.
 *
 * <p><b>1.14.4 drift vs 1.20.1:</b> entities are stored inside the chunk compound
 * ({@code Level.Entities}); there is no entities region to read. Live entities that
 * the chunk save has not seen yet (a vehicle that moved since the last autosave)
 * are merged on top of the chunk's stored list by UUID, mirroring vanilla's own
 * merge semantics.</p>
 *
 * <p>Forced chunks are released in a {@code finally} block, so a failed or
 * successful export leaks neither tickets nor file handles.</p>
 */
public final class ServerExporter {

    private static final Logger LOGGER = LogManager.getLogger();

    private static final String EXPORT_DIR = "chunkporter/exports";

    private ServerExporter() {
    }

    /** Outcome of one export run. */
    public static final class Result {

        private final Path file;
        private final int chunkCount;
        private final int entityCount;
        private final long elapsedMillis;

        Result(Path file, int chunkCount, int entityCount, long elapsedMillis) {
            this.file = file;
            this.chunkCount = chunkCount;
            this.entityCount = entityCount;
            this.elapsedMillis = elapsedMillis;
        }

        public Path file() {
            return file;
        }

        public int chunkCount() {
            return chunkCount;
        }

        public int entityCount() {
            return entityCount;
        }

        public long elapsedMillis() {
            return elapsedMillis;
        }
    }

    /** {@code SourceMC} header value. */
    public static String sourceMC() {
        return MCPVersion.getMCVersion();
    }

    /** {@code SourceLoader} header value, e.g. {@code forge-28.2.28}. */
    public static String sourceLoader() {
        return "forge-" + ForgeVersion.getVersion();
    }

    /** {@code ModFingerprint} header value from the running server's mod list. */
    public static String modFingerprint() {
        List<String> pairs = new ArrayList<String>();
        for (IModInfo info : ModList.get().getMods()) {
            pairs.add(info.getModId() + "@" + info.getVersion());
        }
        return ModFingerprint.of(pairs);
    }

    /** The server's export directory ({@code <save>/chunkporter/exports}). */
    public static Path exportDirectory(ServerWorld level) {
        return level.getServer().getWorldPath(
                net.minecraft.world.storage.FolderName.ROOT).resolve(EXPORT_DIR);
    }

    /**
     * Exports {@code range} from {@code level} into {@code outputFile}.
     *
     * @param header the container header describing the same range
     * @throws CportFormatException if a chunk payload is not convertible
     * @throws IOException on filesystem failures
     */
    public static Result export(ServerWorld level, RangeSpec range, CportHeader header,
                                Path outputFile) throws CportFormatException, IOException {
        long started = System.currentTimeMillis();
        List<ChunkPos> positions = range.enumChunks();

        CportContainer container = new CportContainer(header);
        int entityCount = 0;

        List<net.minecraft.util.math.ChunkPos> forced = new ArrayList<net.minecraft.util.math.ChunkPos>();
        try {
            List<Chunk> chunks = forceLoad(level, positions, forced);
            // Live entities (players excluded by the snapshotter on the client; on
            // the server every non-passenger persistent entity is a candidate).
            Map<Long, LinkedHashMap<String, NbtCompound>> liveByChunk =
                    readLiveEntities(level, range);

            // The numeric biome ids a 1.14 chunk stores map to names through the
            // server's global biome registry (registration order is the save's id
            // order and is stable within one save).
            String[] biomeNames = buildBiomeNameTable();
            for (int i = 0; i < positions.size(); i++) {
                ChunkPos pos = positions.get(i);
                Chunk chunk = chunks.get(i);
                CompoundNBT diskTag = ChunkSerializer.write(level, chunk);
                NbtCompound diskChunk = McNbt.convert(diskTag);
                NbtCompound canonical = LegacySectionCodec.toCanonical(diskChunk,
                        new LegacySectionCodec.BiomeIdResolver() {
                            @Override
                            public String name(int id) {
                                // The server registry is complete by construction:
                                // any id outside the table means a modded biome was
                                // unloaded since the save was written, which the
                                // surrounding CportFormatException handling reports.
                                if (id < 0 || id >= biomeNames.length
                                        || biomeNames[id] == null || biomeNames[id].isEmpty()) {
                                    throw new IllegalArgumentException(
                                            "unknown biome id " + id + " in a server chunk");
                                }
                                return biomeNames[id];
                            }
                        });
                // Merge live entities into the chunk's stored ones by UUID.
                LinkedHashMap<String, NbtCompound> live = liveByChunk.get(Long.valueOf(
                        net.minecraft.util.math.ChunkPos.asLong(pos.chunkX(), pos.chunkZ())));
                int merged = 0;
                if (live != null && !live.isEmpty()) {
                    merged = mergeLiveEntities(canonical, live);
                }
                entityCount += canonical.getList("Entities").size() + merged;
                container.add(new ChunkEntry(pos.chunkX(), pos.chunkZ(), canonical));
            }
        } finally {
            releaseForced(level, forced);
        }

        CportWriter.write(container, outputFile);
        return new Result(outputFile, container.chunkCount(), entityCount,
                System.currentTimeMillis() - started);
    }

    // ----------------------------------------------------------------- pipeline

    /** id → namespaced biome name for every id the registry can produce. */
    private static String[] buildBiomeNameTable() {
        int maxId = -1;
        for (Biome biome : WorldGenRegistries.BIOME) {
            int id = WorldGenRegistries.BIOME.getId(biome);
            if (id > maxId) {
                maxId = id;
            }
        }
        String[] names = new String[maxId + 1];
        for (Biome biome : WorldGenRegistries.BIOME) {
            int id = WorldGenRegistries.BIOME.getId(biome);
            net.minecraft.util.ResourceLocation key = WorldGenRegistries.BIOME.getKey(biome);
            if (id >= 0 && key != null) {
                names[id] = key.toString();
            }
        }
        return names;
    }

    private static List<Chunk> forceLoad(ServerWorld level, List<ChunkPos> positions,
                                         List<net.minecraft.util.math.ChunkPos> forced) {
        List<Chunk> chunks = new ArrayList<Chunk>(positions.size());
        for (ChunkPos pos : positions) {
            long key = net.minecraft.util.math.ChunkPos.asLong(pos.chunkX(), pos.chunkZ());
            boolean alreadyForced = level.getForcedChunks().contains(key);
            if (!alreadyForced && level.setChunkForced(pos.chunkX(), pos.chunkZ(), true)) {
                forced.add(new net.minecraft.util.math.ChunkPos(pos.chunkX(), pos.chunkZ()));
            }
            chunks.add(level.getChunk(pos.chunkX(), pos.chunkZ()));
        }
        return chunks;
    }

    private static void releaseForced(ServerWorld level,
                                      List<net.minecraft.util.math.ChunkPos> forced) {
        for (net.minecraft.util.math.ChunkPos pos : forced) {
            level.setChunkForced(pos.x, pos.z, false);
        }
    }

    /**
     * Every live non-passenger persistent entity in the range, bucketed by chunk
     * column and keyed by UUID (or a fallback key when the tag has none). Vehicles
     * nest their passengers, matching the vanilla chunk-save layout.
     */
    private static Map<Long, LinkedHashMap<String, NbtCompound>> readLiveEntities(
            ServerWorld level, RangeSpec range) {
        Map<Long, LinkedHashMap<String, NbtCompound>> byChunk =
                new LinkedHashMap<Long, LinkedHashMap<String, NbtCompound>>();
        for (Entity entity : level.getEntities().collect(java.util.stream.Collectors.toList())) {
            net.minecraft.util.math.ChunkPos chunkPos =
                    new net.minecraft.util.math.ChunkPos(entity.xChunk, entity.zChunk);
            if (!range.contains(new ChunkPos(chunkPos.x, chunkPos.z))) {
                continue;
            }
            if (entity.isPassenger()) {
                continue; // passengers are nested inside their vehicle's save tag
            }
            CompoundNBT tag = new CompoundNBT();
            try {
                // Vanilla's chunk save stores every root entity and nests
                // passengers; save() returns false for non-persistent entities.
                if (!entity.save(tag)) {
                    continue;
                }
            } catch (RuntimeException e) {
                LOGGER.error("Chunk Porter: entity {} threw while being saved for export;"
                        + " it is taken from the chunk save instead", entity, e);
                continue;
            }
            NbtCompound converted = McNbt.convert(tag);
            String uuid = uuidKey(converted);
            LinkedHashMap<String, NbtCompound> bucket = bucket(byChunk, chunkPos);
            bucket.put(uuid != null ? uuid : "live:" + entity.getUUID(), converted);
        }
        return byChunk;
    }

    /**
     * Appends live entities that the stored chunk does not have yet. The canonical
     * {@code Entities} list comes from the chunk's own save (via
     * {@link LegacySectionCodec}); a live entity whose UUID is already stored
     * (the vehicle's authoritative position was saved) is skipped.
     *
     * @return the number of appended entities
     */
    private static int mergeLiveEntities(NbtCompound canonical,
                                         LinkedHashMap<String, NbtCompound> live) {
        NbtList stored = canonical.getList("Entities");
        int appended = 0;
        for (NbtTag tag : live.values()) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            NbtCompound entity = (NbtCompound) tag;
            NbtTag uuid = entity.get("UUID");
            boolean exists = false;
            for (NbtTag storedTag : stored) {
                if (storedTag instanceof NbtCompound
                        && uuid.equals(((NbtCompound) storedTag).get("UUID"))) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                stored.add(entity);
                appended++;
            }
        }
        canonical.put("Entities", stored);
        return appended;
    }

    private static LinkedHashMap<String, NbtCompound> bucket(
            Map<Long, LinkedHashMap<String, NbtCompound>> byChunk,
            net.minecraft.util.math.ChunkPos pos) {
        long key = net.minecraft.util.math.ChunkPos.asLong(pos.x, pos.z);
        LinkedHashMap<String, NbtCompound> bucket = byChunk.get(Long.valueOf(key));
        if (bucket == null) {
            bucket = new LinkedHashMap<String, NbtCompound>();
            byChunk.put(Long.valueOf(key), bucket);
        }
        return bucket;
    }

    /**
     * A stable merge key from the entity UUID, or {@code null} when the tag has none.
     * Vanilla writes UUID as a TAG_Int_Array; anything else is left unmerged.
     */
    private static String uuidKey(NbtCompound entity) {
        NbtTag uuid = entity.get("UUID");
        if (!(uuid instanceof com.chunkporter.core.nbt.NbtIntArray)) {
            return null;
        }
        int[] value = ((com.chunkporter.core.nbt.NbtIntArray) uuid).value();
        StringBuilder key = new StringBuilder(value.length * 9);
        for (int part : value) {
            key.append(part).append(':');
        }
        return key.toString();
    }
}
