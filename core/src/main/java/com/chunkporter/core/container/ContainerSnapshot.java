package com.chunkporter.core.container;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtCompound;

/**
 * The observed content of one container menu, bound to the chunk-baseline
 * {@code generation} it was captured under.
 *
 * <p>Every slot entry stores the {@code containerSlot} index <em>inside the
 * block entity's own container</em> (the index used by the {@code Items} list
 * of its saved NBT), not the menu-slot index, together with the saved-item
 * NBT of the observed {@code ItemStack}. Slots owned by the player inventory
 * are never part of a snapshot (see {@link SlotFilter}).</p>
 *
 * <p>{@code generation} is the baseline generation of the chunk containing
 * the block entity at capture time. A snapshot is only trustworthy while that
 * generation is still the chunk's current baseline; {@link ContainerMarks}
 * invalidates it as soon as a newer baseline arrives.</p>
 *
 * <p>{@code complete} is true only for snapshots taken from a full container
 * content packet ({@code ClientboundContainerSetContentPacket}); snapshots
 * assembled from individual slot updates carry only partial content and must
 * never be treated as a full sync.</p>
 */
public final class ContainerSnapshot {

    /** One block-entity-owned container slot and the item observed in it. */
    public static final class SlotEntry {

        private final int containerSlot;
        private final NbtCompound item;

        public SlotEntry(int containerSlot, NbtCompound item) {
            Objects.requireNonNull(item, "item");
            this.containerSlot = containerSlot;
            this.item = item;
        }

        /** The slot index inside the block entity's container ({@code Items} index). */
        public int containerSlot() {
            return containerSlot;
        }

        /** The saved-item NBT of the observed stack (vanilla format: {@code id}, {@code Count}, {@code tag}). */
        public NbtCompound item() {
            return item;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof SlotEntry)) {
                return false;
            }
            SlotEntry other = (SlotEntry) o;
            return containerSlot == other.containerSlot && item.equals(other.item);
        }

        @Override
        public int hashCode() {
            return 31 * containerSlot + item.hashCode();
        }

        @Override
        public String toString() {
            return "Slot(" + containerSlot + ")=" + item;
        }
    }

    private final CaptureSource source;
    private final int x;
    private final int y;
    private final int z;
    private final boolean positionKnown;
    private final int menuId;
    private final long capturedAtMillis;
    private final long generation;
    private final boolean complete;
    private final List<SlotEntry> slots;

    public ContainerSnapshot(CaptureSource source, int x, int y, int z, boolean positionKnown,
                             int menuId, long capturedAtMillis, long generation,
                             boolean complete, List<SlotEntry> slots) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(slots, "slots");
        this.source = source;
        this.x = x;
        this.y = y;
        this.z = z;
        this.positionKnown = positionKnown;
        this.menuId = menuId;
        this.capturedAtMillis = capturedAtMillis;
        this.generation = generation;
        this.complete = complete;
        this.slots = Collections.unmodifiableList(new ArrayList<SlotEntry>(slots));
    }

    /** Snapshot of a container at a known block position, bound to a baseline generation. */
    public static ContainerSnapshot at(CaptureSource source, int x, int y, int z,
                                       int menuId, long capturedAtMillis, long generation,
                                       boolean complete, List<SlotEntry> slots) {
        return new ContainerSnapshot(source, x, y, z, true, menuId, capturedAtMillis, generation, complete, slots);
    }

    /**
     * Snapshot of a menu whose block position could not be established. It can
     * never be merged into block-entity NBT; it is kept only as a timestamped
     * reference (non-strict mode hint). {@code generation} is meaningless
     * without a position and is fixed at 0.
     */
    public static ContainerSnapshot positionUnknown(CaptureSource source,
                                                    int menuId, long capturedAtMillis,
                                                    boolean complete, List<SlotEntry> slots) {
        return new ContainerSnapshot(source, 0, 0, 0, false, menuId, capturedAtMillis, 0L, complete, slots);
    }

    public CaptureSource source() {
        return source;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public boolean positionKnown() {
        return positionKnown;
    }

    public int menuId() {
        return menuId;
    }

    /** Observation time; for patched snapshots this is the time of the last slot update. */
    public long capturedAtMillis() {
        return capturedAtMillis;
    }

    /** The baseline generation of the owning chunk at capture time (0 when position unknown). */
    public long generation() {
        return generation;
    }

    /** True when the snapshot holds the full content of the block-entity-owned slots. */
    public boolean complete() {
        return complete;
    }

    public List<SlotEntry> slots() {
        return slots;
    }

    /** Chunk-x of the block entity ({@code x >> 4}). */
    public int chunkX() {
        return x >> 4;
    }

    /** Chunk-z of the block entity ({@code z >> 4}). */
    public int chunkZ() {
        return z >> 4;
    }

    /** The saved-item NBT observed in the given container slot, or {@code null}. */
    public NbtCompound itemFor(int containerSlot) {
        for (SlotEntry entry : slots) {
            if (entry.containerSlot() == containerSlot) {
                return entry.item();
            }
        }
        return null;
    }

    /**
     * Returns a copy of this snapshot with the given container slot replaced
     * (or appended when absent) and the observation time advanced. Slot
     * updates never change {@code complete}: a partial snapshot stays partial,
     * a full snapshot stays full.
     */
    public ContainerSnapshot withSlot(int containerSlot, NbtCompound item, long updateTimeMillis) {
        Objects.requireNonNull(item, "item");
        List<SlotEntry> updated = new ArrayList<SlotEntry>(slots.size() + 1);
        for (SlotEntry entry : slots) {
            if (entry.containerSlot() != containerSlot) {
                updated.add(entry);
            }
        }
        updated.add(new SlotEntry(containerSlot, item));
        return new ContainerSnapshot(source, x, y, z, positionKnown, menuId,
                updateTimeMillis, generation, complete, updated);
    }

    @Override
    public String toString() {
        return "ContainerSnapshot(" + source + ", [" + x + ", " + y + ", " + z + "]"
                + (positionKnown ? "" : " positionUnknown")
                + ", menu=" + menuId + ", generation=" + generation
                + ", complete=" + complete + ", slots=" + slots.size() + ")";
    }
}
