package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.capture.CapturedChunk;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * End-to-end parse of the three real 1.20.1 capture dumps: the canonical chunk must
 * have 24 sections, fully resolvable palettes, correctly sized packed data arrays,
 * namespaced biome ids, {@code Status}/{@code DataVersion}, and no lighting anywhere.
 */
class GoldenCaptureParseTest {

    @Test
    void plainDumpParsesToCanonicalChunk() throws Exception {
        CapturedChunk chunk = GoldenDumpFixture.load(GoldenDumpFixture.PLAIN_DUMP);
        NbtCompound data = CanonicalChunkParser.toCanonical(chunk);

        assertCanonicalRoot(data);
        assertEquals(24, data.getList("sections").size());
        assertEquals(0, data.getList("block_entities").size());
        assertSectionShape(data);
        System.out.println("GOLDEN plain " + GoldenDumpFixture.PLAIN_DUMP
                + ": sections=" + data.getList("sections").size()
                + " blockEntities=0 deltas=0");
    }

    @Test
    void blockEntityDumpKeepsAbsoluteBlockEntity() throws Exception {
        CapturedChunk chunk = GoldenDumpFixture.load(GoldenDumpFixture.BLOCK_ENTITY_DUMP);
        NbtCompound data = CanonicalChunkParser.toCanonical(chunk);

        assertCanonicalRoot(data);
        assertSectionShape(data);
        NbtList entities = data.getList("block_entities");
        assertEquals(1, entities.size());
        NbtCompound entity = (NbtCompound) entities.get(0);
        assertEquals("minecraft:sign", entity.getString("id"));
        assertEquals(1, intValue(entity, "x"));
        assertEquals(-60, intValue(entity, "y"));
        assertEquals(1, intValue(entity, "z"));

        NbtCompound blockStates = GoldenDumpFixture.section(data, -4).getCompound("block_states");
        assertEquals(4, blockStates.getList("palette").size());
        long[] packed = ((NbtLongArray) blockStates.get("data")).value();
        assertEquals(GoldenDumpFixture.expectedLongs(4096, 4), packed.length);

        boolean propertiesSeen = false;
        for (NbtTag tag : blockStates.getList("palette")) {
            NbtCompound entry = (NbtCompound) tag;
            if ("minecraft:state_1".equals(entry.getString("Name"))) {
                assertEquals("x", entry.getCompound("Properties").getString("axis"));
                propertiesSeen = true;
            }
        }
        assertTrue(propertiesSeen, "state id 1 carries a Properties compound");

        NbtCompound biomes = GoldenDumpFixture.biomes(data, -4);
        assertEquals(2, biomes.getList("palette").size());
        assertEquals(GoldenDumpFixture.expectedLongs(64, 1),
                ((NbtLongArray) biomes.get("data")).value().length);

        System.out.println("GOLDEN block-entity " + GoldenDumpFixture.BLOCK_ENTITY_DUMP
                + ": sections=24 blockEntities=1 blockPalette="
                + blockStates.getList("palette").size()
                + " biomePalette=" + biomes.getList("palette").size());
    }

