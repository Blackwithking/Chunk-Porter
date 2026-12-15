package com.chunkporter.core.nbt;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * TAG_Compound: an ordered collection of named tags.
 *
 * <p>Insertion order is preserved ({@code LinkedHashMap}) so that serialization is
 * deterministic — writing the same data twice produces byte-identical files. Keys are
 * unique; {@link #put} overwrites in place, keeping the original position.</p>
 */
public final class NbtCompound extends NbtTag {

    private final LinkedHashMap<String, NbtTag> entries = new LinkedHashMap<String, NbtTag>();

    /**
     * Puts a tag under a key. A {@code null} key or tag is rejected; overwriting an
     * existing key keeps its original insertion position.
     *
     * @return this compound, for chaining
     */
    public NbtCompound put(String key, NbtTag tag) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(tag, "tag");
        entries.put(key, tag);
        return this;
    }

    /** Returns the tag under the key, or {@code null} when absent. */
    public NbtTag get(String key) {
        return entries.get(key);
    }

    /** Removes and returns the tag under the key, or {@code null} when absent. */
    public NbtTag remove(String key) {
        return entries.remove(key);
    }

    public boolean contains(String key) {
        return entries.containsKey(key);
    }

    public int size() {
        return entries.size();
    }

    /** Unmodifiable view of the keys, in insertion order. */
    public Set<String> keys() {
        return Collections.unmodifiableSet(entries.keySet());
    }

    /** Unmodifiable view of the entries, in insertion order. */
    public Set<Map.Entry<String, NbtTag>> entries() {
        return Collections.unmodifiableSet(entries.entrySet());
    }

    /** The tag under the key when it is a {@link NbtString}, otherwise {@code null}. */
    public String getString(String key) {
        NbtTag tag = entries.get(key);
        return tag instanceof NbtString ? ((NbtString) tag).value() : null;
    }

    /** The tag under the key when it is an {@link NbtCompound}, otherwise {@code null}. */
    public NbtCompound getCompound(String key) {
        NbtTag tag = entries.get(key);
        return tag instanceof NbtCompound ? (NbtCompound) tag : null;
    }

    /** The tag under the key when it is an {@link NbtList}, otherwise {@code null}. */
    public NbtList getList(String key) {
        NbtTag tag = entries.get(key);
        return tag instanceof NbtList ? (NbtList) tag : null;
    }

    @Override
    public NbtType type() {
        return NbtType.COMPOUND;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtCompound && ((NbtCompound) o).entries.equals(entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    @Override
    public String toString() {
        return "Compound(" + entries.size() + " entries)";
    }
}
