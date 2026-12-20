package com.chunkporter.core.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;

/**
 * The full-chunk payload captured from {@code ClientboundLevelChunkWithLightPacket}
 * at packet-receive time.
 *
 * <p>{@code rawSectionBytes} are the packet's serialized section data (block-state
 * palettes plus packed indices and biome palettes/index data) exactly as sent by the
 * server. {@code heightmaps} is the packet's heightmap compound and
 * {@code blockEntities} are the 1.18-style block-entity compounds (world-absolute
 * {@code x}/{@code y}/{@code z}, with {@code id} filled in when the wire tag omitted
 * it). The accompanying {@link RegistrySnapshot} resolves the numeric ids used inside
 * those bytes.</p>
 *
 * <p>{@code generation} is a per-chunk monotonically increasing counter: every time
 * a new full packet replaces a chunk's baseline the generation increments, so cache
 * layers can detect staleness.</p>
 */
public final class ChunkBaseline {

    private final int x;
    private final int z;
    private final long receivedAtMillis;
    private final byte[] rawSectionBytes;
    private final NbtCompound heightmaps;
    private final List<NbtCompound> blockEntities;
    private final RegistrySnapshot snapshot;
    private final long generation;

    public ChunkBaseline(int x, int z, long receivedAtMillis, byte[] rawSectionBytes,
                         NbtCompound heightmaps, List<NbtCompound> blockEntities,
                         RegistrySnapshot snapshot, long generation) {
        if (rawSectionBytes == null) {
            throw new IllegalArgumentException("rawSectionBytes must not be null");
        }
        if (heightmaps == null) {
            throw new IllegalArgumentException("heightmaps must not be null");
        }
        if (blockEntities == null) {
            throw new IllegalArgumentException("blockEntities must not be null");
        }
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        this.x = x;
        this.z = z;
        this.receivedAtMillis = receivedAtMillis;
        this.rawSectionBytes = rawSectionBytes.clone();
        this.heightmaps = heightmaps;
        this.blockEntities = Collections.unmodifiableList(new ArrayList<NbtCompound>(blockEntities));
        this.snapshot = snapshot;
        this.generation = generation;
    }

    public int x() {
        return x;
    }

    public int z() {
        return z;
    }

    public long receivedAtMillis() {
        return receivedAtMillis;
    }

    /** Defensive copy of the raw section bytes. */
    public byte[] rawSectionBytes() {
        return rawSectionBytes.clone();
    }

    public NbtCompound heightmaps() {
        return heightmaps;
    }

    public List<NbtCompound> blockEntities() {
        return blockEntities;
    }

    public RegistrySnapshot snapshot() {
        return snapshot;
    }

    public long generation() {
        return generation;
    }

    /** Serializes the baseline including the full registry snapshot. */
    public NbtCompound toNbt() {
        return toNbt(true);
    }

    /**
     * Serializes the baseline. When {@code includeSnapshot} is false the snapshot
     * compound is replaced by its hash and size counters (used by the debug dump,
     * which stores one full snapshot per source/dimension instead of one per chunk).
     */
    public NbtCompound toNbt(boolean includeSnapshot) {
        NbtCompound root = new NbtCompound();
        root.put("X", new NbtInt(x));
        root.put("Z", new NbtInt(z));
        root.put("ReceivedAt", new NbtLong(receivedAtMillis));
        root.put("Generation", new NbtLong(generation));
        root.put("RawSections", new NbtByteArray(rawSectionBytes));
        root.put("Heightmaps", heightmaps);
        NbtList entities = new NbtList();
        for (NbtCompound blockEntity : blockEntities) {
            entities.add(blockEntity);
        }
        root.put("BlockEntities", entities);
        if (includeSnapshot) {
            root.put("Snapshot", snapshot.toNbt());
        }
        root.put("SnapshotHash", new NbtString(snapshot.hash()));
        root.put("SnapshotBlockStates", new NbtInt(snapshot.blockStateCount()));
        root.put("SnapshotBiomes", new NbtInt(snapshot.biomeCount()));
        return root;
    }

    /** Reads a baseline written by {@link #toNbt()} (the snapshot must be present). */
    public static ChunkBaseline fromNbt(NbtCompound root) {
        return fromNbt(root, null);
    }

    /**
     * Reads a baseline. When {@code snapshot} is non-null it replaces the embedded
     * {@code Snapshot} compound (used by the cache, which stores one shared snapshot
     * per cache root and references it by hash).
     */
    public static ChunkBaseline fromNbt(NbtCompound root, RegistrySnapshot snapshot) {
        NbtList entities = NbtSupport.requireList(root, "BlockEntities");
        List<NbtCompound> blockEntities = new ArrayList<NbtCompound>(entities.size());
        for (int i = 0; i < entities.size(); i++) {
            blockEntities.add(NbtSupport.requireListCompound(entities, i, "BlockEntities[" + i + "]"));
        }
        RegistrySnapshot resolved = snapshot != null
                ? snapshot
                : RegistrySnapshot.fromNbt(NbtSupport.requireCompound(root, "Snapshot"));
        return new ChunkBaseline(
                NbtSupport.requireInt(root, "X"),
                NbtSupport.requireInt(root, "Z"),
                NbtSupport.requireLong(root, "ReceivedAt"),
                NbtSupport.requireBytes(root, "RawSections"),
                NbtSupport.requireCompound(root, "Heightmaps"),
                blockEntities,
                resolved,
                NbtSupport.requireLong(root, "Generation"));
    }

    @Override
    public String toString() {
        return "ChunkBaseline(" + x + ", " + z + ", generation=" + generation
                + ", bytes=" + rawSectionBytes.length + ", blockEntities=" + blockEntities.size() + ")";
    }
}
