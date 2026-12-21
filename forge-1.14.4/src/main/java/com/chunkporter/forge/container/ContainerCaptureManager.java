package com.chunkporter.forge.container;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.container.ContainerMarks;
import com.chunkporter.core.container.ContainerSnapshot;
import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.container.SlotFilter;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.forge.capture.McNbt;
import com.chunkporter.forge.mixin.CompoundContainerAccessor;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.network.play.ClientPlayNetHandler;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.math.BlockPos;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SUpdateTileEntityPacket;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SCloseWindowPacket;
import net.minecraft.network.play.server.SWindowItemsPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.network.play.server.SChunkDataPacket;
import net.minecraft.network.play.server.SOpenWindowPacket;
import net.minecraft.network.play.server.SMultiBlockChangePacket;
import net.minecraft.inventory.DoubleSidedInventory;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.container.Container;
import net.minecraft.inventory.container.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.tileentity.TileEntity;
import org.apache.logging.log4j.Logger;

/**
 * Client-side container content capture: turns the container packets hooked by
 * {@code ContainerCaptureMixin} plus the block-interaction event into
 * generation-bound {@link ContainerSnapshot}s and "synced" marks held by a
 * {@link ContainerMarks} store.
 *
 * <p>Position association: {@code SOpenWindowPacket} carries only a
 * menu id, never coordinates, so the last right-clicked block position
 * (tracked from Forge's {@code PlayerInteractEvent.RightClickBlock}) is
 * consumed by the next {@code handleOpenScreen}. When no position is known the
 * capture is recorded as position-unknown first-class evidence — a position is
 * never guessed.</p>
 *
 * <p>Slot mapping: only menu slots owned by the block entity are captured
 * ({@link SlotFilter} excludes the player inventory). The recorded slot index
 * is the index inside the block entity's own container — for double chests the
 * compound container is resolved back to the clicked half via
 * {@link CompoundContainerAccessor}, slots of the other half are skipped.</p>
 *
 * <p>Item stacks are read from the packets, not from the live menu, so no
 * torn reads are possible; only the menu's fixed slot layout is read from the
 * open menu.</p>
 *
 * <p>Invalidation is eager and the same defensive policy as the chunk capture
 * applies: every hook is wrapped so a capture failure is logged once and never
 * propagates into the vanilla packet handler.</p>
 */
public final class ContainerCaptureManager {

    private static final Logger LOGGER = LogManager.getLogger();
    private static final ContainerCaptureManager INSTANCE = new ContainerCaptureManager();

    private static final String UNKNOWN_SOURCE = "unknown";

    /**
     * Vanilla 1.20.1 block-entity types that open a menu. Their contents are
     * omitted from chunk packets, so without opening them the client knows
     * nothing — every unopened instance must be listed by the preflight.
     */
    private static final Set<String> MENU_CAPABLE_TYPES = new HashSet<String>(Arrays.asList(
            "minecraft:furnace", "minecraft:chest", "minecraft:trapped_chest",
            "minecraft:dispenser", "minecraft:dropper", "minecraft:hopper",
            "minecraft:brewing_stand", "minecraft:beacon", "minecraft:barrel",
            "minecraft:smoker", "minecraft:blast_furnace", "minecraft:lectern",
            "minecraft:chiseled_bookshelf", "minecraft:shulker_box",
            "minecraft:white_shulker_box", "minecraft:orange_shulker_box",
            "minecraft:magenta_shulker_box", "minecraft:light_blue_shulker_box",
            "minecraft:yellow_shulker_box", "minecraft:lime_shulker_box",
            "minecraft:pink_shulker_box", "minecraft:gray_shulker_box",
            "minecraft:light_gray_shulker_box", "minecraft:cyan_shulker_box",
            "minecraft:purple_shulker_box", "minecraft:blue_shulker_box",
            "minecraft:brown_shulker_box", "minecraft:green_shulker_box",
            "minecraft:red_shulker_box", "minecraft:black_shulker_box"));

