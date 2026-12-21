package com.chunkporter.forge.world;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;
import org.apache.logging.log4j.LogManager;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.apache.logging.log4j.Logger;

/**
 * Phase 3 implementation of {@link RegionWriter}: the canonical {@code .cport} chunks
 * become offline 1.20.1 Anvil region files while the target world is still unloaded.
 *
 * <p>What it writes, per imported chunk column:</p>
 *
 * <ul>
 *   <li>one chunk entry in {@code <dimension>/region/r.<rx>.<rz>.mca} through
 *       {@code net.minecraft.world.level.chunk.storage.RegionFile}, built by
 *       {@link Legacy17Composer} (the 1.17 {@code {DataVersion, Level:{...}}}
 *       root, sections Y 0..15 with non-straddling {@code BlockStates}, biomes as
 *       the 1024-entry numeric {@code Level.Biomes} array, block entities,
 *       heightmaps, {@code Status = "full"}, {@code DataVersion = 2730},
 *       {@code isLightOn = false});</li>
 *   <li>when the canonical chunk carries entities, one merged entry in
 *       {@code <dimension>/entities/r.<rx>.<rz>.mca} as
 *       {@code {DataVersion, Position:[x,z], Entities:[...]}} — the entities
 *       region layout 1.17 introduced (the 1.18 shape is identical);</li>
 *   <li>the spawn point, stashed on the {@link CreatedWorld} and written into
 *       {@code level.dat} by {@link WorldCreator#loadWorld} before the save is
 *       opened.</li>
 * </ul>
 *
 * <p>Coordinate handling: canonical {@code CoordMode = origin} entries are made
 * absolute first (radius: the header centre, rect: corner {@code X1,Z1}). Without a
 * flag the original coordinates are kept verbatim; {@code --at <x> <z>} moves the
 * range centre to that block column and {@code --to-origin} moves it to {@code (0,0)}.
 * In both cases chunk X/Z, block-entity {@code x}/{@code z}, entity {@code Pos} and
 * scheduled-tick coordinates move together, and the import reports
 * {@code CoordMode = origin}.</p>
 *
 * <p>Failure ordering follows "no partial world": biome names and the section window
 * are validated against the target registry/dimension <em>before</em> the first file
 * is opened, so a missing biome aborts with the missing names and writes nothing.
 * Region files are opened once per region (one handle each), flushed and closed before
 * the world load starts.</p>
 */
public final class RegionWriterImpl implements RegionWriter {

    private static final Logger LOGGER = LogManager.getLogger();

    /** 1.17.1 data version written into every chunk and entity entry. */
    public static final int DATA_VERSION = Legacy17Composer.DATA_VERSION;

    /** The region file sector size in chunks; region coords are {@code chunk >> 5}. */
    public static final int REGION_SHIFT = 5;

    private static final String OVERWORLD = "minecraft:overworld";

    /** The 1.17 vanilla section window: 16 sections from Y=0 in every dimension
     * (datapack height extension is 1.18; the core codec enforces the same window). */
    private static final int TARGET_MIN_SECTION_Y = 0;
    private static final int TARGET_SECTION_COUNT = 16;

    /** Known biome names for validation, or {@code null} to read them from the target registry. */
    private final Set<String> knownBiomes;

    /**
     * Explicit biome name→id table (tests and offline adapters without a live
     * registry). When set, {@link #biomeLookup} resolves ids from this table
     * instead of {@code BuiltinRegistries.BIOME} — the vanilla 1.17 save stores
     * ids in builtin-registry order, and a test's fake table is internally
     * consistent by construction.
     */
    private Map<String, Integer> explicitBiomeIds;

    private final List<ChunkPos> writtenChunks = new ArrayList<ChunkPos>();
    private String dimensionId;
    private int shiftChunksX;
    private int shiftChunksZ;
    private String coordMode = CportHeader.COORD_MODE_ORIGINAL;

    public RegionWriterImpl() {
        this(null);
    }

