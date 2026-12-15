package com.chunkporter.core.nbt;

/**
 * Base class of every NBT tag. The package-private constructor makes the tag
 * hierarchy closed within this package: code outside {@code com.chunkporter.core.nbt}
 * cannot introduce new tag kinds, so a codec written against this model is total.
 *
 * <p>Scalar and array tags are immutable value objects with structural
 * {@code equals}/{@code hashCode}; {@link NbtCompound} and {@link NbtList} are
 * mutable builders, which is what codec callers need.</p>
 */
public abstract class NbtTag {

    NbtTag() {
    }

    /** The wire tag type of this tag. */
    public abstract NbtType type();
}
