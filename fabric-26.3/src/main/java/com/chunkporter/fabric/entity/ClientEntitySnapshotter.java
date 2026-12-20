package com.chunkporter.fabric.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import com.chunkporter.core.entity.EntitySnapshotRules;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.nbt.NbtCompound;
import com.mojang.logging.LogUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.TagValueOutput;
import org.slf4j.Logger;

/**
 * Rebuilds the NBT of the entities the <b>client</b> can actually see inside an
 * export range, for the canonical {@code Entities} list of a chunk.
 *
 * <h2>What is enumerated</h2>
 * <p>Iteration uses {@link ClientLevel#entitiesForRendering()}, which is
 * {@code Level#entitiesForRendering()} — the client's tracked entity storage
 * ({@code getEntities().getAll()}). It contains every entity the client is
 * currently tracking (including the local player and other players) and nothing
 * from chunks the client has not received. Entities that were recorded in an
 * earlier session but whose chunks are now unloaded are absent: this snapshot
 * is <b>live only</b>.</p>
 *
 * <p>Candidates are filtered in this order:</p>
 * <ol>
 *   <li>players are rejected unconditionally ({@code instanceof Player}) —
 *       the exporter and every other online player, no opt-in;</li>
 *   <li>non-root entities (passengers) are rejected: vanilla 1.20.1 stores a
 *       passenger inside its vehicle's {@code Passengers} tag, not as a
 *       top-level entity, and the rebuild below does the same;</li>
 *   <li>entities whose {@code EntityType} is not serializable
 *       ({@link net.minecraft.world.entity.EntityType#canSerialize()} false,
 *       e.g. lightning) are skipped like vanilla chunk saving does;</li>
 *   <li>a caller-supplied filter may drop more, but never re-add a player;</li>
 *   <li>finally the entity's <b>chunk column</b> must satisfy the range.</li>
 * </ol>
 *
 * <h2>What is rebuilt</h2>
 * <p>Each entity is saved with {@link Entity#saveWithoutId(CompoundTag)} — the
 * exact serializer vanilla uses for chunk storage, writing into (and returning)
 * the tag passed in — and the registry id from {@link Entity#getEncodeId()} is
 * written into {@code id}, which that method does not write. ({@code getEncodeId}
 * is vanilla's own lookup and returns {@code null} for a type that cannot be
 * serialized, so a non-serializable passenger is skipped rather than half-written.)
 * {@code Pos}/{@code Motion}/{@code Rotation}/{@code UUID}
 * are always written by it in 1.20.1 (verified against the mapped bytecode), so
 * no filler values are injected. The vanilla {@code Passengers} list it appends
 * is discarded and rebuilt recursively from the live passenger list: only
 * passengers inside the range and never a player are nested as full entities,
 * bounded by {@link EntitySnapshotRules#MAX_PASSENGER_DEPTH} and an identity-based
 * cycle guard. A passenger outside the range becomes a {@code UUID}-only stub, so
 * the reference is recorded but nothing can be spawned outside the exported area.
 * Everything else — synced {@code EntityData}: health, equipment, custom name,
 * leash, saddle, container items the client has — is whatever the client knew at
 * export time; see {@code docs/fidelity.md}.</p>
 *
 * <h2>Failure policy</h2>
 * <p>This class never throws into the export path. A candidate that cannot be
 * saved (a modded entity throwing on the client), whose type is not registered,
 * or whose passenger graph is cyclic/too deep is skipped; the first problem is
 * logged at {@code WARN} and the remaining ones summarized at the end. The
 * entities captured so far are always returned.</p>
 */
public final class ClientEntitySnapshotter {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final EntitySnapshotRules.ChunkLocator<Entity> ENTITY_LOCATOR =
            new EntitySnapshotRules.ChunkLocator<Entity>() {
                @Override
                public int chunkX(Entity candidate) {
                    return candidate.chunkPosition().x();
                }

                @Override
                public int chunkZ(Entity candidate) {
                    return candidate.chunkPosition().z();
                }
            };

