package com.chunkporter.forge.world;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtWriter;
import com.chunkporter.core.nbt.NbtTag;
import java.io.DataInputStream;
import java.io.DataOutputStream;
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
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.storage.RegionFile;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.biome.Biome;
import net.minecraft.util.registry.Registry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Phase 3 implementation of {@link RegionWriter} for a 1.15.2 target: the canonical
 * {@code .cport} chunks become offline 1.15.2 Anvil region files while the target
 * world is still unloaded.
 *
 * <p>What it writes, per imported chunk column:</p>
 *
 * <ul>
 *   <li>one chunk entry in {@code <dimension>/region/r.<rx>.<rz>.mca} through
 *       {@code net.minecraft.world.chunk.storage.RegionFile}, built by
 *       {@link Legacy15Composer#chunkTag} (the 1.15 root shape
 *       {@code {DataVersion=2230, Level:{xPos, zPos, Sections, Biomes:int[1024],
 *       TileEntities, Entities, ...}}}, Status {@code "full"}, isLightOn 0);</li>
 *   <li>entities stay inside the chunk ({@code Level.Entities}); 1.15 has no
 *       separate entities region;</li>
 *   <li>the spawn point, stashed on {@link CreatedWorld} from the highest non-air
 *       block above the centre column of the imported range and written into
 *       {@code level.dat} when phase 4 saves the world info.</li>
 * </ul>
 *
 * <p>Coordinate handling mirrors the 1.20.1 writer: canonical
 * {@code CoordMode = origin} entries are made absolute first; {@code --to-origin}
 * moves the range centre to {@code (0,0)} and {@code --at} moves it to a block
 * column. Biome validation happens <em>before</em> the first file is opened, so a
 * missing biome aborts with the missing names and writes nothing.</p>
 */
public final class RegionWriterImpl implements RegionWriter {

    private static final Logger LOGGER = LogManager.getLogger();

    /** 1.15.2 data version written into every chunk (matches Legacy15Composer). */
    public static final int DATA_VERSION = Legacy15Composer.DATA_VERSION;

    /** The region file sector size in chunks; region coords are {@code chunk >> 5}. */
    public static final int REGION_SHIFT = 5;

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final String END = "minecraft:the_end";

    /** Known biome names for validation, or {@code null} to read them from the target registry. */
    private final Set<String> knownBiomes;

    /** Numeric biome ids of the target save, keyed by namespaced name (resolved once). */
    private Map<String, Integer> biomeIds;

    private final List<ChunkPos> writtenChunks = new ArrayList<ChunkPos>();
    private String dimensionId;
    private DimensionType dimensionType;
    private int shiftChunksX;
    private int shiftChunksZ;
    private String coordMode = CportHeader.COORD_MODE_ORIGINAL;

    public RegionWriterImpl() {
        this(null);
    }

    /**
     * @param knownBiomeNames biome names to validate against (tests and adapters that
     *                        have no target registry at hand); {@code null} uses the
     *                        1.15 global biome registry
     */
    public RegionWriterImpl(Set<String> knownBiomeNames) {
        this.knownBiomes = knownBiomeNames == null
                ? null : Collections.unmodifiableSet(new HashSet<String>(knownBiomeNames));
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

        DimensionType type = dimensionTypeFor(header.dim());
        this.dimensionId = header.dim();
        this.dimensionType = type;

        // Biome names and the section window are validated BEFORE the first file
        // is opened, so a missing biome aborts with no partial import on disk.
        Set<String> targetBiomeNames = new TreeSet<String>();
        for (ResourceLocation name : Registry.BIOME.keySet()) {
            targetBiomeNames.add(name.toString());
        }
        validateBiomes(container, knownBiomes != null ? knownBiomes : targetBiomeNames);
        this.biomeIds = new TreeMap<String, Integer>();
        for (Biome biome : Registry.BIOME) {
            ResourceLocation key = Registry.BIOME.getKey(biome);
            if (key != null) {
                biomeIds.put(key.toString(), Integer.valueOf(Registry.BIOME.getId(biome)));
            }
        }
        validateSectionWindow(container);

        int[] shift = shiftChunks(container, world.centerX(), world.centerZ(), toOrigin);
        this.shiftChunksX = shift[0];
        this.shiftChunksZ = shift[1];
        this.coordMode = toOrigin
                ? CportHeader.COORD_MODE_ORIGIN : CportHeader.COORD_MODE_ORIGINAL;

        Path dimensionDir = type.getStorageFolder(world.saveDir().toFile()).toPath();
        try {
            importChunks(container, dimensionDir.resolve("region"), shift[0], shift[1]);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write region files into "
                    + dimensionDir.resolve("region"), e);
        }

