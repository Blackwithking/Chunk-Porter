package com.chunkporter.forge.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.chunkporter.core.anvil.CanonicalChunkParser;
import com.chunkporter.core.anvil.LegacyWireChunkCodec;
import com.chunkporter.core.cache.DiskCaptureRepository;
import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.container.ContainerSnapshot;
import com.chunkporter.core.container.ContainerMarks;
import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.export.DimensionWindow;
import com.chunkporter.core.export.ExportPlanner;
import com.chunkporter.core.export.ExportRequest;
import com.chunkporter.core.export.ExportResult;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.forge.capture.CaptureManager;
import com.chunkporter.forge.container.ContainerCaptureManager;
import com.chunkporter.forge.entity.ClientEntitySnapshotter;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import org.apache.logging.log4j.Logger;

/**
 * The real {@code /chunkporter export} run: range to cache to canonical chunk data,
 * container merge, entities, preflight, and the {@code .cport} write.
 *
 * <p>Steps, in order (see {@code docs/cport-format.md} and {@code docs/cache.md}):</p>
 * <ol>
 *   <li>resolve the {@link CaptureSource} and the persistent cache from
 *       {@link CaptureManager} - exactly the identity the chunk records were
 *       written under;</li>
 *   <li>load every requested chunk column through
 *       {@link DiskCaptureRepository#load}; absent entries become the missing
 *       list;</li>
 *   <li>parse each recorded chunk with {@link CanonicalChunkParser} using the one
 *       {@link DimensionWindow} for the dimension - 1.16.5 has no negative
 *       section Y, so every dimension is 16 sections from {@code Y=0}, and the
 *       packet sections use the masked one-container wire with a flat 1024-entry
 *       biome array captured after the section body (see {@link LegacyWireChunkCodec});</li>
 *   <li>for every block entity the preflight knows as <b>synced</b>, write the
 *       captured item stacks into its {@code Items} field; unsynced containers are
 *       left exactly as the server sent them;</li>
 *   <li>snapshot the live client entities in the range and distribute each entity
 *       compound into the chunk entry for its own column ({@code Entities});</li>
 *   <li>list every content-bearing, unsynced/unknown container in the range; in
 *       strict mode a non-empty listing aborts before any file is written;</li>
 *   <li>assemble the {@link CportContainer} and write it under
 *       {@code <gameDir>/chunkporter/exports/}.</li>
 * </ol>
 *
 * <p>An empty cache for the whole range yields a result with no file and a clear
 * warning - never an empty {@code .cport}.</p>
 */
public final class ExportPipeline {

    private static final Logger LOGGER = LogManager.getLogger();

    private static final String EXPORTS_DIR = "chunkporter/exports";

    private ExportPipeline() {
    }

