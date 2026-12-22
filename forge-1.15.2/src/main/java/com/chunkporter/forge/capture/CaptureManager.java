package com.chunkporter.forge.capture;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.chunkporter.core.cache.CacheInfo;
import com.chunkporter.core.cache.CacheRepositoryListener;
import com.chunkporter.core.cache.DiskCaptureRepository;
import com.chunkporter.core.capture.CaptureSink;
import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.DeltaKind;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.forge.config.ClientConfig;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SUpdateTileEntityPacket;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SUnloadChunkPacket;
import net.minecraft.network.play.server.SChunkDataPacket;
import net.minecraft.network.play.server.SMultiBlockChangePacket;
import net.minecraft.util.ResourceLocation;
import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntityType;
import net.minecraft.block.BlockState;
import net.minecraft.state.IProperty;
import net.minecraft.state.IStateHolder;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.dimension.DimensionType;
import org.apache.logging.log4j.Logger;

/**
 * Client-side capture coordinator: turns the chunk packets hooked by
 * {@code ChunkPacketCaptureMixin} into {@link CaptureSource}-keyed baselines and
 * deltas, then hands them to the active {@link CaptureSink}.
 *
 * <p>Identity:</p>
 * <ul>
 *   <li>{@code sourceId}: multiplayer = the address the client connected to
 *       ({@link ServerData#ip}, the {@code host:port} string, which survives
 *       reconnects and distinguishes servers); singleplayer = the integrated
 *       server's save-directory name.</li>
 *   <li>{@code dimensionId}: {@code ClientWorld.dimension().location()}, e.g.
 *       {@code minecraft:overworld}.</li>
 * </ul>
 *
 * <p>The {@link RegistrySnapshot} (numeric block-state and biome ids current at
 * receive time) is built once per level/RegistryAccess instance and shared by every
 * baseline captured against it, so packet recording stays cheap.</p>
 *
 * <p>Every entry point is defensive: a capture failure is logged once and never
 * propagates back into the vanilla packet handler.</p>
 */
public final class CaptureManager {

    private static final Logger LOGGER = LogManager.getLogger();
    private static final CaptureManager INSTANCE = new CaptureManager();

    private static final String UNMAPPED_BLOCK_STATE = "chunkporter:unmapped_block_state";
    private static final String UNMAPPED_BIOME = "chunkporter:unmapped_biome";
    private static final String UNKNOWN_SOURCE = "unknown";
    private static final String UNKNOWN_BLOCK_ENTITY = "chunkporter:unknown_block_entity";
    private static final String DEBUG_SINK_PROPERTY = "chunkporter.capture.debug";
    private static final String CACHE_DIR_PROPERTY = "chunkporter.cache.dir";

    /** Bridges the cache repository's survivability notifications into the log. */
    private static final CacheRepositoryListener CACHE_LISTENER = new CacheRepositoryListener() {
        @Override
        public void onLowDisk(long usableBytes) {
            LOGGER.warn("[chunkporter] usable space at the cache root is low ({} MiB left);"
                    + " recording continues, freeing space is advised", usableBytes >>> 20);
        }

        @Override
        public void onDegraded(String reason) {
            LOGGER.warn("[chunkporter] cache root is not writable ({});"
                    + " capturing in memory only for this session", reason);
        }

        @Override
        public void onWriteFailed(String description, Exception error) {
            LOGGER.error("[chunkporter] cache write failed for " + description, error);
        }

        @Override
        public void onCorruptEntrySkipped(String file, String reason) {
            LOGGER.warn("[chunkporter] skipping unreadable cache entry {} ({})", file, reason);
        }

        @Override
        public void onManifestUnreadable(String reason) {
            LOGGER.warn("[chunkporter] cache manifest is unreadable ({});"
                    + " rebuilding it from the cache directories", reason);
        }
    };

    private final AtomicLong sequence = new AtomicLong();
    private final Object deltaLock = new Object();
    private final ConcurrentHashMap<String, AtomicLong> generations = new ConcurrentHashMap<String, AtomicLong>();
    private final Set<String> reportedFailures = ConcurrentHashMap.newKeySet();

    private volatile CaptureSink sink;
    private volatile ClientWorld snapshotLevel;
    private volatile RegistrySnapshot snapshot;
    private volatile boolean announced;

    private CaptureManager() {
    }

    public static CaptureManager get() {
        return INSTANCE;
    }