    @Test
    void deltaDumpReplaysBlocksBiomesAndBlockEntity() throws Exception {
        CapturedChunk chunk = GoldenDumpFixture.load(GoldenDumpFixture.DELTA_DUMP);
        assertEquals(6, chunk.deltaCount());
        NbtCompound data = CanonicalChunkParser.toCanonical(chunk);

        assertCanonicalRoot(data);
        assertSectionShape(data);

        // SECTION_BLOCKS_UPDATE: state 519 (and one state-1 block) written at Y=-60.
        assertEquals("minecraft:state_519", GoldenDumpFixture.blockStateName(data, 26, -60, 0));
        assertEquals("minecraft:state_519", GoldenDumpFixture.blockStateName(data, 22, -60, 4));
        assertEquals("minecraft:state_1", GoldenDumpFixture.blockStateName(data, 20, -60, 0));
        assertEquals("minecraft:state_4303", GoldenDumpFixture.blockStateName(data, 21, -60, 1));

        // Palette grew from the wire's 2 entries to 4 (two updates add new states).
        NbtCompound blockStates = GoldenDumpFixture.section(data, -4).getCompound("block_states");
        assertEquals(4, blockStates.getList("palette").size());
        assertEquals(GoldenDumpFixture.expectedLongs(4096, 4),
                ((NbtLongArray) blockStates.get("data")).value().length);

        // CHUNK_BIOMES: the biome container of section -4 was replaced.
        NbtCompound biomes = GoldenDumpFixture.biomes(data, -4);
        NbtList biomePalette = biomes.getList("palette");
        assertEquals(2, biomePalette.size());
        assertEquals("minecraft:biome_56", ((NbtString) biomePalette.get(0)).value());
        assertEquals("minecraft:biome_14", ((NbtString) biomePalette.get(1)).value());
        assertEquals(GoldenDumpFixture.expectedLongs(64, 1),
                ((NbtLongArray) biomes.get("data")).value().length);

        // BLOCK_ENTITY_DATA: the sign update is appended with absolute coords and id.
        NbtList entities = data.getList("block_entities");
        assertEquals(1, entities.size());
        NbtCompound sign = (NbtCompound) entities.get(0);
        assertEquals("minecraft:sign", sign.getString("id"));
        assertEquals(21, intValue(sign, "x"));
        assertEquals(-60, intValue(sign, "y"));
        assertEquals(1, intValue(sign, "z"));
        assertNotNull(sign.getCompound("front_text"), "sign text payload was merged");
        assertNotNull(sign.get("is_waxed"), "sign payload field was merged");

        System.out.println("GOLDEN delta " + GoldenDumpFixture.DELTA_DUMP
                + ": sections=24 deltas=6 blockPalette=4 biomePalette=2 blockEntities=1");
    }

    // ------------------------------------------------------------------- helpers

    private static void assertCanonicalRoot(NbtCompound data) {
        assertEquals(ChunkCanonicalizer.STATUS, data.getString("Status"));
        assertEquals(ChunkCanonicalizer.DATA_VERSION, intValue(data, "DataVersion"));
        assertNotNull(data.getCompound("Heightmaps"), "Heightmaps compound is present");
        assertNotNull(data.getList("Entities"), "Entities list is present");
        assertNotNull(data.getList("block_entities"), "block_entities list is present");
        assertFalse(data.contains("isLightOn"), "no isLightOn field");
    }

    private static void assertSectionShape(NbtCompound data) {
        NbtList sections = data.getList("sections");
        assertEquals(24, sections.size());
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound section = (NbtCompound) sections.get(i);
            assertEquals((byte) (-4 + i), ((NbtByte) section.get("Y")).value());
            assertEquals(3, section.size(), "section has only Y/block_states/biomes");
            assertFalse(section.contains("SkyLight"), "no SkyLight");
            assertFalse(section.contains("BlockLight"), "no BlockLight");

            NbtList blockPalette = section.getCompound("block_states").getList("palette");
            assertTrue(blockPalette.size() >= 1, "block palette is never empty");
            for (NbtTag tag : blockPalette) {
                String name = ((NbtCompound) tag).getString("Name");
                assertNamespaced(name);
            }
            assertPacked(blockPalette.size(), 4096, 4, section.getCompound("block_states"));

            NbtList biomePalette = section.getCompound("biomes").getList("palette");
            assertTrue(biomePalette.size() >= 1, "biome palette is never empty");
            for (NbtTag tag : biomePalette) {
                assertNamespaced(((NbtString) tag).value());
            }
            assertPacked(biomePalette.size(), 64, 1, section.getCompound("biomes"));
        }
    }

    private static void assertPacked(int paletteSize, int entries, int minBits,
                                     NbtCompound container) {
        int bits = GoldenDumpFixture.canonicalBits(paletteSize, minBits);
        if (bits == 0) {
            assertNull(container.get("data"), "single-valued palette omits data");
        } else {
            assertNotNull(container.get("data"), "multi-entry palette has data");
            assertEquals(GoldenDumpFixture.expectedLongs(entries, bits),
                    ((NbtLongArray) container.get("data")).value().length);
        }
    }

    private static void assertNamespaced(String value) {
        assertNotNull(value);
        assertFalse(value.isEmpty());
        assertTrue(value.indexOf(':') > 0, "namespaced id: " + value);
    }

    private static int intValue(NbtCompound compound, String key) {
        return ((NbtInt) compound.get(key)).value();
    }
}
