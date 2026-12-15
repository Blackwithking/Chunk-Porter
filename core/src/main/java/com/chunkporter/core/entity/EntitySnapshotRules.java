package com.chunkporter.core.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpec;

/**
 * Platform-independent selection rules for a client-side entity snapshot.
 *
 * <p>The loader modules own the Minecraft half of entity capture (iterating the
 * live client level, saving each entity's NBT, converting it to the pure NBT
 * model). Everything that can be decided without a Minecraft type lives here so
 * it is unit-testable in {@code core}:</p>
 *
 * <ul>
 *   <li>whether an entity's <b>chunk column</b> belongs to the export range
 *       ({@link #chunkInRange(int, int)}),</li>
 *   <li>which candidates are selected out of an iterable, given a chunk locator
 *       and an exclusion predicate ({@link #selectInRange}), and</li>
 *   <li>how deep a passenger ({@code Passengers}) stack may nest
 *       ({@link #passengerDepthAllowed(int)}).</li>
 * </ul>
 *
 * <p>Player exclusion is expressed as the exclusion predicate at the loader
 * layer ({@code entity instanceof Player}), because {@code core} cannot name
 * the Minecraft {@code Player} type. The predicate is tested here with an
 * ordinary type test on a test-only hierarchy.</p>
 */
public final class EntitySnapshotRules {

    /**
     * Maximum nesting depth of a rebuilt {@code Passengers} stack: the root
     * entity is depth 0, its direct passengers depth 1, and so on. A depth cap
     * of 16 is far beyond any vanilla stack (boat + rider, horse + rider) and
     * bounds a cyclic passenger graph that a mod managed to construct.
     */
    public static final int MAX_PASSENGER_DEPTH = 16;

    /**
     * Locates the chunk column a candidate entity occupies. Implementations are
     * expected to mirror {@code Entity#chunkPosition()} (block position
     * floor-divided by 16).
     */
    public interface ChunkLocator<T> {

        /** Chunk column X of the candidate. */
        int chunkX(T candidate);

        /** Chunk column Z of the candidate. */
        int chunkZ(T candidate);
    }

    private final RangeSpec range;

    /**
     * @param range the export range; never {@code null}
     * @throws NullPointerException if {@code range} is {@code null}
     */
    public EntitySnapshotRules(RangeSpec range) {
        this.range = Objects.requireNonNull(range, "range");
    }

    /** The export range these rules were created for. */
    public RangeSpec range() {
        return range;
    }

    /** Whether the given chunk column is inside the export range. */
    public boolean chunkInRange(int chunkX, int chunkZ) {
        return range.contains(new ChunkPos(chunkX, chunkZ));
    }

    /**
     * Selects every candidate that is inside the range and not excluded.
     *
     * <p>Order follows the input iterable. {@code null} candidates are skipped.
     * The exclusion predicate is applied <em>before</em> the range test and
     * cannot be undone by the locator, which is what guarantees that a player
     * is never re-included by a caller-supplied "keep" filter: the loader
     * passes a combined predicate (player or filter-drops).</p>
     *
     * @param candidates the candidates to inspect (not {@code null})
     * @param locator    maps a candidate to its chunk column (not {@code null})
     * @param excluded   candidates to drop outright, or {@code null} for none
     * @return the selected candidates; never {@code null}
     */
    public <T> List<T> selectInRange(Iterable<? extends T> candidates,
                                     ChunkLocator<? super T> locator,
                                     Predicate<? super T> excluded) {
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(locator, "locator");
        List<T> selected = new ArrayList<T>();
        for (T candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            if (excluded != null && excluded.test(candidate)) {
                continue;
            }
            if (!chunkInRange(locator.chunkX(candidate), locator.chunkZ(candidate))) {
                continue;
            }
            selected.add(candidate);
        }
        return selected;
    }

    /**
     * Whether an entity reached as a passenger at {@code depth} may be
     * captured. The root entity is depth 0, so this returns {@code true} for
     * depths {@code 1..MAX_PASSENGER_DEPTH - 1} and {@code false} for the root,
     * for the first depth past the cap, and for negative depths.
     */
    public static boolean passengerDepthAllowed(int depth) {
        return depth > 0 && depth < MAX_PASSENGER_DEPTH;
    }
}
