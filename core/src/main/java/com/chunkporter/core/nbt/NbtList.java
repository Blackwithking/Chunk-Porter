package com.chunkporter.core.nbt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * TAG_List: a homogeneous, ordered list of tags.
 *
 * <p>NBT lists are typed on the wire: the element type is written from the first
 * element, and an empty list is written as an element type of {@link NbtType#END}
 * with length 0. This class enforces homogeneity at {@link #add(NbtTag)} time — the
 * writer can therefore never emit an invalid list.</p>
 */
public final class NbtList extends NbtTag implements Iterable<NbtTag> {

    private final List<NbtTag> values = new ArrayList<NbtTag>();
    private NbtType elementType = NbtType.END;

    /**
     * Appends a tag. The first append fixes the element type; appending a tag of a
     * different type afterwards throws {@link IllegalArgumentException}.
     *
     * @return this list, for chaining
     */
    public NbtList add(NbtTag tag) {
        Objects.requireNonNull(tag, "tag");
        if (values.isEmpty()) {
            elementType = tag.type();
        } else if (tag.type() != elementType) {
            throw new IllegalArgumentException(
                    "NBT lists are homogeneous: cannot add " + tag.type() + " to a list of " + elementType);
        }
        values.add(tag);
        return this;
    }

    public NbtTag get(int index) {
        return values.get(index);
    }

    public int size() {
        return values.size();
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** The element type fixed by the first element, or {@link NbtType#END} when empty. */
    public NbtType elementType() {
        return elementType;
    }

    /** An unmodifiable view of the elements, in insertion order. */
    public List<NbtTag> tags() {
        return Collections.unmodifiableList(values);
    }

    @Override
    public Iterator<NbtTag> iterator() {
        return tags().iterator();
    }

    @Override
    public NbtType type() {
        return NbtType.LIST;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NbtList && ((NbtList) o).values.equals(values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return "List<" + elementType + ">(" + values.size() + " elements)";
    }
}
