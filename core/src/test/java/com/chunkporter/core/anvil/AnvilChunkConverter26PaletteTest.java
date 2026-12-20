package com.chunkporter.core.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtString;

/**
 * 26.3 disk chunk palettes serialize BlockState.CODEC: a default state is a bare
 * string and a state with properties is {@code {id, properties}}. The canonical
 * form keeps {@code {Name, Properties}}.
 */
class AnvilChunkConverter26PaletteTest {

    @Test
    void normalizesStringAndIdPaletteEntriesToCanonicalForm() throws Exception {
        NbtCompound properties = new NbtCompound().put("axis", new NbtString("y"));
        NbtCompound log = new NbtCompound()
                .put("id", new NbtString("minecraft:oak_log"))
                .put("properties", properties);
        // A mixed 26.3 palette is serialized by ListTag as a compound list with
        // non-compound entries wrapped as {"": value}.
        NbtCompound wrappedStone = new NbtCompound().put("", new NbtString("minecraft:stone"));
        NbtList palette = new NbtList();
        palette.add(wrappedStone);
        palette.add(log);

        NbtCompound blockStates = new NbtCompound()
                .put("palette", palette)
                .put("data", new NbtLongArray(new long[] {0L, 5L}));
        NbtCompound section = new NbtCompound()
                .put("Y", new NbtByte((byte) 0))
                .put("block_states", blockStates)
                .put("biomes", new NbtCompound()
                        .put("palette", listOf(new NbtString("minecraft:plains"))));
        NbtList sections = new NbtList();
        sections.add(section);
        NbtCompound disk = new NbtCompound()
                .put("DataVersion", new NbtInt(5023))
                .put("Status", new NbtString("minecraft:full"))
                .put("sections", sections);

        NbtCompound canonical = AnvilChunkConverter.toCanonical(disk, null);

        assertEquals(ChunkCanonicalizer.DATA_VERSION,
                ((NbtInt) canonical.get("DataVersion")).value());
        NbtCompound canonicalSection = (NbtCompound) canonical.getList("sections").get(0);
        NbtCompound canonicalBlocks = canonicalSection.getCompound("block_states");
        NbtList canonicalPalette = canonicalBlocks.getList("palette");
        assertEquals(2, canonicalPalette.size());

        NbtCompound stone = (NbtCompound) canonicalPalette.get(0);
        assertEquals("minecraft:stone", stone.getString("Name"));
        assertFalse(stone.contains("Properties"));
        assertFalse(stone.contains("id"));

        NbtCompound canonicalLog = (NbtCompound) canonicalPalette.get(1);
        assertEquals("minecraft:oak_log", canonicalLog.getString("Name"));
        assertEquals("y", canonicalLog.getCompound("Properties").getString("axis"));
        assertFalse(canonicalLog.contains("id"));
        assertEquals(new NbtLongArray(new long[] {0L, 5L}), canonicalBlocks.get("data"));
    }

    @Test
    void readsAllStringPalette() throws Exception {
        NbtList palette = new NbtList();
        palette.add(new NbtString("minecraft:stone"));
        palette.add(new NbtString("minecraft:dirt"));
        NbtCompound section = new NbtCompound()
                .put("Y", new NbtByte((byte) 0))
                .put("block_states", new NbtCompound().put("palette", palette))
                .put("biomes", new NbtCompound()
                        .put("palette", listOf(new NbtString("minecraft:plains"))));
        NbtList sections = new NbtList();
        sections.add(section);
        NbtCompound disk = new NbtCompound().put("sections", sections);

        NbtCompound canonical = AnvilChunkConverter.toCanonical(disk, null);
        NbtList out = ((NbtCompound) ((NbtCompound) canonical.getList("sections").get(0))
                .getCompound("block_states")).getList("palette");
        assertEquals(2, out.size());
        assertEquals("minecraft:stone", ((NbtCompound) out.get(0)).getString("Name"));
        assertEquals("minecraft:dirt", ((NbtCompound) out.get(1)).getString("Name"));
    }

    @Test
    void treatsSingleEmptyKeyCompoundAsUnwrappedString() {
        // A canonical palette entry {"": "minecraft:stone"} is the 26.3 list wrapper.
        NbtList palette = new NbtList();
        palette.add(new NbtCompound().put("", new NbtString("minecraft:stone")));
        NbtCompound section = new NbtCompound()
                .put("Y", new NbtByte((byte) 0))
                .put("block_states", new NbtCompound().put("palette", palette))
                .put("biomes", new NbtCompound()
                        .put("palette", listOf(new NbtString("minecraft:plains"))));
        NbtList sections = new NbtList();
        sections.add(section);
        NbtCompound disk = new NbtCompound().put("sections", sections);
        try {
            NbtList out = ((NbtCompound) ((NbtCompound) AnvilChunkConverter.toCanonical(disk, null)
                    .getList("sections").get(0)).getCompound("block_states")).getList("palette");
            assertEquals("minecraft:stone", ((NbtCompound) out.get(0)).getString("Name"));
        } catch (CportFormatException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void rejectsPaletteEntryWithNeitherNameNorId() {
        NbtList palette = new NbtList();
        palette.add(new NbtCompound().put("properties", new NbtCompound()));
        NbtCompound section = new NbtCompound()
                .put("Y", new NbtByte((byte) 0))
                .put("block_states", new NbtCompound().put("palette", palette))
                .put("biomes", new NbtCompound()
                        .put("palette", listOf(new NbtString("minecraft:plains"))));
        NbtList sections = new NbtList();
        sections.add(section);
        NbtCompound disk = new NbtCompound().put("sections", sections);

        assertThrows(CportFormatException.class,
                () -> AnvilChunkConverter.toCanonical(disk, null));
    }

    private static NbtList listOf(NbtString value) {
        NbtList list = new NbtList();
        list.add(value);
        return list;
    }
}
