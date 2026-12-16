package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

class AnvilChunkConverterTest {

    @Test
    void stripsLightingAndRewritesStatusAndDataVersion() throws Exception {
        NbtCompound disk = diskChunk(
                section(0, blockPalette("minecraft:stone"), biomePalette("minecraft:plains"))
                        .put("BlockLight", new NbtByteArray(new byte[] {1, 2}))
                        .put("SkyLight", new NbtByteArray(new byte[] {3, 4})),
                section(-4, blockPalette("minecraft:air"), biomePalette("minecraft:plains"))
                        .put("BlockLight", new NbtByteArray(new byte[] {0})));
        disk.put(AnvilChunkConverter.IS_LIGHT_ON, new NbtByte((byte) 1));
        disk.put(AnvilChunkConverter.LEGACY_ENTITIES, new NbtList());
        disk.put("DataVersion", new NbtInt(9999));

        NbtCompound canonical = AnvilChunkConverter.toCanonical(disk, null);

        assertFalse(canonical.contains(AnvilChunkConverter.IS_LIGHT_ON));
        assertFalse(canonical.contains(AnvilChunkConverter.LEGACY_ENTITIES));
        assertEquals(ChunkCanonicalizer.DATA_VERSION,
                ((NbtInt) canonical.get("DataVersion")).value());
        assertEquals(ChunkCanonicalizer.STATUS,
                ((NbtString) canonical.get("Status")).value());

        NbtList sections = canonical.getList("sections");
        assertEquals(2, sections.size());
        for (NbtTag tag : sections) {
            NbtCompound section = (NbtCompound) tag;
            assertFalse(section.contains(AnvilChunkConverter.BLOCK_LIGHT));
            assertFalse(section.contains(AnvilChunkConverter.SKY_LIGHT));
        }
    }

    @Test
    void dropsLightOnlySectionsAroundBuildLimits() throws Exception {
        NbtCompound lightOnly = new NbtCompound()
                .put("Y", new NbtByte((byte) -5))
                .put("BlockLight", new NbtByteArray(new byte[] {1}))
                .put("SkyLight", new NbtByteArray(new byte[] {2}));
        NbtCompound real = section(0, blockPalette("minecraft:stone"),
                biomePalette("minecraft:plains"));

        NbtCompound canonical = AnvilChunkConverter.toCanonical(
                diskChunk(lightOnly, real), null);

        NbtList sections = canonical.getList("sections");
        assertEquals(1, sections.size());
        assertEquals(0, ((NbtByte) ((NbtCompound) sections.get(0)).get("Y")).value());
    }

    @Test
    void passesBlockPalettePropertiesAndBiomeStringsThroughVerbatim() throws Exception {
        NbtCompound properties = new NbtCompound()
                .put("facing", new NbtString("north"))
                .put("waterlogged", new NbtString("false"));
        NbtCompound paletteEntry = new NbtCompound()
                .put("Name", new NbtString("minecraft:oak_stairs"))
                .put("Properties", properties);
        NbtCompound stone = new NbtCompound().put("Name", new NbtString("minecraft:stone"));
        NbtCompound twoEntryPalette = new NbtCompound()
                .put("palette", listOf(stone, paletteEntry))
                .put("data", new NbtLongArray(new long[] {0L}));

        NbtCompound canonical = AnvilChunkConverter.toCanonical(
                diskChunk(section(0, twoEntryPalette,
                        biomePalette("minecraft:plains", "minecraft:desert"))),
                null);

        NbtCompound section = (NbtCompound) canonical.getList("sections").get(0);
        NbtCompound blockStates = section.getCompound("block_states");
        NbtList palette = blockStates.getList("palette");
        assertEquals(2, palette.size());
        assertEquals("minecraft:oak_stairs",
                ((NbtCompound) palette.get(1)).getString("Name"));
        assertEquals("north", ((NbtCompound) palette.get(1))
                .getCompound("Properties").getString("facing"));
        assertSame(properties, ((NbtCompound) palette.get(1)).get("Properties"),
                "palette must be passed through, not rebuilt");
        assertEquals(new NbtLongArray(new long[] {0L}), blockStates.get("data"));

        NbtList biomes = section.getCompound("biomes").getList("palette");
        assertEquals(2, biomes.size());
        assertEquals("minecraft:desert", ((NbtString) biomes.get(1)).value());
    }

    @Test
    void passesUnrelatedPersistentFieldsThrough() throws Exception {
        NbtCompound structures = new NbtCompound().put("starts", new NbtCompound());
        NbtList blockTicks = new NbtList();
        NbtCompound heightmaps = new NbtCompound()
                .put("WORLD_SURFACE", new NbtLongArray(new long[] {1L, 2L}));
        NbtList blockEntities = new NbtList();
        blockEntities.add(new NbtCompound()
                .put("id", new NbtString("minecraft:chest"))
                .put("x", new NbtInt(1)));

        NbtCompound disk = diskChunk(section(0, blockPalette("minecraft:stone"),
                biomePalette("minecraft:plains")));
        disk.put("structures", structures);
        disk.put("block_ticks", blockTicks);
        disk.put("Heightmaps", heightmaps);
        disk.put("block_entities", blockEntities);
        disk.put("xPos", new NbtInt(7));
        disk.put("InhabitedTime", new NbtInt(1234));

        NbtCompound canonical = AnvilChunkConverter.toCanonical(disk, null);

        assertSame(structures, canonical.get("structures"));
        assertSame(blockTicks, canonical.get("block_ticks"));
        assertSame(heightmaps, canonical.get("Heightmaps"));
        assertSame(blockEntities, canonical.get("block_entities"));
        assertEquals(7, ((NbtInt) canonical.get("xPos")).value());
        assertEquals(1234, ((NbtInt) canonical.get("InhabitedTime")).value());
    }

