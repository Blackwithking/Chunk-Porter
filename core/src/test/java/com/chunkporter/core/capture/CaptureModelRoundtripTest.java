package com.chunkporter.core.capture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;

/**
 * NBT roundtrip coverage for the capture model: every recorded value must survive
 * {@code toNbt()} / {@code fromNbt()} unchanged, because that is how the disk cache
 * (T5) persists it.
 */
class CaptureModelRoundtripTest {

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

    static ChunkBaseline baseline(long generation) {
        NbtCompound heightmaps = new NbtCompound().put("MOTION_BLOCKING", new NbtLong(42L));
        NbtCompound blockEntity = new NbtCompound()
                .put("id", new NbtString("minecraft:chest"))
                .put("x", new NbtInt(10))
                .put("y", new NbtInt(64))
                .put("z", new NbtInt(11));
        return new ChunkBaseline(3, -7, 123456789L, new byte[] {1, 2, 3, -4, 5},
                heightmaps, Collections.singletonList(blockEntity), snapshot(), generation);
    }

    @Test
    void registrySnapshotRoundtripsThroughNbt() {
        RegistrySnapshot original = snapshot();
        RegistrySnapshot decoded = RegistrySnapshot.fromNbt(original.toNbt());

        assertEquals(original, decoded);
        assertEquals(original.hash(), decoded.hash());
        assertEquals(3, decoded.blockStateCount());
        assertEquals("minecraft:oak_log", decoded.blockName(2));
        assertEquals("x", decoded.blockProperties(2).getString("axis"));
        assertNull(decoded.blockProperties(0));
        assertEquals(2, decoded.biomeCount());
        assertEquals("minecraft:the_void", decoded.biomeName(1));
        assertNull(decoded.blockName(99));
        assertNull(decoded.biomeName(-1));
    }

    @Test
    void snapshotHashIsContentSensitive() {
        RegistrySnapshot first = snapshot();
        RegistrySnapshot same = snapshot();
        assertEquals(first.hash(), same.hash());

        String[] otherNames = {"minecraft:air", "minecraft:dirt", "minecraft:oak_log"};
        NbtCompound[] properties = {null, null,
                new NbtCompound().put("axis", new NbtString("x"))};
        String[] biomes = {"minecraft:plains", "minecraft:the_void"};
        RegistrySnapshot changed = RegistrySnapshot.of(otherNames, properties, biomes);
        assertNotEquals(first.hash(), changed.hash());
    }

    @Test
    void chunkBaselineRoundtripsIncludingSnapshot() {
        ChunkBaseline original = baseline(7L);
        ChunkBaseline decoded = ChunkBaseline.fromNbt(original.toNbt());

        assertEquals(original.x(), decoded.x());
        assertEquals(original.z(), decoded.z());
        assertEquals(original.receivedAtMillis(), decoded.receivedAtMillis());
        assertEquals(original.generation(), decoded.generation());
        assertArrayEquals(original.rawSectionBytes(), decoded.rawSectionBytes());
        assertEquals(original.heightmaps(), decoded.heightmaps());
        assertEquals(1, decoded.blockEntities().size());
        assertEquals("minecraft:chest", decoded.blockEntities().get(0).getString("id"));
        assertEquals(original.snapshot(), decoded.snapshot());
    }

    @Test
    void chunkDeltaRoundtrips() {
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(1))
                .put("Y", new NbtInt(64))
                .put("Z", new NbtInt(-2))
                .put("StateId", new NbtInt(17));
        ChunkDelta original = new ChunkDelta(42L, DeltaKind.BLOCK_UPDATE, payload);
        ChunkDelta decoded = ChunkDelta.fromNbt(original.toNbt());

        assertEquals(42L, decoded.sequence());
        assertEquals(DeltaKind.BLOCK_UPDATE, decoded.kind());
        assertEquals(payload, decoded.payload());
    }

    @Test
    void capturedChunkRoundtripsWithDeltasInOrder() {
        CapturedChunk original = new CapturedChunk(baseline(1L));
        original.appendDelta(new ChunkDelta(10L, DeltaKind.BLOCK_UPDATE, new NbtCompound()));
        original.appendDelta(new ChunkDelta(11L, DeltaKind.CHUNK_BIOMES,
                new NbtCompound().put("Data", new NbtString("biome-bytes"))));

        CapturedChunk decoded = CapturedChunk.fromNbt(original.toNbt());

        assertEquals(original.baseline().x(), decoded.baseline().x());
        assertEquals(2, decoded.deltaCount());
        assertEquals(DeltaKind.BLOCK_UPDATE, decoded.deltas().get(0).kind());
        assertEquals(DeltaKind.CHUNK_BIOMES, decoded.deltas().get(1).kind());
        assertEquals(11L, decoded.deltas().get(1).sequence());
        assertEquals("biome-bytes", decoded.deltas().get(1).payload().getString("Data"));
    }

    @Test
    void baselineWithoutSnapshotKeepsHashAndCounters() {
        NbtCompound shallow = baseline(2L).toNbt(false);
        assertNull(shallow.getCompound("Snapshot"));
        assertEquals(snapshot().hash(), shallow.getString("SnapshotHash"));
        assertEquals(3, ((NbtInt) shallow.get("SnapshotBlockStates")).value());
        assertEquals(2, ((NbtInt) shallow.get("SnapshotBiomes")).value());
        assertEquals(Arrays.asList("X", "Z", "ReceivedAt", "Generation", "RawSections",
                        "Heightmaps", "BlockEntities", "SnapshotHash", "SnapshotBlockStates", "SnapshotBiomes"),
                Arrays.asList(shallow.keys().toArray(new String[0])));
    }
}
