package com.chunkporter.core.container;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.chunkporter.core.capture.CaptureSource;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtType;

/**
 * The export preflight predicate: given the block entities of a chunk and
 * their NBT, decide which are <em>possibly content-bearing and not synced</em>
 * — the containers whose contents the client cannot vouch for.
 *
 * <p>Design rule: rather list too many than miss one. A block entity is
 * listed ({@link Decision#NOT_SYNCED} or {@link Decision#UNVERIFIABLE}) when:</p>
 * <ol>
 *   <li><b>(a)</b> its type has a menu (menu provider / registered menu) —
 *       servers omit container contents from chunk packets, so without
 *       opening it the client knows nothing; or</li>
 *   <li><b>(b)</b> its update NBT carries item-like fields (an
 *       {@code Items}-shaped list or a known single-item field); or</li>
 *   <li><b>(c)</b> it is an unknown (modded) type whose content cannot be
 *       verified at all — listed as {@link Decision#UNVERIFIABLE}.</li>
 * </ol>
 *
 * <p>Block entities with neither a menu nor any item-like data are not
 * listed: their content is either nonexistent or inherently unreachable from
 * the client, so the preflight cannot lose anything by omitting them. This
 * boundary — including the full per-deision reasoning — is recorded in
 * {@code docs/fidelity.md} (maintained by a parallel task).</p>
 *
 * <p>Which type ids are "menu-capable" and which are known "content-free"
 * depends on the game version's registry, so both sets are supplied by the
 * loader side; this class only holds the Minecraft-free decision logic.</p>
 */
public final class PreflightRules {

    /** Outcome of classifying one block entity. */
    public enum Decision {
        /** Opened and still synced under the current baseline — nothing to list. */
        SYNCED,
        /** Content-bearing and not synced — listed. */
        NOT_SYNCED,
        /** Unknown/modded block entity whose content cannot be verified — listed with a warning. */
        UNVERIFIABLE,
        /** Neither a menu nor item-like data — not content the preflight can miss. */
        NOT_CONTENT_BEARING
    }

    /** A listed block entity: where it is, what type, and why it was listed. */
    public static final class PreflightEntry {

        private final int x;
        private final int y;
        private final int z;
        private final String blockEntityTypeId;
        private final Decision decision;

        PreflightEntry(int x, int y, int z, String blockEntityTypeId, Decision decision) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.blockEntityTypeId = blockEntityTypeId;
            this.decision = decision;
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

        /** The block entity type id, or {@code null} when the NBT carried none. */
        public String blockEntityTypeId() {
            return blockEntityTypeId;
        }

        public Decision decision() {
            return decision;
        }

        @Override
        public String toString() {
            return "[" + x + ", " + y + ", " + z + "] " + blockEntityTypeId + " -> " + decision;
        }
    }

    /**
     * Field names that carry item content in vanilla block-entity NBT even
     * though they are not lists ({@code RecordItem} on jukeboxes,
     * {@code Book} on lecterns). List-typed item fields ({@code Items},
     * {@code Slots}) are also covered structurally below.
     */
    private static final Set<String> KNOWN_ITEM_FIELD_NAMES =
            new HashSet<String>(Arrays.asList("Items", "Slots", "RecordItem", "Book"));

    private PreflightRules() {
    }