    private ClientEntitySnapshotter() {
    }

    /**
     * Snapshots every capturable entity inside {@code range}.
     *
     * @param level the client level to read live entities from
     * @param range the export range
     * @return freshly built entity compounds (never {@code null}, possibly empty)
     */
    public static List<NbtCompound> snapshot(ClientLevel level, RangeSpec range) {
        return snapshot(level, range, null);
    }

    /**
     * Same as {@link #snapshot(ClientLevel, RangeSpec)} but lets a later feature
     * drop additional candidates. The filter is <b>additive</b>: it can only
     * remove entities. Players are excluded before it runs and can never be
     * re-included.
     *
     * @param extraFilter additional drop filter, or {@code null} for none
     */
    public static List<NbtCompound> snapshot(ClientLevel level, RangeSpec range,
                                             Predicate<? super Entity> extraFilter) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(range, "range");
        EntitySnapshotRules rules = new EntitySnapshotRules(range);
        CaptureLog log = new CaptureLog("dimension " + level.dimension().identifier());
        List<NbtCompound> captured = new ArrayList<NbtCompound>();

        Predicate<Entity> excluded = entity ->
                isAlwaysExcluded(entity)
                        || (extraFilter != null && !extraFilter.test(entity));

        List<Entity> candidates;
        try {
            candidates = rules.selectInRange(level.entitiesForRendering(), ENTITY_LOCATOR, excluded);
        } catch (RuntimeException e) {
            log.skip("could not enumerate client entities", e);
            return captured;
        }