    /** Starts a new capture session (world join). Safe to call repeatedly. */
    public void startSession() {
        synchronized (this) {
            // An active sink keeps its in-memory baselines: chunk packets can start
            // arriving just before the login event is posted, and throwing the sink
            // away would orphan the deltas that follow for already-recorded chunks.
            if (sink == null) {
                announced = false;
                // Only reset for a fresh session: a live sink keeps per-chunk delta sequences.
                sequence.set(0L);
            }
            snapshotLevel = null;
            snapshot = null;
            generations.clear();
        }
        LOGGER.info("[chunkporter] chunk capture armed");
    }

    /** Ends the current session (world leave). Files already written stay on disk. */
    public void endSession() {
        CaptureSink current;
        synchronized (this) {
            current = sink;
            sink = null;
            snapshotLevel = null;
            snapshot = null;
            announced = false;
        }
        if (current instanceof DiskCaptureRepository) {
            // Closing on session end is safest for file handles; the next session
            // opens a fresh repository over the same root and re-reads the entries.
            DiskCaptureRepository repository = (DiskCaptureRepository) current;
            long writes = repository.writes();
            Path root = repository.root();
            repository.close();
            LOGGER.info("[chunkporter] chunk capture disarmed; {} chunk documents written to {}",
                    writes, root);
        } else if (current instanceof DebugDumpSink) {
            LOGGER.info("[chunkporter] chunk capture disarmed; {} debug chunk documents written",
                    ((DebugDumpSink) current).writes());
        } else {
            LOGGER.info("[chunkporter] chunk capture disarmed");
        }
    }

    // ------------------------------------------------------------------ packets

