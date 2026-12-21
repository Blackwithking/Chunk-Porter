package com.chunkporter.core.legacyid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;

/**
 * Tests the 1.12.2 chunk-packet wire parser: section layout, straddling packing,
 * global-palette handling, skylight presence, biome tail, delta merging and the
 * missing-global-id error contract.
 */
class LegacyWireCodecTest {

    /** Synthetic global state id space: globalId = blockId * 16 + meta. */
    private static final LegacyWireCodec.GlobalStateMapper MAPPER =
            new LegacyWireCodec.GlobalStateMapper() {
                public int[] blockIdMeta(int globalStateId) {
                    if (globalStateId < 0 || globalStateId > 4095 * 16) {
                        return null;
                    }
                    return new int[] { globalStateId >> 4, globalStateId & 0xF };
                }
            };

    // ------------------------------------------------------------ packing

    /** 1.12 BitArray packing: entries straddle long boundaries. */
    private static long[] packStraddling(int[] values, int bits) {
        int totalBits = values.length * bits;
        long[] out = new long[(totalBits + 63) >>> 6];
        long mask = bits >= 64 ? -1L : (1L << bits) - 1L;
        for (int i = 0; i < values.length; i++) {
            long value = values[i] & mask;
            int bitIndex = i * bits;
            int longIndex = bitIndex >>> 6;
            int shift = bitIndex & 63;
            out[longIndex] |= value << shift;
            if (shift + bits > 64) {
                out[longIndex + 1] |= value >>> (64 - shift);
            }
        }
        return out;
    }

    private static void putInt(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static void putVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static void putLong(ByteArrayOutputStream out, long value) {
        for (int i = 7; i >= 0; i--) {
            out.write((int) ((value >>> (8 * i)) & 0xFF));
        }
    }

    private static void putSection(ByteArrayOutputStream out, int bits, int[] palette,
            int[] cells, boolean skyLight) {
        out.write(bits);
        putVarInt(out, palette.length);
        for (int id : palette) {
            putVarInt(out, id);
        }
        long[] storage = packStraddling(cells, bits);
        putVarInt(out, storage.length);
        for (long l : storage) {
            putLong(out, l);
        }
        byte[] lights = new byte[2048];
        out.write(lights, 0, lights.length); // BlockLight
        if (skyLight) {
            out.write(lights, 0, lights.length); // SkyLight
        }
    }

    // ------------------------------------------------------------ parse tests

    @Test
    void parsesFullChunkWithPaletteAndGlobalPalette() throws Exception {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        // section Y=0: 4-bit palette with 3 global ids
        int[] cells0 = new int[4096];
        for (int i = 0; i < cells0.length; i++) {
            cells0[i] = i % 3;
        }
        putSection(wire, 4, new int[] { 0x101, 0x202, 0x303 }, cells0, true);
        // section Y=1: global palette (bits > 8, paletteSize 0), modded ids > 255;
        // 15 bits so both global ids fit (1.12 grows bits to log2(registry size))
        int[] cells1 = new int[4096];
        cells1[100] = 0x5a10; // block 1441 (0x5a1), meta 0
        cells1[200] = 0x5a21; // block 1442 (0x5a2), meta 1
        putSection(wire, 15, new int[0], cells1, true);
        byte[] biomes = new byte[256];
        biomes[0] = 1;
        wire.write(biomes);

        NbtCompound root = LegacyWireCodec.toLegacyRoot(3, -4, true, 0b11,
                wire.toByteArray(), true, 1343, MAPPER, null);

        assertEquals(1343, ((NbtInt) root.get("DataVersion")).value());
        NbtCompound level = root.getCompound("Level");
        assertEquals(3, ((NbtInt) level.get("xPos")).value());
        assertEquals(-4, ((NbtInt) level.get("zPos")).value());
        NbtList sections = level.getList("Sections");
        assertEquals(2, sections.size());
        NbtCompound s0 = (NbtCompound) sections.get(0);
        byte[] blocks0 = ((NbtByteArray) s0.get("Blocks")).value();
        assertEquals(0x30, blocks0[5] & 0xFF); // palette[2] = 0x303 -> block 48
        assertEquals(0x10, blocks0[6] & 0xFF); // palette[0] = 0x101 -> block 16
        assertEquals(0x20, blocks0[7] & 0xFF); // palette[1] = 0x202 -> block 32
        assertEquals(3, (((NbtByteArray) s0.get("Data")).value()[2] >>> 4) & 0xF);
        assertEquals(1, ((NbtByteArray) s0.get("Data")).value()[3] & 0x0F);
        assertEquals(2, (((NbtByteArray) s0.get("Data")).value()[3] >>> 4) & 0xF);
        NbtCompound s1 = (NbtCompound) sections.get(1);
        byte[] blocks1 = ((NbtByteArray) s1.get("Blocks")).value();
        assertEquals(0xa1, blocks1[100] & 0xFF);
        assertEquals(0xa2, blocks1[200] & 0xFF);
        assertEquals(5, ((NbtByteArray) s1.get("Add")).value()[50] & 0x0F); // cell 100 high id nibble
        assertEquals(1, ((NbtByteArray) s1.get("Data")).value()[100] & 0x0F); // cell 200 meta
        byte[] biomesOut = ((NbtByteArray) level.get("Biomes")).value();
        assertEquals(1, biomesOut[0]);
        assertEquals(256, biomesOut.length);
        // tile entity list defaults to empty
        assertEquals(0, level.getList("TileEntities").size());
    }

    @Test
    void withoutSkyLightParsesSameSections() throws Exception {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        // palette-backed storage holds palette indices, not global ids
        int[] cells = new int[4096];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = i % 2;
        }
        putSection(wire, 4, new int[] { 0x000, 0x101 }, cells, false);

        NbtCompound root = LegacyWireCodec.toLegacyRoot(0, 0, false, 1,
                wire.toByteArray(), false, 1343, MAPPER, null);
        NbtCompound section = (NbtCompound) root.getCompound("Level").getList("Sections").get(0);
        assertEquals(0, ((NbtByteArray) section.get("Blocks")).value()[0] & 0xFF);
        assertEquals(0x10, ((NbtByteArray) section.get("Blocks")).value()[1] & 0xFF); // 0x101 -> block 16
    }