    /**
     * Classifies one block entity.
     *
     * @param blockEntityTypeId namespaced type id ({@code "minecraft:chest"}),
     *                          or {@code null}/absent when unknown
     * @param nbt               the block entity's NBT compound (from the chunk
     *                          baseline, possibly with deltas replayed)
     * @param syncState         the container mark at its position
     * @param menuCapableTypes  type ids known to have a menu
     * @param contentFreeTypes  type ids known to hold no client-relevant content
     */
    public static Decision classify(String blockEntityTypeId, NbtCompound nbt,
                                    ContainerMarks.State syncState,
                                    Set<String> menuCapableTypes, Set<String> contentFreeTypes) {
        Objects.requireNonNull(syncState, "syncState");
        Objects.requireNonNull(menuCapableTypes, "menuCapableTypes");
        Objects.requireNonNull(contentFreeTypes, "contentFreeTypes");
        if (syncState == ContainerMarks.State.SYNCED) {
            return Decision.SYNCED;
        }
        // Observed data wins over type lists: item-like fields in hand mean the
        // entity can hold content, so it is listed however it is typed.
        if (nbt != null && carriesItemLikeFields(nbt)) {
            return Decision.NOT_SYNCED;
        }
        if (blockEntityTypeId != null && menuCapableTypes.contains(blockEntityTypeId)) {
            return Decision.NOT_SYNCED;
        }
        if (blockEntityTypeId != null && contentFreeTypes.contains(blockEntityTypeId)) {
            return Decision.NOT_CONTENT_BEARING;
        }
        // Unknown (modded or unidentifiable) type: content cannot be verified.
        return Decision.UNVERIFIABLE;
    }

    /**
     * Applies the classification over one chunk's block entities and returns
     * the ones that must be listed (NOT_SYNCED or UNVERIFIABLE), in input
     * order.
     *
     * <p>Block-entity compounds without {@code x}/{@code y}/{@code z} ints
     * cannot be addressed and are skipped; the capture layer guarantees
     * world-absolute coordinates in every baseline compound.</p>
     */
    public static List<PreflightEntry> listUnsynced(CaptureSource source,
                                                    List<NbtCompound> blockEntities,
                                                    ContainerMarks marks,
                                                    Set<String> menuCapableTypes,
                                                    Set<String> contentFreeTypes) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(marks, "marks");
        List<PreflightEntry> listed = new ArrayList<PreflightEntry>();
        if (blockEntities == null) {
            return listed;
        }
        for (NbtCompound blockEntity : blockEntities) {
            if (blockEntity == null) {
                continue;
            }
            Integer x = intOrNull(blockEntity, "x");
            Integer y = intOrNull(blockEntity, "y");
            Integer z = intOrNull(blockEntity, "z");
            if (x == null || y == null || z == null) {
                continue;
            }
            String typeId = blockEntity.getString("id");
            Decision decision = classify(typeId, blockEntity,
                    marks.state(source, x.intValue(), y.intValue(), z.intValue()),
                    menuCapableTypes, contentFreeTypes);
            if (decision == Decision.NOT_SYNCED || decision == Decision.UNVERIFIABLE) {
                listed.add(new PreflightEntry(x.intValue(), y.intValue(), z.intValue(), typeId, decision));
            }
        }
        return listed;
    }

    /**
     * Whether the block entity's NBT is known to carry item content: either a
     * known item field name is present, or any list of compounds contains an
     * item-shaped entry ({@code id} string plus a numeric {@code Count}) —
     * this catches modded item lists regardless of their field name.
     */
    static boolean carriesItemLikeFields(NbtCompound nbt) {
        for (Map.Entry<String, NbtTag> entry : nbt.entries()) {
            if (KNOWN_ITEM_FIELD_NAMES.contains(entry.getKey())) {
                return true;
            }
            if (entry.getValue() instanceof NbtList && looksLikeItemList((NbtList) entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static boolean looksLikeItemList(NbtList list) {
        if (list.elementType() != NbtType.COMPOUND) {
            return false;
        }
        for (NbtTag tag : list) {
            if (tag instanceof NbtCompound) {
                NbtCompound compound = (NbtCompound) tag;
                if (isItemCompound(compound)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isItemCompound(NbtCompound compound) {
        if (!(compound.get("id") instanceof NbtString)) {
            return false;
        }
        NbtTag count = compound.get("Count");
        return count instanceof NbtByte || count instanceof NbtInt || count instanceof NbtLong;
    }

    private static Integer intOrNull(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtInt ? Integer.valueOf(((NbtInt) tag).value()) : null;
    }
}