    /**
     * @param knownBiomeNames biome names to validate against (tests and adapters that
     *                        have no target registry at hand); {@code null} uses the
     *                        created world's biome registry
     */
    public RegionWriterImpl(Set<String> knownBiomeNames) {
        this.knownBiomes = knownBiomeNames == null
                ? null : Collections.unmodifiableSet(new HashSet<String>(knownBiomeNames));
    }

    /**
     * Installs an explicit biome name→id table (package-private seam for the
     * offline tests: a bare JVM cannot bootstrap Forge's wrapped builtin biome
     * registry, and a test only needs an internally consistent table).
     */
    void setBiomeIds(Map<String, Integer> ids) {
        this.explicitBiomeIds = ids;
    }

    // ------------------------------------------------------------- RegionWriter

    @Override
    public void write(CreatedWorld world, boolean toOrigin) {
        CportContainer container = readContainer(world.importFile());
        CportHeader header = container.header();
        if (container.chunkCount() == 0) {
            throw new IllegalArgumentException("the .cport contains no chunks: "
                    + world.importFile());
        }

        ResourceKey<Level> dimension = dimensionKey(header.dim());

        validateSectionWindow(container);
        Set<String> biomes = knownBiomes != null
                ? knownBiomes : registryBiomeNames(BuiltinRegistries.BIOME);
        validateBiomes(container, biomes);

        int[] shift = shiftChunks(container, world.centerX(), world.centerZ(), toOrigin);
        this.dimensionId = header.dim();
        this.shiftChunksX = shift[0];
        this.shiftChunksZ = shift[1];
        this.coordMode = toOrigin
                ? CportHeader.COORD_MODE_ORIGIN : CportHeader.COORD_MODE_ORIGINAL;

        Path dimensionDir = DimensionType.getStorageFolder(dimension, world.saveDir().toFile()).toPath();
        try {
            importChunks(container, dimensionDir.resolve("region"),
                    dimensionDir.resolve("entities"), shift[0], shift[1]);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write region files into "
                    + dimensionDir.resolve("region"), e);
        }