    /**
     * Runs one export.
     *
     * @throws IllegalStateException outside a world or when the persistent cache
     *         is unavailable (debug capture mode)
     * @throws IOException on filesystem failures
     * @throws CportFormatException when the header cannot be assembled
     */
    public static ExportResult run(ExportRequest request) throws IOException, CportFormatException {
        Minecraft minecraft = Minecraft.getInstance();
        ClientWorld level = minecraft.level;
        if (level == null) {
            throw new IllegalStateException("join a world before exporting");
        }
        CaptureSource source = CaptureManager.get().currentSource();
        DiskCaptureRepository repository = CaptureManager.get().currentRepository();
        if (source == null || repository == null) {
            throw new IllegalStateException("the recording cache is unavailable"
                    + " (debug capture mode is on)");
        }

        List<ChunkPos> requested = ExportPlanner.chunks(request);
        // 1.16.5 has no negative section Y: every dimension (overworld, nether,
        // end) is 256 blocks tall, i.e. 16 sections from Y 0. The 1.20.1 overworld
        // window (-4/24) that DimensionWindow.of returns for "minecraft:overworld"
        // would make the parser demand 24 sections from a 16-section payload.
        DimensionWindow window = DimensionWindow.STANDARD;

        Map<ChunkPos, NbtCompound> chunks = new LinkedHashMap<ChunkPos, NbtCompound>();
        List<ChunkPos> missing = new ArrayList<ChunkPos>();
        List<String> warnings = new ArrayList<String>();
        for (ChunkPos pos : requested) {
            CapturedChunk captured = repository.load(source, pos.chunkX(), pos.chunkZ());
            if (captured == null) {
                missing.add(pos);
                continue;
            }
            try {
                chunks.put(pos, CanonicalChunkParser.toCanonicalLegacy(captured,
                        window.minSectionY(), window.sectionCount(),
                        LegacyWireChunkCodec.BiomeTail.CELL_1024,
                        LegacyWireChunkCodec.SectionFormat.VARINT_1_16));
            } catch (CportFormatException | RuntimeException e) {
                missing.add(pos);
                warnings.add("chunk " + pos + " could not be parsed and was skipped: "
                        + e.getMessage());
                LOGGER.warn("[chunkporter] export: chunk {} could not be parsed", pos, e);
            }
        }

        List<NbtCompound> allBlockEntities = new ArrayList<NbtCompound>();
        int mergedContainers = 0;
        for (NbtCompound data : chunks.values()) {
            mergedContainers += mergeSyncedContainers(data, allBlockEntities);
        }

        List<PreflightRules.PreflightEntry> unsynced =
                ContainerCaptureManager.get().preflightUnsynced(allBlockEntities);

        boolean brokeStrict = request.strict() && !unsynced.isEmpty();
        if (!chunks.isEmpty() && !brokeStrict) {
            distributeEntities(level, request, chunks);
        }

        boolean historical = ExportPlanner.hasHistoricalChunks(chunks.keySet(),
                liveChunks(level, chunks.keySet()));

        if (chunks.isEmpty()) {
            warnings.add("no recorded chunks for " + request.dimension()
                    + " in the requested range");
            return new ExportResult(0, missing, unsynced, null, 0L, warnings, historical);
        }
        if (brokeStrict) {
            warnings.add("strict mode refused the export because " + unsynced.size()
                    + " unsynced container(s) are in range");
            return new ExportResult(0, missing, unsynced, null, 0L, warnings, historical);
        }

        CportHeader header = ExportPlanner.header(request, ExportPlanner.modFingerprint(modList()));
        CportContainer container = new CportContainer(header);
        for (Map.Entry<ChunkPos, NbtCompound> entry : chunks.entrySet()) {
            container.add(new ChunkEntry(entry.getKey().chunkX(), entry.getKey().chunkZ(),
                    entry.getValue()));
        }

        Path exportsDir = minecraft.gameDirectory.toPath().resolve(EXPORTS_DIR);
        String fileName = ExportPlanner.exportFileName(request.fileNameOverride(),
                request.dimension(), LocalDateTime.now());
        Path target = exportsDir.resolve(fileName);
        CportWriter.write(container, target);
        long byteSize = Files.size(target);
        LOGGER.info("[chunkporter] export wrote {} chunks ({} missing, {} merged containers, {} unsynced)"
                        + " to {} ({} bytes)",
                container.chunkCount(), missing.size(), mergedContainers, unsynced.size(),
                target, byteSize);
        return new ExportResult(container.chunkCount(), missing, unsynced, target, byteSize,
                warnings, historical);
    }

