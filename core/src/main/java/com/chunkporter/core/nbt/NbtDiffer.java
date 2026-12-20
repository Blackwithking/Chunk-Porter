package com.chunkporter.core.nbt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Semantic, type-aware comparison of NBT trees, used by the QA comparator
 * ({@code tools/nbtdiff}) to decide whether an export/import round trip preserved
 * the data.
 *
 * <p>The walk differs from {@code NbtCompound#equals} in the ways a round trip
 * needs:</p>
 * <ul>
 *   <li><b>Compound order never matters.</b> Members are compared by key, in
 *       sorted order, so insertion order (which the wire format does not
 *       guarantee across writers) cannot produce a diff.</li>
 *   <li><b>Types are compared exactly.</b> {@code TAG_Byte 1} and {@code TAG_Int 1}
 *       are different values, because NBT consumers dispatch on the tag type.</li>
 *   <li><b>A whitelist of volatile fields is ignored</b> at every depth:
 *       recomputed lighting, {@code LastUpdate}/timestamps, and the display-time
 *       bookkeeping values the plan names. Callers can add their own keys.</li>
 *   <li><b>Lists stay ordered by default</b>; a caller may declare selected
 *       list keys unordered (entity lists, for example), in which case elements
 *       are matched as a multiset by their normalization.</li>
 *   <li><b>Every difference carries its path</b>
 *       ({@code sections[3].biomes.palette[0]}), and the walk is bounded so a
 *       large mismatch produces a readable report instead of megabytes.</li>
 * </ul>
 *
 * <p>This class is pure Java and stays free of Minecraft, like the rest of
 * {@code core}.</p>
 */
public final class NbtDiffer {

    /**
     * Keys ignored at every depth by {@link Options#defaults()}: lighting is
     * recomputed by the target world, and the update/timestamp fields change on
     * every save or display tick without carrying chunk content.
     */
    public static final Set<String> DEFAULT_IGNORED_KEYS =
            Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(
                    "SkyLight",
                    "BlockLight",
                    "isLightOn",
                    "LastUpdate",
                    "LastUpdateTime",
                    "LastPulse",
                    "last_update",
                    // Server-side block-entity bookkeeping added by ChunkSerializer.
                    "keepPacked")));

    /**
     * Member names for which a missing value and an empty list are the same
     * statement. A container's {@code Items} is absent from a chunk packet and
     * written as an empty list by the server serializer; both mean "no captured
     * contents", which the plan explicitly allows ({@code Items} absent or empty).
     * Only the absent-vs-empty-list pair is collapsed; a non-empty list on one
     * side is always reported.
     */
    public static final Set<String> DEFAULT_ABSENT_EQUALS_EMPTY =
            Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList("Items")));

    private NbtDiffer() {
    }

    /** Comparison behaviour; immutable, built through the {@code with*} methods. */
    public static final class Options {

        private final Set<String> ignoredKeys;
        private final Set<String> unorderedLists;
        private final Set<String> absentEqualsEmpty;
        private final int maxDifferences;

        private Options(Set<String> ignoredKeys, Set<String> unorderedLists,
                        Set<String> absentEqualsEmpty, int maxDifferences) {
            this.ignoredKeys = ignoredKeys;
            this.unorderedLists = unorderedLists;
            this.absentEqualsEmpty = absentEqualsEmpty;
            this.maxDifferences = maxDifferences;
        }

        /** The default policy: the documented whitelist, ordered lists, 200 diffs. */
        public static Options defaults() {
            return new Options(DEFAULT_IGNORED_KEYS, Collections.<String>emptySet(),
                    DEFAULT_ABSENT_EQUALS_EMPTY, 200);
        }

        /** Returns a copy whose ignored-key set is the default set plus {@code keys}. */
        public Options withIgnoredKeys(Collection<String> keys) {
            if (keys == null || keys.isEmpty()) {
                return this;
            }
            Set<String> merged = new LinkedHashSet<String>(ignoredKeys);
            merged.addAll(keys);
            return new Options(Collections.unmodifiableSet(merged), unorderedLists,
                    absentEqualsEmpty, maxDifferences);
        }

        /** Returns a copy that also ignores the named keys. */
        public Options withIgnoredKeys(String... keys) {
            return withIgnoredKeys(Arrays.asList(keys));
        }

        /** Returns a copy in which the named list keys (member names) are unordered. */
        public Options withUnorderedLists(Collection<String> keys) {
            if (keys == null || keys.isEmpty()) {
                return this;
            }
            Set<String> merged = new LinkedHashSet<String>(unorderedLists);
            merged.addAll(keys);
            return new Options(ignoredKeys, Collections.unmodifiableSet(merged),
                    absentEqualsEmpty, maxDifferences);
        }

        /** Returns a copy in which the named list keys are unordered. */
        public Options withUnorderedLists(String... keys) {
            return withUnorderedLists(Arrays.asList(keys));
        }

        /** Returns a copy with more member names whose absent/empty list forms are equal. */
        public Options withAbsentEqualsEmpty(Collection<String> keys) {
            if (keys == null || keys.isEmpty()) {
                return this;
            }
            Set<String> merged = new LinkedHashSet<String>(absentEqualsEmpty);
            merged.addAll(keys);
            return new Options(ignoredKeys, unorderedLists, Collections.unmodifiableSet(merged),
                    maxDifferences);
        }

        /** Returns a copy with more absent/empty-list member names. */
        public Options withAbsentEqualsEmpty(String... keys) {
            return withAbsentEqualsEmpty(Arrays.asList(keys));
        }

        /** Returns a copy capped at {@code maxDifferences} reported differences. */
        public Options withMaxDifferences(int maxDifferences) {
            if (maxDifferences < 1) {
                throw new IllegalArgumentException("maxDifferences must be >= 1");
            }
            return new Options(ignoredKeys, unorderedLists, absentEqualsEmpty, maxDifferences);
        }

        public Set<String> ignoredKeys() {
            return ignoredKeys;
        }

        public Set<String> unorderedLists() {
            return unorderedLists;
        }

        public Set<String> absentEqualsEmpty() {
            return absentEqualsEmpty;
        }

        public int maxDifferences() {
            return maxDifferences;
        }
    }

    /** One path-level mismatch. */
    public static final class Difference {

        private final String path;
        private final String detail;

        Difference(String path, String detail) {
            this.path = path;
            this.detail = detail;
        }

        /** The NBT path, e.g. {@code sections[3].block_states.palette[0]}. */
        public String path() {
            return path;
        }

        /** What differs at that path, in human-readable form. */
        public String detail() {
            return detail;
        }

        /** One line of the diff report. */
        public String describe() {
            return (path.isEmpty() ? "<root>" : path) + ": " + detail;
        }

        @Override
        public String toString() {
            return describe();
        }
    }

    /** The outcome of one or more comparisons collected together. */
    public static final class Result {

        private final List<Difference> differences;
        private final boolean truncated;

        Result(List<Difference> differences, boolean truncated) {
            this.differences = Collections.unmodifiableList(differences);
            this.truncated = truncated;
        }

        /** True when the compared trees are semantically equal. */
        public boolean equal() {
            return differences.isEmpty();
        }

        public List<Difference> differences() {
            return differences;
        }

        /**
         * True when the report was cut off at the difference cap; the trees may
         * have more differences than are listed.
         */
        public boolean truncated() {
            return truncated;
        }

        public int size() {
            return differences.size();
        }
    }

    /**
     * Accumulates comparisons across several trees (for example every chunk of
     * two containers) into one report with a shared cap.
     */
    public static final class Collector {

        private final Options options;
        private final List<Difference> differences = new ArrayList<Difference>();
        private boolean truncated;

        public Collector(Options options) {
            this.options = options == null ? Options.defaults() : options;
        }

        /**
         * Compares two tags at {@code path}. Either side may be {@code null} to
         * report an absent member.
         */
        public Collector compare(String path, NbtTag left, NbtTag right) {
            walk(path == null ? "" : path, null, left, right);
            return this;
        }

        public Result result() {
            return new Result(differences, truncated);
        }

        private void add(String path, String detail) {
            if (differences.size() >= options.maxDifferences()) {
                truncated = true;
                return;
            }
            differences.add(new Difference(path, detail));
        }

        private boolean full() {
            return differences.size() >= options.maxDifferences();
        }

        private void walk(String path, String memberKey, NbtTag left, NbtTag right) {
            if (full()) {
                truncated = true;
                return;
            }
            if (left == right) {
                return;
            }
            if (left == null) {
                add(path, "missing on left; right=" + describe(right));
                return;
            }
            if (right == null) {
                add(path, "missing on right; left=" + describe(left));
                return;
            }
            if (left.type() != right.type()) {
                add(path, "type " + left.type() + " on left, " + right.type() + " on right");
                return;
            }
            switch (left.type()) {
                case COMPOUND:
                    walkCompound(path, (NbtCompound) left, (NbtCompound) right);
                    return;
                case LIST:
                    walkList(path, memberKey, (NbtList) left, (NbtList) right);
                    return;
                default:
                    if (!left.equals(right)) {
                        add(path, describe(left) + " != " + describe(right));
                    }
            }
        }

        private void walkCompound(String path, NbtCompound left, NbtCompound right) {
            Set<String> keys = new TreeSet<String>(left.keys());
            keys.addAll(right.keys());
            for (String key : keys) {
                if (full()) {
                    truncated = true;
                    return;
                }
                if (options.ignoredKeys().contains(key)) {
                    continue;
                }
                NbtTag leftValue = left.get(key);
                NbtTag rightValue = right.get(key);
                if (leftValue == null ^ rightValue == null
                        && options.absentEqualsEmpty().contains(key)) {
                    NbtTag present = leftValue != null ? leftValue : rightValue;
                    // Deliberate asymmetry: absent and EMPTY LIST both mean
                    // "no contents" (Items absent in a chunk packet vs an empty
                    // Items list from the server serializer). A non-empty list
                    // on one side is still a real difference.
                    if (present.type() == NbtType.LIST && ((NbtList) present).isEmpty()) {
                        continue;
                    }
                }
                walk(child(path, key), key, leftValue, rightValue);
            }
        }

        private void walkList(String path, String memberKey, NbtList left, NbtList right) {
            if (memberKey != null && options.unorderedLists().contains(memberKey)) {
                walkUnordered(path, left, right);
                return;
            }
            if (left.size() != right.size()) {
                add(path, "list size " + left.size() + " on left, " + right.size() + " on right");
            }
            int shared = Math.min(left.size(), right.size());
            for (int i = 0; i < shared; i++) {
                if (full()) {
                    truncated = true;
                    return;
                }
                walk(path + "[" + i + "]", null, left.get(i), right.get(i));
            }
        }

        /**
         * Multiset comparison: every left element must be matched by a distinct
         * right element with the same normalization. Unmatched elements are
         * reported with their normalized form so the reader can see which entity
         * or object is extra.
         */
        private void walkUnordered(String path, NbtList left, NbtList right) {
            Map<String, List<NbtTag>> buckets =
                    new java.util.LinkedHashMap<String, List<NbtTag>>();
            for (NbtTag tag : right) {
                String key = canonical(tag);
                List<NbtTag> bucket = buckets.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<NbtTag>();
                    buckets.put(key, bucket);
                }
                bucket.add(tag);
            }
            List<NbtTag> extraLeft = new ArrayList<NbtTag>();
            for (NbtTag tag : left) {
                List<NbtTag> bucket = buckets.get(canonical(tag));
                if (bucket != null && !bucket.isEmpty()) {
                    bucket.remove(bucket.size() - 1);
                } else {
                    extraLeft.add(tag);
                }
            }
            for (NbtTag tag : extraLeft) {
                if (full()) {
                    truncated = true;
                    return;
                }
                add(path, "unmatched left element: " + canonical(tag));
            }
            for (List<NbtTag> bucket : buckets.values()) {
                for (NbtTag tag : bucket) {
                    if (full()) {
                        truncated = true;
                        return;
                    }
                    add(path, "unmatched right element: " + canonical(tag));
                }
            }
        }

        private String canonical(NbtTag tag) {
            StringBuilder out = new StringBuilder();
            canonical(tag, out);
            return out.toString();
        }

        private void canonical(NbtTag tag, StringBuilder out) {
            if (tag instanceof NbtCompound) {
                NbtCompound compound = (NbtCompound) tag;
                Set<String> keys = new TreeSet<String>(compound.keys());
                out.append('{');
                for (String key : keys) {
                    if (options.ignoredKeys().contains(key)) {
                        continue;
                    }
                    out.append(key).append('=');
                    canonical(compound.get(key), out);
                    out.append(';');
                }
                out.append('}');
            } else if (tag instanceof NbtList) {
                out.append('[');
                for (NbtTag element : (NbtList) tag) {
                    canonical(element, out);
                    out.append(',');
                }
                out.append(']');
            } else {
                describe(tag, out);
            }
        }
    }

    /** Compares two compounds with the default options. */
    public static Result diff(NbtCompound left, NbtCompound right) {
        return diff("", left, right, Options.defaults());
    }

    /** Compares two compounds with explicit options. */
    public static Result diff(NbtCompound left, NbtCompound right, Options options) {
        return diff("", left, right, options);
    }

    /**
     * Compares two tags rooted at {@code path}. Either side may be {@code null}.
     */
    public static Result diff(String path, NbtTag left, NbtTag right, Options options) {
        return new Collector(options).compare(path, left, right).result();
    }

    private static String child(String path, String key) {
        return path.isEmpty() ? key : path + "." + key;
    }

    /** Short, value-bearing description of a scalar/array/list/compound tag. */
    public static String describe(NbtTag tag) {
        StringBuilder out = new StringBuilder();
        describe(tag, out);
        return out.toString();
    }

    private static void describe(NbtTag tag, StringBuilder out) {
        if (tag == null) {
            out.append("missing");
        } else if (tag instanceof NbtByte) {
            out.append("BYTE(").append(((NbtByte) tag).value()).append(')');
        } else if (tag instanceof NbtShort) {
            out.append("SHORT(").append(((NbtShort) tag).value()).append(')');
        } else if (tag instanceof NbtInt) {
            out.append("INT(").append(((NbtInt) tag).value()).append(')');
        } else if (tag instanceof NbtLong) {
            out.append("LONG(").append(((NbtLong) tag).value()).append(')');
        } else if (tag instanceof NbtFloat) {
            out.append("FLOAT(").append(((NbtFloat) tag).value()).append(')');
        } else if (tag instanceof NbtDouble) {
            out.append("DOUBLE(").append(((NbtDouble) tag).value()).append(')');
        } else if (tag instanceof NbtString) {
            out.append("STRING(\"").append(((NbtString) tag).value()).append("\")");
        } else if (tag instanceof NbtByteArray) {
            out.append("BYTE_ARRAY").append(Arrays.toString(((NbtByteArray) tag).value()));
        } else if (tag instanceof NbtIntArray) {
            out.append("INT_ARRAY").append(Arrays.toString(((NbtIntArray) tag).value()));
        } else if (tag instanceof NbtLongArray) {
            out.append("LONG_ARRAY").append(Arrays.toString(((NbtLongArray) tag).value()));
        } else if (tag instanceof NbtCompound) {
            out.append("COMPOUND(").append(((NbtCompound) tag).size()).append(" entries)");
        } else if (tag instanceof NbtList) {
            out.append("LIST(").append(((NbtList) tag).size()).append(" elements)");
        } else {
            out.append(tag.type());
        }
    }
}