    @Test
    void mergesEntityListIntoCanonicalEntities() throws Exception {
        NbtCompound pig = new NbtCompound()
                .put("id", new NbtString("minecraft:pig"))
                .put("Pos", new NbtList());
        NbtCompound item = new NbtCompound()
                .put("id", new NbtString("minecraft:item"));

        NbtCompound canonical = AnvilChunkConverter.toCanonical(
                diskChunk(section(0, blockPalette("minecraft:stone"),
                        biomePalette("minecraft:plains"))),
                java.util.Arrays.asList(pig, item));

        NbtList entities = canonical.getList(AnvilChunkConverter.ENTITIES);
        assertNotNull(entities);
        assertEquals(2, entities.size());
        assertSame(pig, entities.get(0));
        assertSame(item, entities.get(1));
        assertFalse(canonical.contains(AnvilChunkConverter.LEGACY_ENTITIES));
    }

    @Test
    void absentEntitiesBecomeAnEmptyList() throws Exception {
        NbtCompound canonical = AnvilChunkConverter.toCanonical(
                diskChunk(section(0, blockPalette("minecraft:stone"),
                        biomePalette("minecraft:plains"))),
                null);

        NbtList entities = canonical.getList(AnvilChunkConverter.ENTITIES);
        assertNotNull(entities);
        assertTrue(entities.isEmpty());
    }

    @Test
    void numericBiomePaletteIsRejected() {
        NbtCompound section = section(0, blockPalette("minecraft:stone"), null);
        NbtCompound biomes = new NbtCompound();
        NbtList palette = new NbtList();
        palette.add(new NbtInt(1));
        biomes.put("palette", palette);
        section.put("biomes", biomes);

        CportFormatException failure = assertThrows(CportFormatException.class,
                () -> AnvilChunkConverter.toCanonical(diskChunk(section), null));
        assertTrue(failure.getMessage().contains("numeric biome"),
                failure.getMessage());
    }

    @Test
    void missingSectionsOrPaletteNameIsRejected() {
        NbtCompound noSections = new NbtCompound();
        CportFormatException missing = assertThrows(CportFormatException.class,
                () -> AnvilChunkConverter.toCanonical(noSections, null));
        assertTrue(missing.getMessage().contains("sections"), missing.getMessage());

        NbtCompound badPalette = blockPalette();
        badPalette.getList("palette").add(new NbtCompound());
        NbtCompound section = section(0, badPalette, biomePalette("minecraft:plains"));
        CportFormatException noName = assertThrows(CportFormatException.class,
                () -> AnvilChunkConverter.toCanonical(diskChunk(section), null));
        assertTrue(noName.getMessage().contains("Name"), noName.getMessage());
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AnvilChunkConverter.toCanonical(null, null));
        List<NbtCompound> withNull = new ArrayList<NbtCompound>();
        withNull.add(null);
        assertThrows(IllegalArgumentException.class,
                () -> AnvilChunkConverter.toCanonical(diskChunk(), withNull));
    }

    // ------------------------------------------------------------------ fixtures

    private static NbtCompound diskChunk(NbtCompound... sections) {
        NbtList list = new NbtList();
        for (NbtCompound section : sections) {
            list.add(section);
        }
        return new NbtCompound()
                .put("sections", list)
                .put("Heightmaps", new NbtCompound())
                .put("block_entities", new NbtList())
                .put("Status", new NbtString("minecraft:full"))
                .put("DataVersion", new NbtInt(3465));
    }

    private static NbtCompound section(int y, NbtCompound blockStates, NbtCompound biomes) {
        NbtCompound section = new NbtCompound()
                .put("Y", new NbtByte((byte) y))
                .put("block_states", blockStates);
        if (biomes != null) {
            section.put("biomes", biomes);
        }
        return section;
    }

    private static NbtCompound blockPalette(String... names) {
        NbtList palette = new NbtList();
        for (String name : names) {
            palette.add(new NbtCompound().put("Name", new NbtString(name)));
        }
        NbtCompound blockStates = new NbtCompound().put("palette", palette);
        if (names.length > 1) {
            blockStates.put("data", new NbtLongArray(new long[] {0L}));
        }
        return blockStates;
    }

    private static NbtCompound biomePalette(String... names) {
        NbtList palette = new NbtList();
        for (String name : names) {
            palette.add(new NbtString(name));
        }
        NbtCompound biomes = new NbtCompound().put("palette", palette);
        if (names.length > 1) {
            biomes.put("data", new NbtLongArray(new long[] {0L}));
        }
        return biomes;
    }

    private static NbtList listOf(NbtTag... tags) {
        NbtList list = new NbtList();
        for (NbtTag tag : tags) {
            list.add(tag);
        }
        return list;
    }
}