    public void onLevelChunk(final ClientPlayNetHandler listener, final SChunkDataPacket packet) {
        guard("handleLevelChunk", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null) {
                    return;
                }
                CaptureSource source = source(level, listener);
                CaptureSink target = sink();
                if (source == null || target == null) {
                    return;
                }
                int x = packet.getX();
                int z = packet.getZ();
                if (!packet.isFullChunk()) {
                    // A partial chunk-data packet carries only the sections named by
                    // its mask; recording one as a baseline would replace the full
                    // capture with a fragment and clear its deltas. Block changes
                    // still arrive as SECTION_BLOCKS_UPDATE / BLOCK_UPDATE deltas.
                    return;
                }
                net.minecraft.network.PacketBuffer buffer = packet.getReadBuffer();
                byte[] body = new byte[buffer.readableBytes()];
                buffer.readBytes(body);
                net.minecraft.world.biome.BiomeContainer biomes = packet.getBiomes();
                int[] biomeIds = biomes != null ? biomes.writeBiomes() : null;
                // Prepend the section mask (4-byte big-endian) and append the
                // packet's biome ids (1024 big-endian ints): 1.15.2 keeps biomes in
                // a separate BiomeContainer field, so getReadBuffer() alone cannot
                // supply them, and the server writes only the sections named by the
                // mask.
                int mask = packet.getAvailableSections();
                int biomeBytes = biomeIds != null ? biomeIds.length * 4 : 0;
                byte[] rawSections = new byte[4 + body.length + biomeBytes];
                rawSections[0] = (byte) (mask >>> 24);
                rawSections[1] = (byte) (mask >>> 16);
                rawSections[2] = (byte) (mask >>> 8);
                rawSections[3] = (byte) mask;
                System.arraycopy(body, 0, rawSections, 4, body.length);
                for (int i = 0; biomeIds != null && i < biomeIds.length; i++) {
                    int id = biomeIds[i];
                    int at = 4 + body.length + i * 4;
                    rawSections[at] = (byte) (id >>> 24);
                    rawSections[at + 1] = (byte) (id >>> 16);
                    rawSections[at + 2] = (byte) (id >>> 8);
                    rawSections[at + 3] = (byte) id;
                }
                NbtCompound heightmaps = McNbt.convert(packet.getHeightmaps());
                final List<NbtCompound> blockEntities = new ArrayList<NbtCompound>();
                for (net.minecraft.nbt.CompoundNBT tag : packet.getBlockEntitiesTags()) {
                    blockEntities.add(McNbt.blockEntity(tag));
                }
                ChunkBaseline baseline = new ChunkBaseline(
                        x, z, System.currentTimeMillis(), rawSections, heightmaps, blockEntities,
                        snapshot(level), nextGeneration(source, x, z));
                target.onBaseline(source, baseline);
                announce(source);
            }
        });
    }

    public void onSectionBlocksUpdate(final ClientPlayNetHandler listener, final SMultiBlockChangePacket packet) {
        guard("handleChunkBlocksUpdate", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null) {
                    return;
                }
                CaptureSource source = source(level, listener);
                CaptureSink target = sink();
                if (source == null || target == null) {
                    return;
                }
                final NbtList updates = new NbtList();
                final int[] first = new int[2];
                final boolean[] seen = new boolean[1];
                for (SMultiBlockChangePacket.UpdateData update : packet.getUpdates()) {
                    BlockPos pos = update.getPos();
                    if (!seen[0]) {
                        first[0] = pos.getX();
                        first[1] = pos.getZ();
                        seen[0] = true;
                    }
                    updates.add(positionPayload(pos, update.getBlock()));
                }
                if (!seen[0]) {
                    return;
                }
                NbtCompound payload = new NbtCompound();
                payload.put("Updates", updates);
                deliverDelta(target, source, first[0] >> 4, first[1] >> 4,
                        DeltaKind.SECTION_BLOCKS_UPDATE, payload);
            }
        });
    }

    public void onBlockUpdate(final ClientPlayNetHandler listener, final SChangeBlockPacket packet) {
        guard("handleBlockUpdate", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null) {
                    return;
                }
                CaptureSource source = source(level, listener);
                CaptureSink target = sink();
                if (source == null || target == null) {
                    return;
                }
                BlockPos pos = packet.getPos();
                deliverDelta(target, source, pos.getX() >> 4, pos.getZ() >> 4,
                        DeltaKind.BLOCK_UPDATE, positionPayload(pos, packet.getBlockState()));
            }
        });
    }

    public void onBlockEntityData(final ClientPlayNetHandler listener, final SUpdateTileEntityPacket packet) {
        guard("handleBlockEntityData", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null) {
                    return;
                }
                CaptureSource source = source(level, listener);
                CaptureSink target = sink();
                if (source == null || target == null) {
                    return;
                }
                BlockPos pos = packet.getPos();
                // 1.15 tile-entity update packets carry an int render type, not a
                // registry object; the authoritative id string is inside the tag.
                String type = String.valueOf(packet.getType());
                NbtCompound payload = new NbtCompound();
                payload.put("X", new NbtInt(pos.getX()));
                payload.put("Y", new NbtInt(pos.getY()));
                payload.put("Z", new NbtInt(pos.getZ()));
                payload.put("Type", new NbtString(type));
                payload.put("Data", McNbt.convert(packet.getTag()));
                deliverDelta(target, source, pos.getX() >> 4, pos.getZ() >> 4,
                        DeltaKind.BLOCK_ENTITY_DATA, payload);
            }
        });
    }

    public void onForgetLevelChunk(final ClientPlayNetHandler listener, final SUnloadChunkPacket packet) {
        guard("handleForgetLevelChunk", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null) {
                    return;
                }
                CaptureSource source = source(level, listener);
                CaptureSink target = sink();
                if (source == null || target == null) {
                    return;
                }
                target.onChunkUnloaded(source, packet.getX(), packet.getZ());
            }
        });
    }

    // ----------------------------------------------------------------- internals

    private static NbtCompound positionPayload(BlockPos pos, BlockState state) {
        NbtCompound payload = new NbtCompound();
        payload.put("X", new NbtInt(pos.getX()));
        payload.put("Y", new NbtInt(pos.getY()));
        payload.put("Z", new NbtInt(pos.getZ()));
        payload.put("StateId", new NbtInt(stateId(state)));
        return payload;
    }

    private static int stateId(BlockState state) {
        return Block.getId(state);
    }

    private long nextGeneration(CaptureSource source, int x, int z) {
        String key = source.sourceId() + '\u0000' + source.dimensionId() + '\u0000' + x + '\u0000' + z;
        return generations.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
    }

    /**
     * Resolves the world identity for the current level.
     *
     * <p>Singleplayer is checked first: an integrated server also reports a
     * {@code ServerData} whose {@code ip} is the placeholder {@code "."}, so asking
     * for the current server first would label every singleplayer world the same.
     * The save-folder name is the only stable identity an integrated server exposes.
     * For multiplayer the connected {@code host:port} string is used because it is
     * stable across reconnects and unique per server.</p>
     */
    private static CaptureSource source(ClientWorld level, ClientPlayNetHandler listener) {
        // 1.15 has no ResourceKey'd dimensions; the registry name of the dimension
        // type is the stable per-dimension identity.
        ResourceLocation dimensionLocation = DimensionType.getName(level.dimension.getType());
        String dimension = dimensionLocation == null
                ? String.valueOf(level.dimension.getType().getId())
                : dimensionLocation.toString();
        Minecraft minecraft = Minecraft.getInstance();
        String sourceId = null;
        if (minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null) {
            // 1.15 integrated server: the save directory is the save-handler folder
            // of any loaded level (all levels share one save handler).
            net.minecraft.world.server.ServerWorld overworld = minecraft
                    .getSingleplayerServer().getLevel(DimensionType.OVERWORLD);
            if (overworld != null) {
                Path root = overworld.getLevelStorage().getFolder().toPath()
                        .toAbsolutePath().normalize();
                Path name = root.getFileName();
                if (name != null) {
                    sourceId = name.toString();
                }
            }
        }
        if (sourceId == null || sourceId.isEmpty()) {
            ServerData server = minecraft.getCurrentServer();
            if (server != null && server.ip != null && !server.ip.isEmpty()) {
                sourceId = canonicalHostPort(server.ip);
            }
        }
        if (sourceId == null || sourceId.isEmpty()) {
            // The first chunk packets of a join can arrive before Minecraft stores the
            // ServerData for the connection; the socket address is available already.
            sourceId = remoteAddress(listener);
        }
        if (sourceId == null || sourceId.isEmpty()) {
            sourceId = UNKNOWN_SOURCE;
        }
        return new CaptureSource(sourceId, dimension);
    }

    /**
     * Canonicalises a server address to {@code host:port} (default port 25565). The
     * address entered in the server list and the socket's remote address can differ
     * only by the implicit default port, and both must map to the same bucket.
     */
    private static String canonicalHostPort(String address) {
        if (address == null) {
            return null;
        }
        String value = address.trim();
        if (value.isEmpty()) {
            return null;
        }
        return hasExplicitPort(value) ? value : value + ":25565";
    }

    private static boolean hasExplicitPort(String value) {
        int colon = value.lastIndexOf(':');
        if (colon < 0 || colon == value.length() - 1) {
            return false;
        }
        for (int i = colon + 1; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        // A colon immediately before the last one means a bare IPv6 literal, not a port.
        return colon == 0 || value.charAt(colon - 1) != ':';
    }

        /** 1.15 dimension id string for the level's dimension type. */
    private static String dimId(ClientWorld level) {
        net.minecraft.util.ResourceLocation name =
                DimensionType.getName(level.dimension.getType());
        return name == null ? "unknown" : name.toString();
    }

    private static String remoteAddress(ClientPlayNetHandler listener) {
        NetworkManager connection = listener == null ? null : listener.getConnection();
        SocketAddress address = connection == null ? null : connection.getRemoteAddress();
        if (address instanceof InetSocketAddress) {
            InetSocketAddress inet = (InetSocketAddress) address;
            String host = inet.getHostString();
            return canonicalHostPort(host + ":" + inet.getPort());
        }
        return address == null ? null : address.toString();
    }

    /**
     * The active sink, created on first use. Default is the persistent disk cache at
     * {@code <gameDir>/chunkporter/cache} (T5); the T4 debug dump sink stays available
     * behind {@code -Dchunkporter.capture.debug=true}.
     */
    private CaptureSink sink() {
        CaptureSink current = sink;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (sink == null) {
                if (Boolean.getBoolean(DEBUG_SINK_PROPERTY)) {
                    Path root = new java.io.File(Minecraft.getInstance().gameDirectory,
                            "chunkporter/debug").toPath();
                    sink = new DebugDumpSink(root);
                } else {
                    sink = new DiskCaptureRepository(cacheRoot(), CACHE_LISTENER,
                            ClientConfig.lowDiskThresholdMiB() * 1024L * 1024L);
                }
            }
            return sink;
        }
    }

    /**
     * The persistent cache root. {@code -Dchunkporter.cache.dir=<path>} overrides
     * everything (tests and advanced users); otherwise the
     * {@code cacheDirectory} key of {@code chunkporter-client.toml} is used.
     * Relative values (the default {@code chunkporter/cache} and relative overrides
     * alike) resolve against the game directory, never the JVM's working directory.
     */
    private static Path cacheRoot() {
        String override = System.getProperty(CACHE_DIR_PROPERTY);
        if (override != null && !override.trim().isEmpty()) {
            java.io.File path = new java.io.File(override.trim());
            if (!path.isAbsolute()) {
                path = new java.io.File(Minecraft.getInstance().gameDirectory, override.trim());
            }
            return path.toPath();
        }
        String configured = ClientConfig.cacheDirectory();
        java.io.File path = new java.io.File(configured);
        if (!path.isAbsolute()) {
            path = new java.io.File(Minecraft.getInstance().gameDirectory, configured);
        }
        return path.toPath();
    }

    /**
     * Cache summary for {@code /chunkporter cache info}, or {@code null} when the
     * debug sink is active (the persistent cache is not being written then).
     */
    public CacheInfo cacheInfo() {
        CaptureSink target = sink();
        if (target instanceof DiskCaptureRepository) {
            return ((DiskCaptureRepository) target).info();
        }
        return null;
    }

    /** Clears the persistent cache ({@code /chunkporter cache clear}); debug mode: no-op. */
    public void clearCache() {
        CaptureSink target = sink();
        if (target instanceof DiskCaptureRepository) {
            ((DiskCaptureRepository) target).clear();
        }
    }

    /**
     * The capture identity of the current world, or {@code null} outside a world.
     * Resolved by the same {@code source(...)} logic the capture handlers use, so
     * an export reads exactly the bucket its chunk packets were written under.
     */
    public CaptureSource currentSource() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        return source(minecraft.level, minecraft.getConnection());
    }

    /**
     * The persistent cache repository in use, or {@code null} when the debug sink
     * is active (the persistent cache is not being written then). The export
     * pipeline reads recorded chunks through this instance.
     */
    public DiskCaptureRepository currentRepository() {
        CaptureSink target = sink();
        return target instanceof DiskCaptureRepository ? (DiskCaptureRepository) target : null;
    }

    private RegistrySnapshot snapshot(ClientWorld level) {
        RegistrySnapshot current = snapshot;
        // 1.15 has a single global registry pair: the identity check on the level
        // alone is enough (no per-world RegistryAccess objects exist).
        if (current != null && level == snapshotLevel) {
            return current;
        }
        synchronized (this) {
            if (snapshot != null && level == snapshotLevel) {
                return snapshot;
            }
            RegistrySnapshot built = buildSnapshot();
            snapshotLevel = level;
            snapshot = built;
            LOGGER.info("[chunkporter] registry snapshot {} ({} block states, {} biomes)",
                    built.hash().substring(0, 12), built.blockStateCount(), built.biomeCount());
            return built;
        }
    }

    private static RegistrySnapshot buildSnapshot() {
        Registry<Biome> biomes = Registry.BIOME;
        Map<Integer, String> biomeIds = new HashMap<Integer, String>();
        int maxBiomeId = -1;
        for (Biome biome : biomes) {
            int id = biomes.getId(biome);
            ResourceLocation key = biomes.getKey(biome);
            if (id < 0 || key == null) {
                continue;
            }
            biomeIds.put(Integer.valueOf(id), key.toString());
            if (id > maxBiomeId) {
                maxBiomeId = id;
            }
        }
        String[] biomeNames = new String[maxBiomeId + 1];
        for (int id = 0; id <= maxBiomeId; id++) {
            String name = biomeIds.get(Integer.valueOf(id));
            biomeNames[id] = name == null ? UNMAPPED_BIOME : name;
        }

        int stateCount = Block.BLOCK_STATE_REGISTRY.size();
        String[] blockNames = new String[stateCount];
        NbtCompound[] blockProperties = new NbtCompound[stateCount];
        for (int id = 0; id < stateCount; id++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state == null) {
                blockNames[id] = UNMAPPED_BLOCK_STATE;
                continue;
            }
            blockNames[id] = Registry.BLOCK.getKey(state.getBlock()).toString();
            Collection<Map.Entry<IProperty<?>, Comparable<?>>> values = state.getValues().entrySet();
            if (!values.isEmpty()) {
                NbtCompound properties = new NbtCompound();
                for (Map.Entry<IProperty<?>, Comparable<?>> entry : values) {
                    properties.put(entry.getKey().getName(),
                            new NbtString(propertyValue(entry.getKey(), entry.getValue())));
                }
                blockProperties[id] = properties;
            }
        }
        return RegistrySnapshot.of(blockNames, blockProperties, biomeNames);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propertyValue(IProperty property, Comparable value) {
        return IStateHolder.getName(property, value);
    }

    private void announce(CaptureSource source) {
        if (announced) {
            return;
        }
        announced = true;
        LOGGER.info("[chunkporter] recording chunk packets for {} / {}", source.sourceId(), source.dimensionId());
    }

    /**
     * Assigns the next delta sequence and delivers the delta under one lock.
     * The cache contract requires strictly increasing sequences per chunk; a gap
     * between assignment and delivery lets two capture threads interleave into an
     * out-of-order append that the repository then drops (F5).
     */
    private void deliverDelta(CaptureSink target, CaptureSource source, int chunkX,
            int chunkZ, DeltaKind kind, NbtCompound payload) {
        synchronized (deltaLock) {
            target.onDelta(source, chunkX, chunkZ,
                    new ChunkDelta(sequence.incrementAndGet(), kind, payload));
        }
    }

    private void guard(String where, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            if (reportedFailures.add(where)) {
                LOGGER.error("[chunkporter] capture failed in " + where
                        + " (further failures at this hook are suppressed)", t);
            }
        }
    }
}