        for (Entity entity : candidates) {
            CompoundTag tag;
            try {
                if (entity.isRemoved()) {
                    continue;
                }
                if (!passengerGraphSafe(entity)) {
                    log.skip("skipping " + describe(entity)
                            + ": cyclic or deeper-than-" + EntitySnapshotRules.MAX_PASSENGER_DEPTH
                            + " passenger graph", null);
                    continue;
                }
                tag = captureTag(entity, rules, 0,
                        Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>()), log);
            } catch (RuntimeException e) {
                // A modded entity can throw from any accessor used by the walk above,
                // including getPassengers() and getType(). One bad candidate must never
                // abort the export.
                log.skip("could not inspect " + describe(entity), e);
                continue;
            }
            if (tag == null) {
                continue;
            }
            try {
                captured.add(VanillaNbtConverter.toCore(tag));
            } catch (RuntimeException e) {
                log.skip("could not convert NBT of " + describe(entity), e);
            }
        }
        log.summarize();
        return captured;
    }

    /**
     * Hard exclusion shared by both overloads: players always, non-root
     * entities because they are rebuilt inside their vehicle, and types vanilla
     * itself refuses to serialize (e.g. lightning).
     */
    private static boolean isAlwaysExcluded(Entity entity) {
        return entity instanceof Player
                || entity.isPassenger()
                || !entity.getType().canSerialize();
    }

    /**
     * Builds the vanilla NBT of one entity, including a range-filtered
     * {@code Passengers} stack.
     *
     * @param depth nesting depth of {@code entity}: 0 for a root entity
     * @param visited identity set containing {@code entity} and its ancestors
     * @return the tag, or {@code null} when the entity cannot be represented
     */
    private static CompoundTag captureTag(Entity entity, EntitySnapshotRules rules, int depth,
                                          Set<Entity> visited, CaptureLog log) {
        final CompoundTag tag;
        try {
            // 26.3 Entity#saveWithoutId writes through the ValueOutput API.
            TagValueOutput output = TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING, entity.registryAccess());
            entity.saveWithoutId(output);
            tag = output.buildResult();
        } catch (RuntimeException e) {
            log.skip("saveWithoutId failed for " + describe(entity), e);
            return null;
        }

        String id = encodeId(entity);
        if (id == null) {
            log.skip("skipping " + describe(entity) + ": its type is not serializable", null);
            return null;
        }
        tag.putString("id", id);

        tag.remove("Passengers");
        if (!EntitySnapshotRules.passengerDepthAllowed(depth + 1)) {
            return tag;
        }
        ListTag passengers = new ListTag();
        for (Entity passenger : entity.getPassengers()) {
            if (passenger == null || passenger instanceof Player || passenger.isRemoved()) {
                continue;
            }
            if (!rules.chunkInRange(passenger.chunkPosition().x(), passenger.chunkPosition().z())) {
                // Only the reference survives: a compound with the UUID and no "id"
                // is never instantiated by the importer (EntityType.create returns
                // empty without an id), so the passenger cannot appear outside the
                // exported area, but tools still see that the vehicle had one.
                passengers.add(uuidStub(passenger));
                continue;
            }
            if (!visited.add(passenger)) {
                log.skip("skipping cyclic passenger " + describe(passenger), null);
                continue;
            }
            CompoundTag nested = captureTag(passenger, rules, depth + 1, visited, log);
            if (nested != null) {
                passengers.add(nested);
            }
        }
        if (!passengers.isEmpty()) {
            tag.put("Passengers", passengers);
        }
        return tag;
    }

    /**
     * A reference-only entry for a passenger whose chunk is outside the export
     * range: {@code UUID} and nothing else. Deliberately no {@code id} and no
     * {@code Pos}, so no loader can turn it into an entity.
     */
    private static CompoundTag uuidStub(Entity passenger) {
        CompoundTag stub = new CompoundTag();
        stub.put("UUID", new IntArrayTag(UUIDUtil.uuidToIntArray(passenger.getUUID())));
        return stub;
    }

    /**
     * Rejects a cyclic or too-deep passenger graph <em>before</em>
     * {@code saveWithoutId} is called, because vanilla's own save recurses into
     * passengers and would overflow the stack on a cycle.
     */
    private static boolean passengerGraphSafe(Entity root) {
        return passengerGraphSafe(root, 0, Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>()));
    }

    private static boolean passengerGraphSafe(Entity entity, int depth, Set<Entity> visited) {
        if (!visited.add(entity)) {
            return false;
        }
        if (depth > 0 && !EntitySnapshotRules.passengerDepthAllowed(depth)) {
            return false;
        }
        for (Entity passenger : entity.getPassengers()) {
            if (passenger != null && !passengerGraphSafe(passenger, depth + 1, visited)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The registry id vanilla writes into an entity's {@code id} tag.
     *
     * <p>Vanilla keeps {@code Entity#getEncodeId()} protected, so this reproduces
     * the same rule through the public registry lookup: the type must be
     * serializable and registered, otherwise there is no id.</p>
     */
    private static String encodeId(Entity entity) {
        EntityType<?> type = entity.getType();
        if (!type.canSerialize()) {
            return null;
        }
        Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return key == null ? null : key.toString();
    }

    private static String describe(Entity entity) {
        try {
            String id = encodeId(entity);
            return (id == null ? entity.getClass().getName() : id)
                    + "[" + entity.getUUID() + "] at chunk "
                    + entity.chunkPosition().x() + "," + entity.chunkPosition().z();
        } catch (RuntimeException e) {
            // describe() is only called on failure paths; it must not throw itself.
            return entity.getClass().getName();
        }
    }

    /** Logs the first skip with its cause and the remaining ones as a count. */
    private static final class CaptureLog {

        private final String context;
        private boolean logged;
        private int skipped;

        private CaptureLog(String context) {
            this.context = context;
        }

        private void skip(String message, Throwable cause) {
            skipped++;
            if (logged) {
                return;
            }
            logged = true;
            if (cause == null) {
                LOGGER.warn("Chunk Porter: {} in {}; keeping the entities captured so far",
                        message, context);
            } else {
                LOGGER.warn("Chunk Porter: {} in {}; keeping the entities captured so far",
                        message, context, cause);
            }
        }

        private void summarize() {
            if (skipped > 1) {
                LOGGER.info("Chunk Porter: entity snapshot skipped {} entities in {}",
                        skipped, context);
            }
        }
    }
}