    /**
     * Writes the captured item stacks into the {@code Items} field of every
     * synced container block entity, and appends every block entity to
     * {@code allBlockEntities} for the preflight listing.
     *
     * <p>Servers omit container contents from chunk packets (a chest's update tag
     * is empty), so the field is <em>created</em> here when absent. Unsynced or
     * unverifiable containers are never touched: their server-sent NBT stays
     * exactly as recorded. Empty captured stacks are dropped, so a cleared
     * container writes an empty, valid list.</p>
     *
     * @return the number of merged block entities
     */
    private static int mergeSyncedContainers(NbtCompound data, List<NbtCompound> allBlockEntities) {
        NbtList blockEntities = data.getList("block_entities");
        if (blockEntities == null) {
            return 0;
        }
        ContainerCaptureManager containers = ContainerCaptureManager.get();
        int merged = 0;
        for (NbtTag tag : blockEntities) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            NbtCompound blockEntity = (NbtCompound) tag;
            allBlockEntities.add(blockEntity);
            Integer x = intOrNull(blockEntity, "x");
            Integer y = intOrNull(blockEntity, "y");
            Integer z = intOrNull(blockEntity, "z");
            if (x == null || y == null || z == null) {
                continue;
            }
            if (containers.stateFor(x.intValue(), y.intValue(), z.intValue())
                    != ContainerMarks.State.SYNCED) {
                continue;
            }
            ContainerSnapshot snapshot = containers.snapshotFor(
                    x.intValue(), y.intValue(), z.intValue());
            if (snapshot == null) {
                continue;
            }
            blockEntity.put("Items", itemsFromSnapshot(snapshot));
            merged++;
        }
        return merged;
    }

    /** The captured slots as a vanilla block-entity {@code Items} list. */
    private static NbtList itemsFromSnapshot(ContainerSnapshot snapshot) {
        NbtList items = new NbtList();
        for (ContainerSnapshot.SlotEntry slot : snapshot.slots()) {
            NbtCompound item = slot.item();
            if (!(item.get("id") instanceof NbtString)) {
                continue; // an empty stack carries no id and must not be written
            }
            NbtCompound copy = new NbtCompound();
            for (Map.Entry<String, NbtTag> entry : item.entries()) {
                copy.put(entry.getKey(), entry.getValue());
            }
            copy.put("Slot", new NbtByte((byte) slot.containerSlot()));
            items.add(copy);
        }
        return items;
    }

    /**
     * Distributes the live entity compounds into their own chunk column's
     * {@code Entities} list. An entity whose chunk is not part of the export is
     * dropped; entities are only read, never modified.
     */
    private static void distributeEntities(ClientWorld level, ExportRequest request,
                                           Map<ChunkPos, NbtCompound> chunks) {
        List<NbtCompound> entities = ClientEntitySnapshotter.snapshot(level, request.range());
        Map<ChunkPos, NbtList> byChunk = new LinkedHashMap<ChunkPos, NbtList>();
        for (NbtCompound entity : entities) {
            ChunkPos column = entityColumn(entity);
            if (column == null || !chunks.containsKey(column)) {
                continue;
            }
            NbtList list = byChunk.get(column);
            if (list == null) {
                list = new NbtList();
                byChunk.put(column, list);
            }
            list.add(entity);
        }
        for (Map.Entry<ChunkPos, NbtList> entry : byChunk.entrySet()) {
            chunks.get(entry.getKey()).put("Entities", entry.getValue());
        }
    }

    /** The chunk column of an entity compound, from its world-absolute {@code Pos}. */
    private static ChunkPos entityColumn(NbtCompound entity) {
        NbtList pos = entity.getList("Pos");
        if (pos == null || pos.size() < 2) {
            return null;
        }
        if (!(pos.get(0) instanceof NbtDouble) || !(pos.get(1) instanceof NbtDouble)) {
            return null;
        }
        int blockX = (int) Math.floor(((NbtDouble) pos.get(0)).value());
        int blockZ = (int) Math.floor(((NbtDouble) pos.get(1)).value());
        return new ChunkPos(Math.floorDiv(blockX, 16), Math.floorDiv(blockZ, 16));
    }

    /** The exported chunks the current level still has loaded. */
    private static Set<ChunkPos> liveChunks(ClientWorld level, Collection<ChunkPos> exported) {
        Set<ChunkPos> live = new HashSet<ChunkPos>();
        for (ChunkPos pos : exported) {
            if (level.hasChunk(pos.chunkX(), pos.chunkZ())) {
                live.add(pos);
            }
        }
        return live;
    }

    /** The loaded mod list as {@code modid@version} lines for the fingerprint. */
    private static List<String> modList() {
        List<String> mods = new ArrayList<String>();
        for (IModInfo info : ModList.get().getMods()) {
            mods.add(info.getModId() + "@" + info.getVersion());
        }
        return mods;
    }

    private static Integer intOrNull(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        return tag instanceof com.chunkporter.core.nbt.NbtInt
                ? Integer.valueOf(((com.chunkporter.core.nbt.NbtInt) tag).value())
                : null;
    }
}