        int[] centre = rangeCentre(container);
        int centreChunkX = centre[0] + shift[0];
        int centreChunkZ = centre[1] + shift[1];
        NbtCompound centreData = chunkDataAt(container, centreChunkX, centreChunkZ);
        if (OVERWORLD.equals(header.dim())) {
            net.minecraft.util.math.BlockPos spawn = SpawnFinder.find(centreData, centreChunkX, centreChunkZ);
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

    /** The 1.15 dimension type for a header dimension id (vanilla trio only). */
    public static DimensionType dimensionTypeFor(String dimensionId) {
        if (OVERWORLD.equals(dimensionId)) {
            return DimensionType.OVERWORLD;
        }
        if (NETHER.equals(dimensionId)) {
            return DimensionType.NETHER;
        }
        if (END.equals(dimensionId)) {
            return DimensionType.THE_END;
        }
        throw new IllegalArgumentException("1.15.2 targets support only the vanilla"
                + " dimensions minecraft:overworld / minecraft:the_nether /"
                + " minecraft:the_end, not '" + dimensionId + "'");
    }

    /**
     * Validates the canonical biomes against {@code knownBiomes}. This is the single
     * write entry point used by {@link #write}; because the biome check happens
     * before the first directory or region file is created, a missing biome aborts
     * with no partial import on disk.
     *
     * @throws MissingBiomesException listing every biome the target lacks
     */
    public void importChunks(CportContainer container, Path regionDir,
                             int chunkShiftX, int chunkShiftZ) throws IOException {
        writeChunks(container, regionDir, chunkShiftX, chunkShiftZ);
    }

    /**
     * Resolves the biome name→id map of the given (open) 1.15 world into this
     * writer, so {@link #writeChunks} can translate canonical biome names to the
     * numeric ids the save stores.
     */
    public void installTargetBiomes(net.minecraft.world.server.ServerWorld level) {
        Map<String, Integer> ids = new TreeMap<String, Integer>();
        for (Biome biome : Registry.BIOME) {
            ResourceLocation key = Registry.BIOME.getKey(biome);
            if (key != null) {
                ids.put(key.toString(), Integer.valueOf(Registry.BIOME.getId(biome)));
            }
        }
        setBiomeIds(ids);
    }

    /** The biome names this writer can translate (after {@link #installTargetBiomes}). */
    public Set<String> knownBiomeNames() {
        return biomeIds == null ? Collections.<String>emptySet() : biomeIds.keySet();
    }

    /**
     * Writes a canonical container into the given region directory.
     *
     * <p>Testable seam: no {@link CreatedWorld} is needed, and the caller controls
     * the chunk shift. Region files are opened once and closed before returning.
     * {@link #biomeIds} must have been resolved by {@link #write} (or set through
     * {@link #setBiomeIds}) before this runs.</p>
     *
     * @param container canonical container (entries are already absolute)
     * @param regionDir target {@code region} directory
     * @param chunkShiftX chunk-coordinate shift to apply
     * @param chunkShiftZ chunk-coordinate shift to apply
     * @return the target chunk positions written, in container order
     */
    public List<ChunkPos> writeChunks(CportContainer container, Path regionDir,
                                      int chunkShiftX, int chunkShiftZ) throws IOException {
        if (container == null) {
            throw new IllegalArgumentException("container must not be null");
        }
        if (regionDir == null) {
            throw new IllegalArgumentException("regionDir must not be null");
        }
        if (biomeIds == null) {
            throw new IllegalStateException("biome id map not resolved; call write() first");
        }
        writtenChunks.clear();
        int blockShiftX = chunkShiftX * 16;
        int blockShiftZ = chunkShiftZ * 16;
        Legacy15Composer.BiomeIdLookup lookup = new Legacy15Composer.BiomeIdLookup() {
            @Override
            public int idOf(String name) {
                Integer id = biomeIds.get(name);
                if (id == null) {
                    throw new IllegalArgumentException("target save has no id for biome '"
                            + name + "'");
                }
                return id.intValue();
            }
        };

        try (OpenRegions chunks = new OpenRegions(regionDir)) {
            for (ChunkEntry entry : container.chunks()) {
                int[] absolute = absoluteChunk(entry, container.header());
                int targetX = absolute[0] + chunkShiftX;
                int targetZ = absolute[1] + chunkShiftZ;
                ChunkPos position = new ChunkPos(targetX, targetZ);
                NbtCompound chunkTag = Legacy15Composer.chunkTag(entry.data(), targetX, targetZ,
                        blockShiftX, blockShiftZ, lookup);
                writeChunk(chunks.get(targetX, targetZ), position, chunkTag);
                writtenChunks.add(position);
            }
        }
        return Collections.unmodifiableList(new ArrayList<ChunkPos>(writtenChunks));
    }

    /** Test/adapter seam: install a biome name→id map directly. */
    public void setBiomeIds(Map<String, Integer> ids) {
        this.biomeIds = new TreeMap<String, Integer>(ids);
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
    public Runnable relightHook(final net.minecraft.client.Minecraft minecraft, final long timeoutMillis) {
        return new Runnable() {
            @Override
            public void run() {
                List<ChunkPos> chunks = writtenChunks();
                if (chunks.isEmpty()) {
                    LOGGER.warn("Chunk Porter: no imported chunks to relight");
                    return;
                }
                if (dimensionType == null) {
                    throw new IllegalStateException("Chunk Porter: relight wait without an import");
                }
                RelightWaiter.await(minecraft, dimensionType, chunks, timeoutMillis);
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
                    if (biome instanceof com.chunkporter.core.nbt.NbtString) {
                        names.add(((com.chunkporter.core.nbt.NbtString) biome).value());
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

    /** One {@link RegionFile} handle per region file, closed together. */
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
                // 1.15.2 RegionFile takes (file, externalChunksDir) — the folder
                // where oversized (.mcc) chunk data is stored; the region directory
                // itself is the vanilla choice (verified with javap against the
                // 1.15.2 mapped jar).
                region = new RegionFile(file.toFile(), directory.toFile());
                open.put(key, region);
            }
            return region;
        }

        @Override
        public void close() throws IOException {
            IOException first = null;
            for (RegionFile region : open.values()) {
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

    /**
     * Rejects a canonical section window that does not match the fixed 1.15 layout:
     * every dimension is 16 sections Y 0..15 (height 256).
     */
    private static void validateSectionWindow(CportContainer container) {
        for (ChunkEntry entry : container.chunks()) {
            NbtList sections = entry.data().getList("sections");
            if (sections == null || sections.isEmpty()) {
                throw new IllegalArgumentException("chunk " + entry.x() + "," + entry.z()
                        + " has no sections");
            }
            int actualMin = Legacy15Composer.minSectionY(sections);
            if (actualMin != 0 || sections.size() != 16) {
                throw new IllegalArgumentException("chunk " + entry.x() + "," + entry.z()
                        + " has sections Y " + actualMin + ".." + (actualMin + sections.size() - 1)
                        + " (" + sections.size() + " sections) but a 1.15.2 world needs"
                        + " exactly 16 sections Y 0..15");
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
