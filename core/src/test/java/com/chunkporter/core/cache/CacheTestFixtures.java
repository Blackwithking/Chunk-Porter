package com.chunkporter.core.cache;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.DeltaKind;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;

/**
 * Shared builders for the cache tests: a small registry snapshot, a baseline, a
 * delta, and a recording {@link CacheRepositoryListener}.
 */
final class CacheTestFixtures {

    private CacheTestFixtures() {
    }

    static RegistrySnapshot snapshot() {
        String[] names = {"minecraft:air", "minecraft:stone", "minecraft:oak_log"};
        NbtCompound[] properties = {
                null,
                null,
                new NbtCompound().put("axis", new NbtString("x"))
        };
        String[] biomes = {"minecraft:plains", "minecraft:the_void"};
        return RegistrySnapshot.of(names, properties, biomes);
    }

    static ChunkBaseline baseline(int x, int z, long generation) {
        NbtCompound heightmaps = new NbtCompound().put("MOTION_BLOCKING", new NbtLong(42L));
        NbtCompound blockEntity = new NbtCompound()
                .put("id", new NbtString("minecraft:chest"))
                .put("x", new NbtInt(x * 16 + 5))
                .put("y", new NbtInt(64))
                .put("z", new NbtInt(z * 16 + 7));
        return new ChunkBaseline(x, z, 123456789L, new byte[] {1, 2, 3, -4, 5},
                heightmaps, java.util.Collections.singletonList(blockEntity),
                snapshot(), generation);
    }

    static ChunkDelta delta(long sequence) {
        return new ChunkDelta(sequence, DeltaKind.BLOCK_UPDATE,
                new NbtCompound()
                        .put("X", new NbtInt(1))
                        .put("Y", new NbtInt(64))
                        .put("Z", new NbtInt(-2))
                        .put("StateId", new NbtInt(17)));
    }

    /** Records every callback; the tests assert on the list sizes and contents. */
    static final class RecordingListener implements CacheRepositoryListener {

        final List<Long> lowDisk = new CopyOnWriteArrayList<Long>();
        final List<String> degraded = new CopyOnWriteArrayList<String>();
        final List<String> writeFailed = new CopyOnWriteArrayList<String>();
        final List<String> corruptEntries = new CopyOnWriteArrayList<String>();
        final List<String> manifestUnreadable = new CopyOnWriteArrayList<String>();

        @Override
        public void onLowDisk(long usableBytes) {
            lowDisk.add(Long.valueOf(usableBytes));
        }

        @Override
        public void onDegraded(String reason) {
            degraded.add(reason);
        }

        @Override
        public void onWriteFailed(String description, Exception error) {
            writeFailed.add(description + ": " + error);
        }

        @Override
        public void onCorruptEntrySkipped(String file, String reason) {
            corruptEntries.add(file + ": " + reason);
        }

        @Override
        public void onManifestUnreadable(String reason) {
            manifestUnreadable.add(reason);
        }
    }
}