    @Test
    void missingGlobalIdsAreBatchedIntoOneError() {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        int[] cells = new int[4096];
        cells[10] = 0; // resolves (0x101)
        cells[20] = 1; // missing
        cells[30] = 2; // missing
        putSection(wire, 4, new int[] { 0x101, 0x99999, 0x88888 }, cells, false);
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyWireCodec.toLegacyRoot(0, 0, false, 1, wire.toByteArray(),
                        false, 1343, MAPPER, null));
        String message = e.getMessage();
        assertTrue(message.contains("global state id 629145"), message);
        assertTrue(message.contains("global state id 559240"), message);
        assertTrue(!message.contains("cell 10"), message);
    }

    @Test
    void truncatedBufferIsRejectedNotHalfParsed() {
        // storage count 1 but the 8-byte long is cut off after 4 bytes
        byte[] buffer = new byte[] { 4, 1, 1, 1, 1, 2, 3, 4 };
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyWireCodec.toLegacyRoot(0, 0, false, 1, buffer, false, 1343,
                        MAPPER, null));
        assertTrue(e.getMessage().contains("truncated"), e.getMessage());
    }

    // ------------------------------------------------------------ merge tests

    private static NbtCompound baselineRoot() {
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(1343));
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(1));
        level.put("zPos", new NbtInt(2));
        level.put("Biomes", new NbtByteArray(new byte[256]));
        NbtList sections = new NbtList();
        int[] ids0 = new int[4096];
        for (int i = 0; i < ids0.length; i++) {
            ids0[i] = (0x001) | (1 << 16);
        }
        sections.add(LegacyNumericCodec.buildLegacySection(0, ids0));
        level.put("Sections", sections);
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("minecraft:chest"));
        chest.put("x", new NbtInt(16));
        chest.put("y", new NbtInt(0));
        chest.put("z", new NbtInt(32));
        NbtList tileEntities = new NbtList();
        tileEntities.add(chest);
        level.put("TileEntities", tileEntities);
        root.put("Level", level);
        return root;
    }

    private static NbtCompound deltaRoot(int y, int idWithMeta, int newBiome) {
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(1343));
        NbtCompound level = new NbtCompound();
        int[] ids = new int[4096];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = idWithMeta;
        }
        NbtList sections = new NbtList();
        sections.add(LegacyNumericCodec.buildLegacySection(y, ids));
        level.put("Sections", sections);
        byte[] biomes = new byte[256];
        biomes[42] = (byte) newBiome;
        level.put("Biomes", new NbtByteArray(biomes));
        root.put("Level", level);
        return root;
    }

    @Test
    void deltaReplacesOnlyItsSectionsAndLists() throws Exception {
        NbtCompound baseline = baselineRoot();
        LegacyWireCodec.mergeDelta(baseline, deltaRoot(1, 0x200 | (2 << 16), 9));

        NbtList sections = baseline.getCompound("Level").getList("Sections");
        assertEquals(2, sections.size());
        NbtCompound s0 = (NbtCompound) sections.get(0);
        NbtCompound s1 = (NbtCompound) sections.get(1);
        assertEquals(0, ((NbtByte) s0.get("Y")).value());
        assertEquals(1, ((NbtByte) s1.get("Y")).value());
        assertEquals(0x01, ((NbtByteArray) s0.get("Blocks")).value()[0] & 0xFF);
        assertEquals(0x00, ((NbtByteArray) s1.get("Blocks")).value()[0] & 0xFF);
        assertEquals(2, ((NbtByteArray) s1.get("Data")).value()[0] & 0x0F);
        assertEquals(9, ((NbtByteArray) baseline.getCompound("Level").get("Biomes")).value()[42]);
        // baseline tile entities survive a delta without a TileEntities list
        assertEquals(1, baseline.getCompound("Level").getList("TileEntities").size());
    }

    @Test
    void tileEntityMergeReplacesByPosition() throws Exception {
        NbtCompound baseline = baselineRoot();
        NbtCompound updated = new NbtCompound();
        updated.put("id", new NbtString("minecraft:chest"));
        updated.put("Items", new NbtList());
        LegacyWireCodec.mergeTileEntity(baseline, 16, 0, 32, updated);
        NbtList tileEntities = baseline.getCompound("Level").getList("TileEntities");
        assertEquals(1, tileEntities.size());
        NbtCompound merged = (NbtCompound) tileEntities.get(0);
        assertEquals(16, ((NbtInt) merged.get("x")).value());
        assertEquals(0, ((NbtInt) merged.get("y")).value());
        assertEquals(32, ((NbtInt) merged.get("z")).value());
        assertTrue(merged.contains("Items"));

        NbtCompound furnace = new NbtCompound();
        furnace.put("id", new NbtString("minecraft:furnace"));
        LegacyWireCodec.mergeTileEntity(baseline, 16, 5, 32, furnace);
        assertEquals(2, baseline.getCompound("Level").getList("TileEntities").size());
    }

    // ------------------------------------------------------------ replay tests

    private static NbtCompound record(int kind, int seq, int x, int z, NbtCompound data) {
        NbtCompound record = new NbtCompound();
        record.put("Kind", new NbtInt(kind));
        record.put("Seq", new NbtInt(seq));
        record.put("X", new NbtInt(x));
        record.put("Z", new NbtInt(z));
        record.put("Data", data);
        return record;
    }

    @Test
    void replayAppliesBaselineThenDeltaThenTileEntity() throws Exception {
        List<NbtCompound> records = new ArrayList<NbtCompound>();
        records.add(record(LegacyCaptureReplay.KIND_BASELINE, 0, 1, 2, baselineRoot()));
        records.add(record(LegacyCaptureReplay.KIND_CHUNK_DELTA, 2, 1, 2,
                deltaRoot(1, 0x202, 9)));
        NbtCompound be = new NbtCompound();
        be.put("id", new NbtString("minecraft:chest"));
        be.put("Items", new NbtList());
        NbtCompound teRecord = record(LegacyCaptureReplay.KIND_TILE_ENTITY, 1, 16, 32, be);
        teRecord.put("Y", new NbtInt(0));
        records.add(teRecord);

        NbtCompound root = LegacyCaptureReplay.replay(records);
        NbtList sections = root.getCompound("Level").getList("Sections");
        assertEquals(2, sections.size());
        assertEquals(0x02, ((NbtByteArray) ((NbtCompound) sections.get(1)).get("Blocks"))
                .value()[0] & 0xFF);
        assertEquals(1, root.getCompound("Level").getList("TileEntities").size());
    }

    @Test
    void replayRejectsDeltaBeforeBaseline() {
        List<NbtCompound> records = new ArrayList<NbtCompound>();
        records.add(record(LegacyCaptureReplay.KIND_CHUNK_DELTA, 0, 1, 2,
                deltaRoot(1, 0x100, 0)));
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyCaptureReplay.replay(records));
        assertTrue(e.getMessage().contains("before any full chunk baseline"), e.getMessage());
    }

    @Test
    void replayRejectsDuplicateSequence() {
        List<NbtCompound> records = new ArrayList<NbtCompound>();
        records.add(record(LegacyCaptureReplay.KIND_BASELINE, 5, 1, 2, baselineRoot()));
        records.add(record(LegacyCaptureReplay.KIND_TILE_ENTITY, 5, 1, 2, new NbtCompound()));
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> LegacyCaptureReplay.replay(records));
        assertTrue(e.getMessage().contains("duplicate capture sequence"), e.getMessage());
    }

    @Test
    void fullFlowWireToCanonicalMatchesDirectLegacyRoot() throws Exception {
        // a full chunk packet must convert to the same canonical compound as the
        // equivalent Anvil root — the capture path and the disk path meet there.
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        int[] cells = new int[4096];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = i % 2;
        }
        putSection(wire, 4, new int[] { 0x101, 0x502 }, cells, false);
        byte[] biomes = new byte[256];
        biomes[15 * 16 + 3] = 2;
        wire.write(biomes);

        NbtCompound root = LegacyWireCodec.toLegacyRoot(1, 2, true, 1,
                wire.toByteArray(), false, 1343, MAPPER, null);
        // give the root the item/BE shape a real packet would have
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("minecraft:chest"));
        chest.put("x", new NbtInt(16 + 1));
        chest.put("y", new NbtInt(0));
        chest.put("z", new NbtInt(32 + 2));
        NbtCompound item = new NbtCompound();
        item.put("Slot", new NbtInt(0));
        item.put("id", new NbtShort((short) 278));
        item.put("Damage", new NbtShort((short) 156));
        item.put("Count", new NbtInt(1));
        NbtList items = new NbtList();
        items.add(item);
        chest.put("Items", items);
        NbtList tileEntities = new NbtList();
        tileEntities.add(chest);
        root.getCompound("Level").put("TileEntities", tileEntities);

        NbtCompound canonical = LegacyNumericCodec.toCanonical(root,
                new LegacyNumericCodec.StateResolver() {
                    public NbtCompound state(int blockId, int meta) {
                        if (blockId == 16 && meta == 1) {
                            return nameOnly("minecraft:granite");
                        }
                        if (blockId == 80 && meta == 2) {
                            return nameOnly("minecraft:snow_layer");
                        }
                        return null;
                    }
                }, new LegacyItemCodec.ItemIdResolver() {
                    public String name(int itemId) {
                        return itemId == 278 ? "minecraft:diamond_pickaxe" : null;
                    }
                }, new LegacyNumericCodec.BiomeNameResolver() {
                    public String name(int biomeId) {
                        return biomeId == 0 ? "minecraft:plains"
                                : biomeId == 2 ? "minecraft:desert" : null;
                    }
                });
        NbtCompound section0 = (NbtCompound) canonical.getList("sections").get(0);
        NbtCompound palette0 = section0.getCompound("block_states");
        NbtList palette = palette0.getList("palette");
        assertEquals(2, palette.size());
        assertEquals("minecraft:granite", ((NbtCompound) palette.get(0)).getString("Name"));
        assertEquals("minecraft:snow_layer", ((NbtCompound) palette.get(1)).getString("Name"));

        NbtList blockEntities = canonical.getList("block_entities");
        assertEquals(1, blockEntities.size());
        NbtCompound convertedItem = (NbtCompound) ((NbtCompound) blockEntities.get(0))
                .getList("Items").get(0);
        assertEquals("minecraft:diamond_pickaxe", convertedItem.getString("id"));
        assertEquals(278, ((NbtShort) convertedItem.get("raw_id")).value());
        assertEquals(156, ((NbtShort) convertedItem.get("Damage")).value());
        assertEquals(LegacyItemCodec.LEGACY_ITEM_VERSION,
                ((NbtInt) convertedItem.get("cport_legacy_item")).value());
    }

    private static NbtCompound nameOnly(String name) {
        return new NbtCompound().put("Name", new NbtString(name));
    }
}
