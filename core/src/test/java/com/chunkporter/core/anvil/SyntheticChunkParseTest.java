package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.capture.ChunkBaseline;
import com.chunkporter.core.capture.ChunkDelta;
import com.chunkporter.core.capture.DeltaKind;
import com.chunkporter.core.capture.RegistrySnapshot;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;

/**
 * Synthetic replay coverage for the delta kinds the real dumps do not exercise
 * (notably {@code BLOCK_UPDATE}), plus palette growth forcing a bit-width change,
 * block-entity merge semantics and a full canonical parse of a one-section column.
 */
class SyntheticChunkParseTest {

    private static final int MIN_SECTION_Y = -4;
    private static final int SECTION_COUNT = 1;

    @Test
    void blockUpdateAddsPaletteEntryAndRePacks() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        DeltaReplayer replayer = replayer(sections, new ArrayList<NbtCompound>());

        replayer.applyAll(Collections.singletonList(blockUpdate(1, 0, -64, 0, 5)));

        PalettedContainerCodec blocks = sections.get(0).blockStates();
        assertEquals(3, blocks.paletteSize());
        assertEquals(5, blocks.paletteId(2));
        assertEquals(2, blocks.indexAt(0));
        assertEquals(4, blocks.canonicalBits());
    }

    @Test
    void paletteGrowthCrossesBitWidthAndRePacks() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        DeltaReplayer replayer = replayer(sections, new ArrayList<NbtCompound>());

        List<ChunkDelta> deltas = new ArrayList<ChunkDelta>();
        deltas.add(blockUpdate(1, 0, -64, 0, 5));
        deltas.add(sectionBlocksForNewStates(6, 15));
        replayer.applyAll(deltas);

        PalettedContainerCodec blocks = sections.get(0).blockStates();
        assertEquals(18, blocks.paletteSize(), "2 baseline + 1 + 15 new states");
        assertEquals(5, blocks.canonicalBits());
        long[] packed = blocks.canonicalData();
        assertEquals(GoldenDumpFixture.expectedLongs(4096, 5), packed.length);
    }

    @Test
    void blockEntityDataMergesByIdAndCoordinates() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        List<NbtCompound> entities = new ArrayList<NbtCompound>();
        NbtCompound chest = new NbtCompound()
                .put("id", new NbtString("minecraft:chest"))
                .put("x", new NbtInt(0)).put("y", new NbtInt(-64)).put("z", new NbtInt(0))
                .put("Items", new NbtList());
        entities.add(chest);

        DeltaReplayer replayer = replayer(sections, entities);
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(0)).put("Y", new NbtInt(-64)).put("Z", new NbtInt(0))
                .put("Type", new NbtString("minecraft:sign"))
                .put("Data", new NbtCompound().put("front_text", new NbtString("hello")));
        replayer.applyAll(Collections.singletonList(
                new ChunkDelta(1L, DeltaKind.BLOCK_ENTITY_DATA, payload)));

        assertEquals(1, entities.size(), "existing block entity is replaced, not appended");
        NbtCompound merged = entities.get(0);
        assertEquals("minecraft:chest", merged.getString("id"), "existing id is kept");
        assertEquals("hello", merged.getString("front_text"));
        assertEquals(0, ((NbtInt) merged.get("x")).value());
        assertEquals(-64, ((NbtInt) merged.get("y")).value());
        assertEquals(0, ((NbtInt) merged.get("z")).value());
    }

    @Test
    void blockEntityDataAppendsUnknownEntityWithPacketType() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        List<NbtCompound> entities = new ArrayList<NbtCompound>();

        DeltaReplayer replayer = replayer(sections, entities);
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(2)).put("Y", new NbtInt(-60)).put("Z", new NbtInt(3))
                .put("Type", new NbtString("minecraft:sign"))
                .put("Data", new NbtCompound().put("is_waxed", new NbtInt(1)));
        replayer.applyAll(Collections.singletonList(
                new ChunkDelta(1L, DeltaKind.BLOCK_ENTITY_DATA, payload)));

        assertEquals(1, entities.size());
        NbtCompound added = entities.get(0);
        assertEquals("minecraft:sign", added.getString("id"));
        assertEquals(2, ((NbtInt) added.get("x")).value());
        assertEquals(-60, ((NbtInt) added.get("y")).value());
        assertEquals(3, ((NbtInt) added.get("z")).value());
    }

    @Test
    void chunkBiomesReplacesContainers() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        DeltaReplayer replayer = replayer(sections, new ArrayList<NbtCompound>());

        long[] biomeData = {2L}; // cell 1 -> palette index 1
        byte[] biomeContainer = new WireBytes()
                .u8(1).varInt(2).varInt(3).varInt(4).varInt(1).longs(biomeData).bytes();
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(0)).put("Z", new NbtInt(0))
                .put("RawBiomes", new com.chunkporter.core.nbt.NbtByteArray(biomeContainer));
        replayer.applyAll(Collections.singletonList(
                new ChunkDelta(1L, DeltaKind.CHUNK_BIOMES, payload)));

        PalettedContainerCodec biomes = sections.get(0).biomes();
        assertEquals(2, biomes.paletteSize());
        assertEquals(3, biomes.paletteId(0));
        assertEquals(4, biomes.paletteId(1));
        assertEquals(1, biomes.indexAt(1));
    }

    @Test
    void fullCanonicalParseOfOneSectionColumn() throws Exception {
        CapturedChunk chunk = syntheticChunk();
        NbtCompound data = CanonicalChunkParser.toCanonical(chunk, MIN_SECTION_Y, SECTION_COUNT);

        NbtList sections = data.getList("sections");
        assertEquals(1, sections.size());
        NbtCompound section = (NbtCompound) sections.get(0);
        assertEquals((byte) -4, ((com.chunkporter.core.nbt.NbtByte) section.get("Y")).value());

        NbtCompound blocks = section.getCompound("block_states");
        assertEquals(18, blocks.getList("palette").size());
        assertEquals(GoldenDumpFixture.expectedLongs(4096, 5),
                ((NbtLongArray) blocks.get("data")).value().length);
        assertEquals("minecraft:state_5", GoldenDumpFixture.blockStateName(data, 0, -64, 0));
        assertEquals("minecraft:state_6", GoldenDumpFixture.blockStateName(data, 1, -63, 0));
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 15, -64, 15));

        NbtCompound biomes = section.getCompound("biomes");
        NbtList biomePalette = biomes.getList("palette");
        assertEquals(2, biomePalette.size());
        assertEquals("minecraft:biome_3", ((NbtString) biomePalette.get(0)).value());
        assertEquals("minecraft:biome_4", ((NbtString) biomePalette.get(1)).value());
        assertEquals(1, ((NbtLongArray) biomes.get("data")).value().length);

        NbtList entities = data.getList("block_entities");
        assertEquals(2, entities.size());
        assertEquals("minecraft:chest", ((NbtCompound) entities.get(0)).getString("id"));
        assertNotNull(((NbtCompound) entities.get(0)).getCompound("front_text"));
        assertEquals("minecraft:sign", ((NbtCompound) entities.get(1)).getString("id"));

        assertEquals(ChunkCanonicalizer.DATA_VERSION,
                ((NbtInt) data.get("DataVersion")).value());
        assertEquals(ChunkCanonicalizer.STATUS, data.getString("Status"));
        assertTrue(data.getList("Entities").isEmpty());
    }

    @Test
    void untouchedSectionDataIsPassedThroughVerbatim() throws Exception {
        long[] original = new long[256];
        original[0] = 0x10L;
        original[255] = 0x1L << 60;
        byte[] raw = sectionBytes(original);
        ChunkBaseline baseline = new ChunkBaseline(0, 0, 0L, raw,
                new NbtCompound(), Collections.<NbtCompound>emptyList(),
                snapshot(), 1L);
        NbtCompound data = CanonicalChunkParser.toCanonical(
                new CapturedChunk(baseline), MIN_SECTION_Y, SECTION_COUNT);

        NbtCompound blocks = GoldenDumpFixture.section(data, -4).getCompound("block_states");
        long[] canonical = ((NbtLongArray) blocks.get("data")).value();
        assertEquals(original.length, canonical.length);
        for (int i = 0; i < original.length; i++) {
            assertEquals(original[i], canonical[i], "long " + i + " is unchanged");
        }
    }

    @Test
    void outOfOrderSequencesAreRejected() throws Exception {
        List<ChunkSectionCodec> sections = baselineSections();
        DeltaReplayer replayer = replayer(sections, new ArrayList<NbtCompound>());
        List<ChunkDelta> deltas = new ArrayList<ChunkDelta>();
        deltas.add(blockUpdate(5, 0, -64, 0, 5));
        deltas.add(blockUpdate(4, 1, -64, 0, 6));
        org.junit.jupiter.api.Assertions.assertThrows(
                com.chunkporter.core.cport.CportFormatException.class,
                () -> replayer.applyAll(deltas));
    }

    // ------------------------------------------------------------------ fixtures

    private static RegistrySnapshot snapshot() {
        String[] names = new String[64];
        for (int i = 0; i < names.length; i++) {
            names[i] = "minecraft:state_" + i;
        }
        String[] biomes = new String[8];
        for (int i = 0; i < biomes.length; i++) {
            biomes[i] = "minecraft:biome_" + i;
        }
        return RegistrySnapshot.of(names, new NbtCompound[names.length], biomes);
    }

    private static byte[] sectionBytes(long[] blockData) {
        WireBytes bytes = new WireBytes();
        bytes.u16(0);                                   // non-empty block count
        bytes.u8(4).varInt(2).varInt(0).varInt(1);      // block palette [0, 1]
        bytes.varInt(blockData.length).longs(blockData);
        bytes.u8(0).varInt(0).varInt(0);                // single-value biome 0
        return bytes.bytes();
    }

    private static List<ChunkSectionCodec> baselineSections() throws Exception {
        return new ArrayList<ChunkSectionCodec>(
                ChunkSectionCodec.readAll(sectionBytes(new long[256]), SECTION_COUNT));
    }

    private static DeltaReplayer replayer(List<ChunkSectionCodec> sections,
                                          List<NbtCompound> entities) {
        return new DeltaReplayer(0, 0, MIN_SECTION_Y, SECTION_COUNT, sections, entities, snapshot());
    }

    private static ChunkDelta blockUpdate(long sequence, int x, int y, int z, int stateId) {
        NbtCompound payload = new NbtCompound()
                .put("X", new NbtInt(x)).put("Y", new NbtInt(y)).put("Z", new NbtInt(z))
                .put("StateId", new NbtInt(stateId));
        return new ChunkDelta(sequence, DeltaKind.BLOCK_UPDATE, payload);
    }

    private static ChunkDelta sectionBlocksForNewStates(int firstState, int count) {
        NbtList updates = new NbtList();
        for (int i = 0; i < count; i++) {
            int localX = i + 1;
            int worldY = -63;
            updates.add(new NbtCompound()
                    .put("X", new NbtInt(localX))
                    .put("Y", new NbtInt(worldY))
                    .put("Z", new NbtInt(0))
                    .put("StateId", new NbtInt(firstState + i)));
        }
        NbtCompound payload = new NbtCompound().put("Updates", updates);
        return new ChunkDelta(2L, DeltaKind.SECTION_BLOCKS_UPDATE, payload);
    }

    private static CapturedChunk syntheticChunk() {
        byte[] raw = sectionBytes(new long[256]);
        NbtCompound heightmaps = new NbtCompound().put("MOTION_BLOCKING", new NbtInt(7));
        List<NbtCompound> entities = new ArrayList<NbtCompound>();
        entities.add(new NbtCompound()
                .put("id", new NbtString("minecraft:chest"))
                .put("x", new NbtInt(0)).put("y", new NbtInt(-64)).put("z", new NbtInt(0))
                .put("Items", new NbtList()));
        ChunkBaseline baseline = new ChunkBaseline(0, 0, 1L, raw, heightmaps, entities,
                snapshot(), 1L);
        CapturedChunk chunk = new CapturedChunk(baseline);

        chunk.appendDelta(blockUpdate(1, 0, -64, 0, 5));
        chunk.appendDelta(sectionBlocksForNewStates(6, 15));
        chunk.appendDelta(blockUpdate(3, 15, -64, 15, 1));
        chunk.appendDelta(new ChunkDelta(4, DeltaKind.BLOCK_ENTITY_DATA, new NbtCompound()
                .put("X", new NbtInt(0)).put("Y", new NbtInt(-64)).put("Z", new NbtInt(0))
                .put("Type", new NbtString("minecraft:sign"))
                .put("Data", new NbtCompound().put("front_text",
                        new NbtCompound().put("messages", new NbtString("hello"))))));
        chunk.appendDelta(new ChunkDelta(5, DeltaKind.BLOCK_ENTITY_DATA, new NbtCompound()
                .put("X", new NbtInt(2)).put("Y", new NbtInt(-60)).put("Z", new NbtInt(3))
                .put("Type", new NbtString("minecraft:sign"))
                .put("Data", new NbtCompound().put("is_waxed", new NbtInt(1)))));
        byte[] biomeContainer = new WireBytes()
                .u8(1).varInt(2).varInt(3).varInt(4).varInt(1).longs(new long[] {2L}).bytes();
        chunk.appendDelta(new ChunkDelta(6, DeltaKind.CHUNK_BIOMES, new NbtCompound()
                .put("X", new NbtInt(0)).put("Z", new NbtInt(0))
                .put("RawBiomes", new com.chunkporter.core.nbt.NbtByteArray(biomeContainer))));
        return chunk;
    }
}
