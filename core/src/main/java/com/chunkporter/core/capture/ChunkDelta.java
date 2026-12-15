package com.chunkporter.core.capture;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;

/**
 * One incremental update recorded after a {@link ChunkBaseline}.
 *
 * <p>{@code sequence} is assigned by the capture layer and is strictly increasing in
 * arrival order within a chunk. {@code kind} says which packet produced the delta and
 * {@code payload} carries its fields (see {@code docs/porting-notes.md} for the
 * per-kind payload schema).</p>
 */
public final class ChunkDelta {

    private final long sequence;
    private final DeltaKind kind;
    private final NbtCompound payload;

    public ChunkDelta(long sequence, DeltaKind kind, NbtCompound payload) {
        if (kind == null) {
            throw new IllegalArgumentException("kind must not be null");
        }
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
        this.sequence = sequence;
        this.kind = kind;
        this.payload = payload;
    }

    public long sequence() {
        return sequence;
    }

    public DeltaKind kind() {
        return kind;
    }

    public NbtCompound payload() {
        return payload;
    }

    public NbtCompound toNbt() {
        NbtCompound root = new NbtCompound();
        root.put("Sequence", new NbtLong(sequence));
        root.put("Kind", new NbtString(kind.wireName()));
        root.put("Payload", payload);
        return root;
    }

    public static ChunkDelta fromNbt(NbtCompound root) {
        return new ChunkDelta(
                NbtSupport.requireLong(root, "Sequence"),
                DeltaKind.byWireName(NbtSupport.requireString(root, "Kind")),
                NbtSupport.requireCompound(root, "Payload"));
    }

    @Override
    public String toString() {
        return "ChunkDelta(sequence=" + sequence + ", kind=" + kind + ")";
    }
}