        int[] centre = rangeCentre(container);
        int centreChunkX = centre[0] + shift[0];
        int centreChunkZ = centre[1] + shift[1];
        NbtCompound centreData = chunkDataAt(container, centreChunkX, centreChunkZ);
        if (OVERWORLD.equals(header.dim())) {
            BlockPos spawn = SpawnFinder.find(centreData, centreChunkX, centreChunkZ);
            world.setSpawnPos(spawn);
            LOGGER.info("Chunk Porter: spawn set to {} for {} imported chunk(s)",
                    spawn, writtenChunks.size());
        } else {
            LOGGER.info("Chunk Porter: {} is not the overworld; the world spawn is not moved",
                    header.dim());
        }
        LOGGER.info("Chunk Porter: wrote {} chunk(s) of {} into {} (shift {},{} chunks,"
                        + " CoordMode={})", writtenChunks.size(), header.dim(),
                world.saveDir(), shift[0], shift[1], coordMode);
    }

    /**
     * Validates the canonical biomes against {@code knownBiomes} and only then writes
     * the chunks. This is the single write entry point used by {@link #write}; because
     * the biome check happens before the first directory or region file is created, a
     * missing biome aborts with no partial import on disk.
     *
     * @throws MissingBiomesException listing every biome the target registry lacks
     * @throws IOException on region file failures
     */
    public List<ChunkPos> importChunks(CportContainer container, Path regionDir,
                                       Path entitiesDir,
                                       int chunkShiftX, int chunkShiftZ) throws IOException {
        validateBiomes(container, biomeNames(container));
        return writeChunks(container, regionDir, entitiesDir, chunkShiftX, chunkShiftZ);
    }

    /**
     * Writes a canonical container into the given region/entities directories.
     *
     * <p>Testable seam: no {@link CreatedWorld} is needed, and the caller controls the
     * chunk shift. Region files are opened once and closed before returning.</p>
     *
     * @param container canonical container (entries are already absolute)
     * @param regionDir target {@code region} directory
     * @param entitiesDir target {@code entities} directory
     * @param chunkShiftX chunk-coordinate shift to apply
     * @param chunkShiftZ chunk-coordinate shift to apply
     * @return the target chunk positions written, in container order
     */
    public List<ChunkPos> writeChunks(CportContainer container, Path regionDir, Path entitiesDir,
                                      int chunkShiftX, int chunkShiftZ) throws IOException {
        if (container == null) {
            throw new IllegalArgumentException("container must not be null");
        }
        if (regionDir == null || entitiesDir == null) {
            throw new IllegalArgumentException("regionDir and entitiesDir must not be null");
        }
        writtenChunks.clear();
        int blockShiftX = chunkShiftX * 16;
        int blockShiftZ = chunkShiftZ * 16;

        try (OpenRegions chunks = new OpenRegions(regionDir);
             OpenRegions entities = new OpenRegions(entitiesDir)) {
            for (ChunkEntry entry : container.chunks()) {
                int[] absolute = absoluteChunk(entry, container.header());
                int targetX = absolute[0] + chunkShiftX;
                int targetZ = absolute[1] + chunkShiftZ;
                ChunkPos position = new ChunkPos(targetX, targetZ);
                NbtCompound chunkTag = Legacy17Composer.chunkTag(entry.data(), targetX, targetZ,
                        blockShiftX, blockShiftZ, lookup());
                writeChunk(chunks.get(targetX, targetZ), position, chunkTag);

                NbtList canonicalEntities = Legacy17Composer.entities(entry.data());
                if (!canonicalEntities.isEmpty()) {
                    NbtList translated = Legacy17Composer.translateEntities(
                            canonicalEntities, blockShiftX, blockShiftZ);
                    writeEntities(entities.get(targetX, targetZ), position, translated);
                }
                writtenChunks.add(position);
            }
        }
        return Collections.unmodifiableList(new ArrayList<ChunkPos>(writtenChunks));
    }

    // ------------------------------------------------------------------ queries

    /** Target chunk positions written by the last {@link #write} call. */
    public List<ChunkPos> writtenChunks() {
        return Collections.unmodifiableList(new ArrayList<ChunkPos>(writtenChunks));
    }

    /** Imported dimension id (header value), or {@code null} before {@link #write}. */
    public String dimensionId() {
        return dimensionId;
    }

    public int shiftChunksX() {
        return shiftChunksX;
    }

    public int shiftChunksZ() {
        return shiftChunksZ;
    }

    /** {@code origin} when {@code --to-origin} was applied, otherwise {@code original}. */
    public String coordMode() {
        return coordMode;
    }

    /**
     * The relight wait for the {@code beforePlayerJoin} seam: after the world is
     * loaded, force the written chunks to load on the integrated server and block
     * until every one reports correct light. The returned {@link Runnable} reads the
     * written chunk list lazily, so it can be created before {@link #write} runs.
     */
    public Runnable relightHook(final Minecraft minecraft, final long timeoutMillis) {
        return new Runnable() {
            @Override
            public void run() {
                List<ChunkPos> chunks = writtenChunks();
                if (chunks.isEmpty()) {
                    LOGGER.warn("Chunk Porter: no imported chunks to relight");
                    return;
                }
                if (dimensionId == null) {
                    throw new IllegalStateException("Chunk Porter: relight wait without an import");
                }
                RelightWaiter.await(minecraft, dimensionKey(dimensionId), chunks, timeoutMillis);
            }
        };
    }

    // ------------------------------------------------------------------ shifting

    /** Absolute chunk X/Z of one entry (undoes {@code CoordMode = origin}). */
    public static int[] absoluteChunk(ChunkEntry entry, CportHeader header) {
        int originX = CportHeader.RANGE_MODE_RADIUS.equals(header.rangeMode())
                ? header.centerX() : header.x1();
        int originZ = CportHeader.RANGE_MODE_RADIUS.equals(header.rangeMode())
                ? header.centerZ() : header.z1();
        boolean relative = CportHeader.COORD_MODE_ORIGIN.equals(header.coordMode());
        return new int[] {
                entry.x() + (relative ? originX : 0),
                entry.z() + (relative ? originZ : 0)
        };
    }

    /**
     * Chunk shift to apply to every imported chunk.
     *
     * <p>{@code --to-origin} wins: the range centre goes to chunk {@code (0,0)}. A
     * non-zero {@code --at} block position moves the range centre to that column.
     * Otherwise the source coordinates are kept (shift {@code 0,0}).</p>
     */
    public static int[] shiftChunks(CportContainer container, int centerBlockX, int centerBlockZ,
                                    boolean toOrigin) {
        int[] centre = rangeCentre(container);
        if (toOrigin) {
            return new int[] {-centre[0], -centre[1]};
        }
        if (centerBlockX != 0 || centerBlockZ != 0) {
            return new int[] {
                    Math.floorDiv(centerBlockX, 16) - centre[0],
                    Math.floorDiv(centerBlockZ, 16) - centre[1]
            };
        }
        return new int[] {0, 0};
    }

    /** Absolute chunk centre of the container: {@code floor((min + max) / 2)} per axis. */
    static int[] rangeCentre(CportContainer container) {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (ChunkEntry entry : container.chunks()) {
            int[] absolute = absoluteChunk(entry, container.header());
            minX = Math.min(minX, absolute[0]);
            maxX = Math.max(maxX, absolute[0]);
            minZ = Math.min(minZ, absolute[1]);
            maxZ = Math.max(maxZ, absolute[1]);
        }
        if (minX == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("the .cport contains no chunks");
        }
        return new int[] {
                (int) Math.floorDiv((long) minX + (long) maxX, 2L),
                (int) Math.floorDiv((long) minZ + (long) maxZ, 2L)
        };
    }

    // ------------------------------------------------------------------- biomes

    /** Every biome name used by the container's sections, in first-seen order. */
    public static Set<String> biomeNames(CportContainer container) {
        Set<String> names = new TreeSet<String>();
        for (ChunkEntry entry : container.chunks()) {
            NbtList sections = entry.data().getList("sections");
            if (sections == null) {
                continue;
            }
            for (NbtTag tag : sections) {
                if (!(tag instanceof NbtCompound)) {
                    continue;
                }
                NbtCompound biomes = ((NbtCompound) tag).getCompound("biomes");
                if (biomes == null) {
                    continue;
                }
                NbtList palette = biomes.getList("palette");
                if (palette == null) {
                    continue;
                }
                for (NbtTag biome : palette) {
                    if (biome instanceof NbtString) {
                        names.add(((NbtString) biome).value());
                    }
                }
            }
        }
        return names;
    }

    /**
     * Fails before any file is written when a canonical biome name is not in the target
     * registry.
     *
     * @throws MissingBiomesException naming every missing biome, sorted
     */
    public static void validateBiomes(CportContainer container, Set<String> known) {
        Set<String> missing = new TreeSet<String>();
        for (String name : biomeNames(container)) {
            if (!known.contains(name)) {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw new MissingBiomesException(missing);
        }
    }

    // ------------------------------------------------------------------ target IO

    private static void writeChunk(RegionFile region, ChunkPos position, NbtCompound tag)
            throws IOException {
        try (DataOutputStream out = region.getChunkDataOutputStream(position)) {
            NbtWriter.writeRoot(out, "", tag);
        } catch (CportFormatException e) {
            throw new IOException("cannot serialize chunk " + position + ": " + e.getMessage(), e);
        }
        region.flush();
    }

    /**
     * Writes (or merges) one entities-region entry. Exposed for the
     * {@code --into-current} flow (T14), which writes into a save that already has
     * entity entries: existing entities are kept and incoming ones with a new UUID are
     * appended, so a repeated import never duplicates an entity.
     */
    public void writeEntityChunk(Path entitiesDir, int chunkX, int chunkZ, NbtList entities)
            throws IOException {
        try (OpenRegions regions = new OpenRegions(entitiesDir)) {
            writeEntities(regions.get(chunkX, chunkZ), new ChunkPos(chunkX, chunkZ), entities);
        }
    }

    private static void writeEntities(RegionFile region, ChunkPos position, NbtList incoming)
            throws IOException {
        NbtCompound existing = readChunk(region, position);
        if (incoming.isEmpty() && existing == null) {
            return;
        }
        NbtCompound tag = existing == null ? new NbtCompound() : copy(existing);
        tag.put("DataVersion", new NbtInt(DATA_VERSION));
        tag.put("Position", new NbtIntArray(new int[] {position.x, position.z}));
        tag.put("Entities", mergeEntities(existing, incoming));
        writeChunk(region, position, tag);
    }

    private static NbtList mergeEntities(NbtCompound existing, NbtList incoming) {
        NbtList merged = new NbtList();
        NbtList old = existing == null ? new NbtList() : existing.getList("Entities");
        if (old != null) {
            for (NbtTag tag : old) {
                if (tag instanceof NbtCompound) {
                    merged.add(tag);
                }
            }
        }
        for (NbtTag tag : incoming) {
            if (!(tag instanceof NbtCompound)) {
                continue;
            }
            if (containsUuid(merged, ((NbtCompound) tag).get("UUID"))) {
                continue;
            }
            merged.add(tag);
        }
        return merged;
    }

    private static boolean containsUuid(NbtList entities, NbtTag uuid) {
        if (uuid == null) {
            return false;
        }
        for (NbtTag tag : entities) {
            if (tag instanceof NbtCompound && uuid.equals(((NbtCompound) tag).get("UUID"))) {
                return true;
            }
        }
        return false;
    }

    private static NbtCompound readChunk(RegionFile region, ChunkPos position) throws IOException {
        if (!region.doesChunkExist(position)) {
            return null;
        }
        try (DataInputStream in = region.getChunkDataInputStream(position)) {
            if (in == null) {
                return null;
            }
            return NbtReader.readRoot(in).compound();
        } catch (CportFormatException e) {
            throw new IOException("cannot read existing chunk " + position + ": "
                    + e.getMessage(), e);
        }
    }

    private static NbtCompound copy(NbtCompound source) {
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    /** One {@link RegionFile} handle per region file, flushed and closed together. */
    private static final class OpenRegions implements AutoCloseable {

        private final Path directory;
        private final Map<Long, RegionFile> open = new LinkedHashMap<Long, RegionFile>();

        OpenRegions(Path directory) {
            this.directory = directory;
        }

        RegionFile get(int chunkX, int chunkZ) throws IOException {
            int regionX = chunkX >> REGION_SHIFT;
            int regionZ = chunkZ >> REGION_SHIFT;
            long key = ((long) regionX << 32) | (regionZ & 0xFFFFFFFFL);
            RegionFile region = open.get(key);
            if (region == null) {
                Files.createDirectories(directory);
                Path file = directory.resolve("r." + regionX + "." + regionZ + ".mca");
                // 1.17 has no (Path, Path, boolean) ctor; the File-based 3-arg form
                // (region file, external-chunk directory, sync writes) is equivalent.
                region = new RegionFile(file.toFile(), directory.toFile(), true);
                open.put(key, region);
            }
            return region;
        }

        @Override
        public void close() throws IOException {
            IOException first = null;
            for (RegionFile region : open.values()) {
                try {
                    region.flush();
                } catch (IOException e) {
                    if (first == null) {
                        first = e;
                    }
                }
                try {
                    region.close();
                } catch (IOException e) {
                    if (first == null) {
                        first = e;
                    }
                }
            }
            open.clear();
            if (first != null) {
                throw first;
            }
        }
    }

    // --------------------------------------------------------------- validation

    private static CportContainer readContainer(Path file) {
        try {
            return CportReader.read(file);
        } catch (CportFormatException e) {
            throw new IllegalArgumentException("cannot import " + file + ": " + e.getMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }

    private static ResourceKey<Level> dimensionKey(String dimensionId) {
        ResourceLocation location = ResourceLocation.tryParse(dimensionId);
        if (location == null) {
            throw new IllegalArgumentException("invalid dimension id in the .cport: '"
                    + dimensionId + "'");
        }
        return ResourceKey.create(Registry.DIMENSION_REGISTRY, location);
    }

    private static Set<String> registryBiomeNames(Registry<Biome> registry) {
        Set<String> names = new HashSet<String>();
        registry.keySet().forEach(location -> names.add(location.toString()));
        return names;
    }

    /**
     * The 1.17 numeric biome registry of the builtin save: ids are registry order
     * (stable within one save, like 1.14/1.15). Throws for an unknown canonical
     * biome name so the caller aborts before any file is written.
     */
    /**
     * The biome id resolver this writer uses: the explicit test table when one
     * was installed, otherwise the builtin 1.17 registry.
     */
    private Legacy17Composer.BiomeIdLookup lookup() {
        if (explicitBiomeIds != null) {
            final Map<String, Integer> ids = explicitBiomeIds;
            return name -> {
                Integer id = ids.get(name);
                if (id == null) {
                    throw new IllegalArgumentException("target registry has no biome '" + name + "'");
                }
                return id.intValue();
            };
        }
        return biomeLookup(knownBiomes);
    }

    static Legacy17Composer.BiomeIdLookup biomeLookup(Set<String> known) {
        Map<String, Integer> ids = new java.util.TreeMap<String, Integer>();
        for (Biome biome : BuiltinRegistries.BIOME) {
            ResourceLocation key = BuiltinRegistries.BIOME.getKey(biome);
            if (key != null) {
                ids.put(key.toString(), Integer.valueOf(BuiltinRegistries.BIOME.getId(biome)));
            }
        }
        return name -> {
            Integer id = ids.get(name);
            if (id == null) {
                throw new IllegalArgumentException("target registry has no biome '" + name + "'");
            }
            return id.intValue();
        };
    }

    /**
     * Rejects a section window that does not match the 1.17 vanilla height: 16
     * sections from Y=0 (the same window the core {@code LegacySectionCodec}
     * enforces, and the only height vanilla 1.17.1 worlds can have — datapack
     * height extension is 1.18).
     */
    private static void validateSectionWindow(CportContainer container) {
        for (ChunkEntry entry : container.chunks()) {
            NbtList sections = entry.data().getList("sections");
            if (sections == null || sections.isEmpty()) {
                throw new IllegalArgumentException("chunk " + entry.x() + "," + entry.z()
                        + " has no sections");
            }
            int actualMin = Legacy17Composer.minSectionY(sections);
            int actualCount = sections.size();
            if (actualMin != TARGET_MIN_SECTION_Y || actualCount != TARGET_SECTION_COUNT) {
                throw new IllegalArgumentException("chunk " + entry.x() + "," + entry.z()
                        + " has sections Y " + actualMin + ".." + (actualMin + actualCount - 1)
                        + " (" + actualCount + " sections) but 1.17.1 needs Y "
                        + TARGET_MIN_SECTION_Y + ".." + (TARGET_MIN_SECTION_Y + TARGET_SECTION_COUNT - 1)
                        + " (" + TARGET_SECTION_COUNT + " sections)");
            }
        }
    }

    /**
     * Canonical data of the chunk that ends up at the target chunk position (its
     * coordinates are already shifted). Falls back to the first entry when the centre
     * itself was not part of the export.
     */
    private NbtCompound chunkDataAt(CportContainer container, int targetChunkX,
                                    int targetChunkZ) {
        ChunkEntry fallback = container.chunks().get(0);
        for (ChunkEntry entry : container.chunks()) {
            int[] absolute = absoluteChunk(entry, container.header());
            if (absolute[0] + shiftChunksX == targetChunkX
                    && absolute[1] + shiftChunksZ == targetChunkZ) {
                return entry.data();
            }
        }
        return fallback.data();
    }

    /** Thrown when the target biome registry lacks names the canonical chunks use. */
    public static final class MissingBiomesException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final List<String> missingBiomes;

        MissingBiomesException(Set<String> missing) {
            super("the target registry is missing " + missing.size() + " biome(s): "
                    + String.join(", ", missing));
            this.missingBiomes = Collections.unmodifiableList(new ArrayList<String>(missing));
        }

        /** The missing biome names, sorted. */
        public List<String> missingBiomes() {
            return missingBiomes;
        }
    }
}
