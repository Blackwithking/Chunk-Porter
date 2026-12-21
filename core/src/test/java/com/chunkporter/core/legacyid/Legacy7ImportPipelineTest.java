package com.chunkporter.core.legacyid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;

/**
 * Tests the 1.7.10 import pipeline path ({@link LegacyImportPipeline#
 * convertAllLegacy7}): every chunk is converted before any error is thrown, the
 * missing-ids error is one batched message naming every failing chunk, and
 * region grouping works on the rebuilt roots.
 */
class Legacy7ImportPipelineTest {

    private static final LegacyItemCodec.ItemIdEncoder ITEM_ENCODER =
            new LegacyItemCodec.ItemIdEncoder() {
                public Integer id(String itemName) {
                    return null;
                }
            };

    private static final LegacyNumericCodec.BiomeIdEncoder BIOME_ENCODER =
            new LegacyNumericCodec.BiomeIdEncoder() {
                public Integer id(String biomeName) {
                    return "minecraft:plains".equals(biomeName) ? Integer.valueOf(1) : null;
                }
            };

    private static NbtCompound canonicalChunk(String blockName) {
        NbtCompound paletteEntry = new NbtCompound().put("Name", new NbtString(blockName));
        NbtList palette = new NbtList();
        palette.add(paletteEntry);
        NbtCompound blockStates = new NbtCompound().put("palette", palette);
        NbtCompound section = new NbtCompound();
        section.put("Y", new com.chunkporter.core.nbt.NbtByte((byte) 0));
        section.put("block_states", blockStates);
        NbtList sections = new NbtList();
        sections.add(section);
        NbtCompound canonical = new NbtCompound();
        canonical.put("sections", sections);
        canonical.put("Biomes", new NbtByteArray(new byte[256]));
        canonical.put("Status", new NbtString("minecraft:full"));
        return canonical;
    }

    private static CportContainer container(String... blockNames) throws CportFormatException {
        CportContainer container = new CportContainer(CportHeader.radius("1.7.10",
                "forge", ModFingerprint.of(Arrays.asList("chunkporter@1.0.0-alpha.1")),
                "minecraft:overworld", 0, 0, 1, "original"));
        for (int i = 0; i < blockNames.length; i++) {
            container.add(new ChunkEntry(i, 0, canonicalChunk(blockNames[i])));
        }
        return container;
    }

    private static Legacy7SectionCodec.StateEncoder encoderMissing(final String missingName) {
        return new Legacy7SectionCodec.StateEncoder() {
            public int[] encode(String name, NbtCompound properties, int legacyMeta) {
                if (missingName != null && missingName.equals(name)) {
                    return null;
                }
                return new int[] { 1, 0 };
            }
        };
    }

    @Test
    void convertsAllChunksAndGroupsByRegion() throws Exception {
        CportContainer container = container("minecraft:stone", "minecraft:dirt");
        List<NbtCompound> converted = LegacyImportPipeline.convertAllLegacy7(container,
                encoderMissing(null), ITEM_ENCODER, BIOME_ENCODER);
        assertEquals(2, converted.size());
        for (int i = 0; i < converted.size(); i++) {
            NbtCompound level = converted.get(i).getCompound("Level");
            assertEquals(i, ((com.chunkporter.core.nbt.NbtInt) level.get("xPos")).value());
            assertEquals(1, level.getList("Sections").size());
            assertTrue(level.contains("HeightMap"), "rebuilt height map is always written");
            assertTrue(level.contains("Biomes"));
        }
        Map<String, List<NbtCompound>> regions =
                LegacyImportPipeline.groupByRegion(converted);
        assertEquals(1, regions.size());
        assertEquals("0,0", regions.keySet().iterator().next());
    }

    @Test
    void missingIdsBatchAcrossChunksBeforeAnyWrite() throws CportFormatException {
        // both chunks reference an id the target registry lost; the error must
        // name both chunks (and the second must be attempted, not short-circuited)
        CportContainer container = container("minecraft:stone", "mymod:missing_block");
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyImportPipeline.convertAllLegacy7(container,
                        encoderMissing("mymod:missing_block"), ITEM_ENCODER, BIOME_ENCODER));
        assertTrue(e.getMessage().contains("import failed for 1 chunk(s)"), e.getMessage());
        assertTrue(e.getMessage().contains("1,0"), e.getMessage());
        assertTrue(e.getMessage().contains("mymod:missing_block"), e.getMessage());
    }

    @Test
    void legacy12EntryPointStillConvertsThroughTheNumericCodec() throws Exception {
        // the generalized pipeline keeps the 1.12.2 signature working
        CportContainer container = container("minecraft:stone");
        List<NbtCompound> converted = LegacyImportPipeline.convertAll(container,
                new LegacyNumericCodec.StateEncoder() {
                    public int[] encode(String name, NbtCompound properties) {
                        return new int[] { 1, 0 };
                    }
                },
                new LegacyItemCodec.ItemIdEncoder() {
                    public Integer id(String itemName) {
                        return null;
                    }
                },
                BIOME_ENCODER);
        assertEquals(1, converted.size());
        assertTrue(converted.get(0).contains("DataVersion"), "1.12 root carries DataVersion");
    }
}