    /**
     * Vanilla 1.20.1 block-entity types with no client-relevant content: no
     * menu, and nothing item-like in their NBT (or their items — campfires,
     * jukeboxes, lecterns, chiseled bookshelves — already arrive in their
     * update NBT, which the preflight detects structurally). When such a type
     * still carries item-like fields the observed data wins and the entity is
     * listed anyway.
     */
    private static final Set<String> CONTENT_FREE_TYPES = new HashSet<String>(Arrays.asList(
            "minecraft:sign", "minecraft:hanging_sign", "minecraft:skull",
            "minecraft:banner", "minecraft:bed", "minecraft:flower_pot",
            "minecraft:bell", "minecraft:spawner", "minecraft:piston",
            "minecraft:moving_piston", "minecraft:end_gateway", "minecraft:conduit",
            "minecraft:sculk_sensor", "minecraft:sculk_catalyst", "minecraft:sculk_shrieker",
            "minecraft:command_block", "minecraft:chain_command_block",
            "minecraft:repeating_command_block", "minecraft:structure_block",
            "minecraft:comparator", "minecraft:daylight_detector", "minecraft:enchanting_table",
            "minecraft:ender_chest", "minecraft:beehive", "minecraft:campfire"));

    private static final class PendingInteraction {
        private final BlockPos pos;

        PendingInteraction(BlockPos pos) {
            this.pos = pos;
        }
    }

    /** Menu-id binding established on {@code handleOpenScreen}, consumed while the menu is open. */
    private static final class MenuBinding {
        private final BlockPos pos;

        MenuBinding(BlockPos pos) {
            this.pos = pos;
        }
    }

    private final AtomicReference<PendingInteraction> pendingInteraction = new AtomicReference<PendingInteraction>();
    private final ConcurrentHashMap<Integer, MenuBinding> openMenus = new ConcurrentHashMap<Integer, MenuBinding>();
    private final ConcurrentHashMap<String, AtomicLong> generations = new ConcurrentHashMap<String, AtomicLong>();
    private final Set<String> reportedFailures = ConcurrentHashMap.newKeySet();

    private final ContainerMarks marks = new ContainerMarks();

    private ContainerCaptureManager() {
    }

    public static ContainerCaptureManager get() {
        return INSTANCE;
    }

    // ---------------------------------------------------------------- session

    /** Starts a new capture session (world join). Clears every mark: a session change invalidates all of them. */
    public void startSession() {
        pendingInteraction.set(null);
        openMenus.clear();
        generations.clear();
        marks.clearAll();
        LOGGER.info("[chunkporter] container capture armed");
    }

    /** Ends the session (world leave). In-memory marks do not survive a session. */
    public void endSession() {
        pendingInteraction.set(null);
        openMenus.clear();
        generations.clear();
        marks.clearAll();
        LOGGER.info("[chunkporter] container capture disarmed");
    }

    // ------------------------------------------------------------- interaction

    /** Records the last right-clicked block (render thread, Forge event bus). */
    public void onRightClickBlock(World level, BlockPos pos) {
        if (!(level instanceof ClientWorld)) {
            return;
        }
        guard("rightClickBlock", new Runnable() {
            @Override
            public void run() {
                pendingInteraction.set(new PendingInteraction(new BlockPos(pos)));
            }
        });
    }

    // ---------------------------------------------------------------- packets

