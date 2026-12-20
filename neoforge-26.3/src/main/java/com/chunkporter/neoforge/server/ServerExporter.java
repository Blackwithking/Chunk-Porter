package com.chunkporter.neoforge.server;

import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueOutput;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.chunkporter.core.anvil.AnvilChunkConverter;
import com.chunkporter.core.anvil.AnvilRegionReader;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.neoforge.capture.McNbt;
import com.mojang.logging.LogUtils;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforge.common.NeoForgeVersion;
import org.slf4j.Logger;

/**
 * Server-side export pipeline for {@code /chunkporter export}: every chunk in the
 * requested range is force-loaded, serialized with {@code ChunkSerializer.write}
 * (block states, biomes, block entities, scheduled ticks, structures, heightmaps and
 * every other persistent field), its entities are gathered from the dimension's
 * {@code entities/} region plus any still-live entities, and the result is written as
 * a {@code .cport} container.
 *
 * <p>Entities live in a separate region in 1.20.1, so the chunk compound never carries
 * them. The region read is the authoritative base (it also covers chunks whose entity
 * section has not been processed yet); live entities merged on top capture a vehicle
 * that moved since the last autosave. Both sides persist only root entities and nest
 * passengers, matching vanilla {@code EntityStorage.storeEntities}, and are merged by
 * UUID.</p>
 *
 * <p>Forced chunks are released in a {@code finally} block and region handles are
 * closed by try-with-resources, so a failed or successful export leaks neither
 * tickets nor file handles.</p>
 */
public final class ServerExporter {