    /**
     * Binds the opening menu id to the last right-clicked block position.
     * {@code SOpenWindowPacket} carries no coordinates, so the
     * association must come from the client-side interaction; the pending
     * position is consumed one-shot. No position known → the menu stays
     * unbound and later content is recorded as position-unknown.
     */
    public void onOpenScreen(final ClientPlayNetHandler listener, final SOpenWindowPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleOpenScreen", new Runnable() {
            @Override
            public void run() {
                int menuId = packet.getContainerId();
                if (menuId <= 0) {
                    // 0 is the player's own inventory menu, never a block entity
                    return;
                }
                PendingInteraction pending = pendingInteraction.getAndSet(null);
                openMenus.put(Integer.valueOf(menuId), new MenuBinding(pending == null ? null : pending.pos));
            }
        });
    }

    /**
     * Full content sync: collects the block-entity-owned slots of the open
     * menu, converts every observed stack with {@code ItemStack#save}, and
     * records a complete snapshot bound to the current baseline generation of
     * the owning chunk.
     */
    public void onContainerContent(final ClientPlayNetHandler listener, final SWindowItemsPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleContainerContent", new Runnable() {
            @Override
            public void run() {
                int menuId = packet.getContainerId();
                if (menuId <= 0) {
                    return;
                }
                ClientWorld level = Minecraft.getInstance().level;
                final CaptureSource source = source(level, listener);
                if (source == null) {
                    return;
                }
                ClientPlayerEntity player = Minecraft.getInstance().player;
                Container menu = player == null ? null : player.containerMenu;
                if (menu == null || menu.containerId != menuId) {
                    // menu not open/tracked here: no slot layout, nothing verifiable
                    return;
                }
                MenuBinding binding = openMenus.get(Integer.valueOf(menuId));
                BlockPos pos = binding == null ? null : binding.pos;

                List<ItemStack> items = packet.getItems();
                List<Slot> slots = menu.slots;
                List<Integer> ownedSlots = SlotFilter.blockEntitySlots(
                        slots.size(), i -> slots.get(i).container == player.inventory);

                List<ContainerSnapshot.SlotEntry> entries = new ArrayList<ContainerSnapshot.SlotEntry>();
                for (Integer menuSlot : ownedSlots) {
                    int slotIndex = menuSlot.intValue();
                    ItemStack stack = slotIndex < items.size() ? items.get(slotIndex) : ItemStack.EMPTY;
                    Integer containerSlot = resolveContainerSlot(slots.get(slotIndex), pos);
                    if (containerSlot == null) {
                        continue; // slot belongs to another block entity (double chest's other half)
                    }
                    entries.add(new ContainerSnapshot.SlotEntry(containerSlot.intValue(),
                            McNbt.convert(stack.save(new CompoundNBT()))));
                }

                if (pos == null) {
                    marks.record(ContainerSnapshot.positionUnknown(source, menuId,
                            System.currentTimeMillis(), true, entries));
                } else {
                    marks.record(ContainerSnapshot.at(source, pos.getX(), pos.getY(), pos.getZ(), menuId,
                            System.currentTimeMillis(), generationFor(source, pos.getX() >> 4, pos.getZ() >> 4),
                            true, entries));
                }
            }
        });
    }

    /**
     * Live slot update while the menu is open: patches the affected slot of an
     * existing valid snapshot. Stale or absent snapshots are not resurrected.
     */
    public void onContainerSetSlot(final ClientPlayNetHandler listener, final SSetSlotPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleContainerSetSlot", new Runnable() {
            @Override
            public void run() {
                int menuId = packet.getContainerId();
                if (menuId <= 0) {
                    return;
                }
                MenuBinding binding = openMenus.get(Integer.valueOf(menuId));
                if (binding == null || binding.pos == null) {
                    return;
                }
                ClientWorld level = Minecraft.getInstance().level;
                final CaptureSource source = source(level, listener);
                if (source == null) {
                    return;
                }
                ClientPlayerEntity player = Minecraft.getInstance().player;
                Container menu = player == null ? null : player.containerMenu;
                if (menu == null || menu.containerId != menuId) {
                    return;
                }
                int menuSlot = packet.getSlot();
                if (menuSlot < 0 || menuSlot >= menu.slots.size()) {
                    return;
                }
                Slot slot = menu.slots.get(menuSlot);
                if (slot.container == player.inventory) {
                    return; // player-owned slot, not block-entity content
                }
                Integer containerSlot = resolveContainerSlot(slot, binding.pos);
                if (containerSlot == null) {
                    return;
                }
                marks.applySlotUpdate(source, binding.pos.getX(), binding.pos.getY(), binding.pos.getZ(),
                        containerSlot.intValue(), McNbt.convert(packet.getItem().save(new CompoundNBT())),
                        System.currentTimeMillis());
            }
        });
    }

    /**
     * The server closed the menu: stop tracking it. The last observed content
     * remains the best available truth for the mark — a close is not an
     * invalidation (that is what the baseline-generation, block-change,
     * block-entity-delta and session rules are for).
     */
    public void onContainerClose(final SCloseWindowPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleContainerClose", new Runnable() {
            @Override
            public void run() {
                // 1.14.4 SCloseWindowPacket keeps its id private (no getter); the
                // close always targets the currently open menu, so read the id off
                // the client's open menu (this runs at HEAD, before vanilla resets
                // it to the player's own inventory menu).
                ClientPlayerEntity player = Minecraft.getInstance().player;
                net.minecraft.inventory.container.Container menu =
                        player == null ? null : player.containerMenu;
                if (menu != null) {
                    openMenus.remove(Integer.valueOf(menu.containerId));
                }
            }
        });
    }

    // ------------------------------------------------- invalidation packets

    /** A new full chunk packet replaces the baseline: snapshots of that chunk captured under an older generation die. */
    public void onLevelChunk(final ClientPlayNetHandler listener, final SChunkDataPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleLevelChunkWithLight", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                CaptureSource source = source(level, listener);
                if (source == null) {
                    return;
                }
                int chunkX = packet.getX();
                int chunkZ = packet.getZ();
                long newGeneration = generationKey(source, chunkX, chunkZ).incrementAndGet();
                marks.invalidateChunk(source, chunkX, chunkZ, newGeneration);
            }
        });
    }

    /** A block change at a position invalidates the container mark there (the container may have been replaced). */
    public void onBlockUpdate(final ClientPlayNetHandler listener, final SChangeBlockPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleBlockUpdate", new Runnable() {
            @Override
            public void run() {
                BlockPos pos = packet.getPos();
                ClientWorld level = Minecraft.getInstance().level;
                if (level == null || !level.getBlockState(pos).equals(packet.getBlockState())) {
                    invalidatePosition(listener, pos);
                }
            }
        });
    }

    /** Every block change of a section batch invalidates the marks at those positions. */
    public void onSectionBlocksUpdate(final ClientPlayNetHandler listener, final SMultiBlockChangePacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleChunkBlocksUpdate", new Runnable() {
            @Override
            public void run() {
                ClientWorld level = Minecraft.getInstance().level;
                for (SMultiBlockChangePacket.UpdateData update : packet.getUpdates()) {
                    BlockPos pos = update.getPos();
                    if (level == null || !level.getBlockState(pos).equals(update.getBlock())) {
                        invalidatePosition(listener, pos);
                    }
                }
            }
        });
    }

    /** A block-entity data delta may carry changed container content: invalidate the mark at that position. */
    public void onBlockEntityData(final ClientPlayNetHandler listener, final SUpdateTileEntityPacket packet) {
        if (!onClientThread()) {
            return;
        }
        guard("handleBlockEntityData", new Runnable() {
            @Override
            public void run() {
                invalidatePosition(listener, packet.getPos());
            }
        });
    }

    private void invalidatePosition(ClientPlayNetHandler listener, BlockPos pos) {
        ClientWorld level = Minecraft.getInstance().level;
        CaptureSource source = source(level, listener);
        if (source == null) {
            return;
        }
        marks.invalidateAt(source, pos.getX(), pos.getY(), pos.getZ());
    }

    // ------------------------------------------------------------- public API

    /**
     * The still-valid (synced) snapshot of the container at the given position
     * in the current world, or {@code null}. This — plus
     * {@link #preflightUnsynced(List)} — is the API the export pipeline (T10)
     * calls; the {@code Items} merge is done by the export, not here.
     */
    public ContainerSnapshot snapshotFor(int x, int y, int z) {
        CaptureSource source = currentSource();
        return source == null ? null : marks.snapshotFor(source, x, y, z);
    }

    /** The most recent snapshot at the position (valid or stale) — a timestamped reference for non-strict hints. */
    public ContainerSnapshot latestSnapshotFor(int x, int y, int z) {
        CaptureSource source = currentSource();
        return source == null ? null : marks.latestSnapshot(source, x, y, z);
    }

    /** The sync state of the container at the given position in the current world. */
    public ContainerMarks.State stateFor(int x, int y, int z) {
        CaptureSource source = currentSource();
        return source == null ? ContainerMarks.State.NOT_SYNCED : marks.state(source, x, y, z);
    }

    /**
     * The preflight listing for one chunk's block entities (1.18-style
     * compounds with world-absolute {@code x}/{@code y}/{@code z} and an
     * {@code id}): the possibly content-bearing, not synced ones. Requires an
     * in-world context (the source identity comes from the current level);
     * returns an empty list and logs once when there is none.
     */
    public List<PreflightRules.PreflightEntry> preflightUnsynced(List<NbtCompound> blockEntities) {
        CaptureSource source = currentSource();
        if (source == null) {
            if (reportedFailures.add("preflightNoLevel")) {
                LOGGER.error("[chunkporter] preflight asked outside a world context; returning no listings");
            }
            return new ArrayList<PreflightRules.PreflightEntry>();
        }
        return PreflightRules.listUnsynced(source, blockEntities, marks, MENU_CAPABLE_TYPES, CONTENT_FREE_TYPES);
    }

    /** Snapshots of menus whose position could not be established (never merged, reference only). */
    public List<ContainerSnapshot> positionUnknownSnapshots() {
        CaptureSource source = currentSource();
        return source == null
                ? new ArrayList<ContainerSnapshot>()
                : marks.positionUnknownSnapshots(source);
    }

    // -------------------------------------------------------------- internals

    /**
     * Maps a menu slot to its index inside the block entity's own container
     * (the {@code Items} index of its saved NBT).
     *
     * <p>Double chests back their menu with a {@link DoubleSidedInventory} over
     * both halves; the clicked block entity is resolved to the half it is, and
     * slots of the other half return {@code null} (skipped — they belong to a
     * position this snapshot must not claim).</p>
     */
    private static Integer resolveContainerSlot(Slot slot, BlockPos pos) {
        int raw = slot.getSlotIndex();
        if (pos == null) {
            // position-unknown captures keep the raw index as reference data
            return Integer.valueOf(raw);
        }
        net.minecraft.inventory.IInventory container = slot.container;
        if (!(container instanceof DoubleSidedInventory)) {
            return Integer.valueOf(raw);
        }
        ClientWorld level = Minecraft.getInstance().level;
        TileEntity blockEntity = level == null ? null : level.getBlockEntity(pos);
        if (!(blockEntity instanceof net.minecraft.inventory.IInventory)) {
            return Integer.valueOf(raw);
        }
        CompoundContainerAccessor compound = (CompoundContainerAccessor) container;
        net.minecraft.inventory.IInventory clicked = (net.minecraft.inventory.IInventory) blockEntity;
        if (compound.chunkporter$container1() == clicked) {
            return Integer.valueOf(raw);
        }
        if (compound.chunkporter$container2() == clicked) {
            return Integer.valueOf(raw - compound.chunkporter$container1().getContainerSize());
        }
        // the clicked block entity is not part of this container — never guess
        return null;
    }

    /** Current baseline generation of a chunk (0 when no full packet arrived for it yet this session). */
    private long generationFor(CaptureSource source, int chunkX, int chunkZ) {
        AtomicLong counter = generations.get(generationKeyString(source, chunkX, chunkZ));
        return counter == null ? 0L : counter.get();
    }

    private AtomicLong generationKey(CaptureSource source, int chunkX, int chunkZ) {
        return generations.computeIfAbsent(generationKeyString(source, chunkX, chunkZ), k -> new AtomicLong());
    }

    private static String generationKeyString(CaptureSource source, int chunkX, int chunkZ) {
        return source.sourceId() + '\u0000' + source.dimensionId() + '\u0000' + chunkX + '\u0000' + chunkZ;
    }

    private CaptureSource currentSource() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        return source(minecraft.level, minecraft.getConnection());
    }

    /**
     * Resolves the world identity for the current level.
     *
     * <p>Mirrors {@code CaptureManager#source} (singleplayer save-directory
     * name first, then the connected {@code host:port}, then the socket's
     * remote address) so container marks are keyed by exactly the same
     * identity as chunk baselines. The logic is duplicated rather than shared
     * because the chunk capture coordinator is owned by a parallel task;
     * unify when both have landed.</p>
     */
    private static CaptureSource source(ClientWorld level, ClientPlayNetHandler listener) {
        if (level == null) {
            return null;
        }
        String dimension = dimId(level);
        Minecraft minecraft = Minecraft.getInstance();
        String sourceId = null;
        if (minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null) {
            net.minecraft.world.server.ServerWorld overworld = minecraft
                    .getSingleplayerServer().getLevel(DimensionType.OVERWORLD);
            Path root = overworld == null ? null
                    : overworld.getLevelStorage().getFolder().toPath().toAbsolutePath().normalize();
            Path name = root.getFileName();
            if (name != null) {
                sourceId = name.toString();
            }
        }
        if (sourceId == null || sourceId.isEmpty()) {
            ServerData server = minecraft.getCurrentServer();
            if (server != null && server.ip != null && !server.ip.isEmpty()) {
                sourceId = canonicalHostPort(server.ip);
            }
        }
        if (sourceId == null || sourceId.isEmpty()) {
            sourceId = remoteAddress(listener);
        }
        if (sourceId == null || sourceId.isEmpty()) {
            sourceId = UNKNOWN_SOURCE;
        }
        return new CaptureSource(sourceId, dimension);
    }

    /** Canonicalises a server address to {@code host:port} (default port 25565), as {@code CaptureManager} does. */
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
        return colon == 0 || value.charAt(colon - 1) != ':';
    }

        /** 1.14 dimension id string for the level's dimension type. */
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
            return canonicalHostPort(inet.getHostString() + ":" + inet.getPort());
        }
        return address == null ? null : address.toString();
    }

    /** Packet handlers run once on the network thread and again on the render thread
     * after {@code PacketUtils.ensureRunningOnSameThread} re-dispatches the packet.
     * Only the render-thread pass actually applies it, so the hooks act only there.
     */
    private static boolean onClientThread() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft != null && minecraft.isSameThread();
    }

    private void guard(String where, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            if (reportedFailures.add(where)) {
                LOGGER.error("[chunkporter] container capture failed in " + where
                        + " (further failures at this hook are suppressed)", t);
            }
        }
    }
}