    private static final Logger LOGGER = LogUtils.getLogger();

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
        return SharedConstants.getCurrentVersion().name();
    }

    /** {@code SourceLoader} header value, e.g. {@code forge-47.3.0}. */
    public static String sourceLoader() {
        return "neoforge-" + NeoForgeVersion.getVersion();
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
    public static Path exportDirectory(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(EXPORT_DIR);
    }

    /**
     * Exports {@code range} from {@code level} into {@code outputFile}.
     *
     * @param header the container header describing the same range
     * @throws CportFormatException if a chunk or entity payload is not convertible
     * @throws IOException on filesystem failures
     */
    public static Result export(ServerLevel level, RangeSpec range, CportHeader header,
                                Path outputFile) throws CportFormatException, IOException {
        long started = System.currentTimeMillis();
        List<ChunkPos> positions = range.enumChunks();

        CportContainer container = new CportContainer(header);
        int entityCount = 0;

        Path entitiesFolder = DimensionType
                .getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve("entities");

        List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<net.minecraft.world.level.ChunkPos>();
        try (AnvilRegionReader entityReader = new AnvilRegionReader(entitiesFolder)) {
            Map<Long, LinkedHashMap<String, NbtCompound>> entitiesByChunk =
                    readRegionEntities(entityReader, positions);
            List<LevelChunk> chunks = forceLoad(level, positions, forced);
            mergeLiveEntities(level, range, entitiesByChunk);

            for (int i = 0; i < positions.size(); i++) {
                ChunkPos pos = positions.get(i);
                LevelChunk chunk = chunks.get(i);
                NbtCompound diskChunk = McNbt.convert(SerializableChunkData.copyOf(level, chunk).write());
                List<NbtCompound> entities = entitiesFor(entitiesByChunk, pos);
                entityCount += entities.size();
                container.add(new ChunkEntry(pos.chunkX(), pos.chunkZ(),
                        AnvilChunkConverter.toCanonical(diskChunk, entities)));
            }
        } finally {
            releaseForced(level, forced);
        }

        CportWriter.write(container, outputFile);
        return new Result(outputFile, container.chunkCount(), entityCount,
                System.currentTimeMillis() - started);
    }

    // ----------------------------------------------------------------- pipeline

    private static Map<Long, LinkedHashMap<String, NbtCompound>> readRegionEntities(
            AnvilRegionReader reader, List<ChunkPos> positions) throws IOException, CportFormatException {
        Map<Long, LinkedHashMap<String, NbtCompound>> byChunk =
                new LinkedHashMap<Long, LinkedHashMap<String, NbtCompound>>();
        for (ChunkPos pos : positions) {
            NbtCompound root = reader.readChunk(pos.chunkX(), pos.chunkZ());
            if (root == null) {
                continue;
            }
            NbtList entities = root.getList(AnvilChunkConverter.ENTITIES);
            if (entities == null) {
                continue;
            }
            LinkedHashMap<String, NbtCompound> bucket = bucket(byChunk, pos);
            for (int i = 0; i < entities.size(); i++) {
                NbtTag tag = entities.get(i);
                if (!(tag instanceof NbtCompound)) {
                    continue;
                }
                NbtCompound entity = (NbtCompound) tag;
                String uuid = uuidKey(entity);
                bucket.put(uuid != null ? uuid : "region:" + pos + ":" + i, entity);
            }
        }
        return byChunk;
    }

    private static List<LevelChunk> forceLoad(ServerLevel level, List<ChunkPos> positions,
                                              List<net.minecraft.world.level.ChunkPos> forced) {
        List<LevelChunk> chunks = new ArrayList<LevelChunk>(positions.size());
        for (ChunkPos pos : positions) {
            long key = net.minecraft.world.level.ChunkPos.pack(pos.chunkX(), pos.chunkZ());
            boolean alreadyForced = level.getForceLoadedChunks().contains(key);
            if (!alreadyForced && level.setChunkForced(pos.chunkX(), pos.chunkZ(), true)) {
                forced.add(new net.minecraft.world.level.ChunkPos(pos.chunkX(), pos.chunkZ()));
            }
            chunks.add(level.getChunk(pos.chunkX(), pos.chunkZ()));
        }
        return chunks;
    }

    private static void releaseForced(ServerLevel level,
                                      List<net.minecraft.world.level.ChunkPos> forced) {
        for (net.minecraft.world.level.ChunkPos pos : forced) {
            level.setChunkForced(pos.x(), pos.z(), false);
        }
    }

    private static void mergeLiveEntities(ServerLevel level, RangeSpec range,
                                          Map<Long, LinkedHashMap<String, NbtCompound>> byChunk) {
        for (Entity entity : level.getAllEntities()) {
            net.minecraft.world.level.ChunkPos chunkPos = entity.chunkPosition();
            if (!range.contains(new ChunkPos(chunkPos.x(), chunkPos.z()))) {
                continue;
            }
            CompoundTag tag;
            try {
                // Vanilla EntityStorage saves every root entity and nests passengers;
                // save(ValueOutput) returns false for passengers and non-persistent entities.
                TagValueOutput output = TagValueOutput.createWithContext(
                        ProblemReporter.DISCARDING, level.registryAccess());
                if (!entity.save(output)) {
                    continue;
                }
                tag = output.buildResult();
            } catch (RuntimeException e) {
                LOGGER.error("Chunk Porter: entity {} threw while being saved for export;"
                        + " it is taken from the entity region instead", entity, e);
                continue;
            }
            NbtCompound converted = McNbt.convert(tag);
            String uuid = uuidKey(converted);
            ChunkPos pos = new ChunkPos(chunkPos.x(), chunkPos.z());
            LinkedHashMap<String, NbtCompound> bucket = bucket(byChunk, pos);
            bucket.put(uuid != null ? uuid : "live:" + entity.getUUID(), converted);
        }
    }

    private static LinkedHashMap<String, NbtCompound> bucket(
            Map<Long, LinkedHashMap<String, NbtCompound>> byChunk, ChunkPos pos) {
        long key = net.minecraft.world.level.ChunkPos.pack(pos.chunkX(), pos.chunkZ());
        LinkedHashMap<String, NbtCompound> bucket = byChunk.get(key);
        if (bucket == null) {
            bucket = new LinkedHashMap<String, NbtCompound>();
            byChunk.put(key, bucket);
        }
        return bucket;
    }

    private static List<NbtCompound> entitiesFor(
            Map<Long, LinkedHashMap<String, NbtCompound>> byChunk, ChunkPos pos) {
        long key = net.minecraft.world.level.ChunkPos.pack(pos.chunkX(), pos.chunkZ());
        LinkedHashMap<String, NbtCompound> bucket = byChunk.get(key);
        if (bucket == null || bucket.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return new ArrayList<NbtCompound>(bucket.values());
    }

    /**
     * A stable merge key from the entity UUID, or {@code null} when the tag has none.
     * Vanilla writes UUID as a TAG_Int_Array; anything else is left unmerged.
     */
    private static String uuidKey(NbtCompound entity) {
        NbtTag uuid = entity.get("UUID");
        if (!(uuid instanceof NbtIntArray)) {
            return null;
        }
        int[] value = ((NbtIntArray) uuid).value();
        StringBuilder key = new StringBuilder(value.length * 9);
        for (int part : value) {
            key.append(part).append(':');
        }
        return key.toString();
    }
}
