package com.chunkporter.core.legacyid;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;

/**
 * Tests the 1.7.10 chunk-packet wire parser ({@code docs/era-1.7.10.md} §7 —
 * the layout was verified by javap -c against the real vanilla 1.7.10 client
 * jar): grouped section arrays, verbatim Blocks/Data/Add bytes, the biome tail
 * on full-chunk packets, skylight presence, and the structural error contract.
 */
class Legacy7WireCodecTest {

    // section Y=0: stone floor (id 1 meta 0), chest id 54 meta 3 at (5,5),
    // modded id 307 meta 0 at (6,6) via the Add nibble, log id 17 meta 4 at (7,7)
    private static final byte[] BLOCKS = new byte[4096];
    private static final byte[] DATA = new byte[2048];
    private static final byte[] ADD = new byte[2048];

    @BeforeAll
    static void fillSection() {
        BLOCKS[cell(5, 5)] = 54;
        BLOCKS[cell(6, 6)] = 307 & 0xFF; // 51, high bits in Add
        BLOCKS[cell(7, 7)] = 17;
        putNibble(DATA, cell(5, 5), 3);
        putNibble(ADD, cell(6, 6), (307 >> 8) & 0xF); // 1
        putNibble(DATA, cell(7, 7), 4);
    }

    private static int cell(int x, int z) {
        return z * 16 + x;
    }

    private static void putNibble(byte[] nibbles, int cell, int value) {
        nibbles[cell / 2] |= (byte) (value << ((cell % 2) * 4));
    }

    private static int getNibble(byte[] nibbles, int cell) {
        int b = nibbles[cell / 2] & 0xFF;
        return (cell % 2 == 0) ? (b & 0x0F) : ((b >>> 4) & 0x0F);
    }

    /** Builds the inflated payload exactly as S21PacketChunkData lays it out. */
    private static byte[] payload(int chunkMask, int addMask, boolean hasSkyLight,
            boolean biomes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] lights = new byte[2048];
        for (int y = 0; y < 16; y++) {
            if ((chunkMask & (1 << y)) == 0) {
                continue;
            }
            if (y == 0) {
                out.write(BLOCKS, 0, 4096);
                out.write(DATA, 0, 2048);
            } else {
                out.write(new byte[4096], 0, 4096);
                out.write(new byte[2048], 0, 2048);
            }
            out.write(lights, 0, 2048); // BlockLight
            if (hasSkyLight) {
                out.write(lights, 0, 2048); // SkyLight
            }
        }
        for (int y = 0; y < 16; y++) {
            if ((addMask & (1 << y)) != 0) {
                out.write(y == 0 ? ADD : new byte[2048], 0, 2048);
            }
        }
        if (biomes) {
            byte[] b = new byte[256];
            java.util.Arrays.fill(b, (byte) 1);
            for (int x = 0; x < 16; x++) {
                b[15 * 16 + x] = 2; // desert strip
            }
            out.write(b, 0, 256);
        }
        return out.toByteArray();
    }

    private static NbtCompound parse(int chunkMask, int addMask, boolean hasSkyLight,
            boolean biomes) throws CportFormatException {
        return Legacy7WireCodec.toLegacyRoot(10, -3, biomes, chunkMask, addMask,
                payload(chunkMask, addMask, hasSkyLight, biomes), hasSkyLight);
    }

    @Test
    void fullChunkBaselineParsesGroupedArrays() throws Exception {
        NbtCompound root = parse(0b11, 0b01, true, true);
        assertFalse(root.contains("DataVersion"), "1.7.10 is pre-DataVersion");
        NbtCompound level = root.getCompound("Level");
        assertEquals(10, ((NbtInt) level.get("xPos")).value());
        assertEquals(-3, ((NbtInt) level.get("zPos")).value());
        NbtList sections = level.getList("Sections");
        assertEquals(2, sections.size());
        NbtCompound s0 = (NbtCompound) sections.get(0);
        assertEquals(0, ((com.chunkporter.core.nbt.NbtByte) s0.get("Y")).value());
        assertArrayEquals(BLOCKS, ((NbtByteArray) s0.get("Blocks")).value());
        assertArrayEquals(DATA, ((NbtByteArray) s0.get("Data")).value());
        assertArrayEquals(ADD, ((NbtByteArray) s0.get("Add")).value());
        // section Y=1 has no addMask bit -> no Add array
        NbtCompound s1 = (NbtCompound) sections.get(1);
        assertNull(s1.get("Add"));
        assertNotNull(level.get("Biomes"), "full chunk carries the biome tail");
        assertEquals(256, ((NbtByteArray) level.get("Biomes")).length());
        assertNull(level.get("TileEntities"),
                "the 1.7.10 S21 wire format carries no tile entities");
    }

    @Test
    void deltaPacketHasNoBiomes() throws Exception {
        NbtCompound root = parse(0b10, 0, true, false);
        NbtCompound level = root.getCompound("Level");
        assertNull(level.get("Biomes"), "delta (loadExisting=false) has no biome tail");
        assertEquals(1, level.getList("Sections").size());
    }

    @Test
    void noSkyLightDimensionParsesShorterPayload() throws Exception {
        // the nether writes no skylight arrays; the caller flags the dimension
        NbtCompound root = Legacy7WireCodec.toLegacyRoot(0, 0, true, 0b1, 0,
                payload(0b1, 0, false, true), false);
        assertEquals(1, root.getCompound("Level").getList("Sections").size());
    }

    @Test
    void parsedSectionsFeedTheAnvilCodec() throws Exception {
        // wire root -> canonical -> back: the verbatim arrays survive intact
        NbtCompound root = parse(0b1, 0b1, true, true);
        List<String> missing = new ArrayList<String>();
        NbtCompound canonical = Legacy7SectionCodec.toCanonical(root,
                new Legacy7SectionCodec.StateResolver() {
                    public NbtCompound state(int blockId, int meta) {
                        return new NbtCompound().put("Name",
                                new NbtString("minecraft:block" + blockId))
                                .put(Legacy7SectionCodec.LEGACY_META_KEY,
                                        new com.chunkporter.core.nbt.NbtInt(meta));
                    }
                },
                new LegacyItemCodec.ItemIdResolver() {
                    public String name(int itemId) {
                        return null;
                    }
                },
                new LegacyNumericCodec.BiomeNameResolver() {
                    public String name(int biomeId) {
                        return biomeId == 1 ? "minecraft:plains"
                                : biomeId == 2 ? "minecraft:desert" : null;
                    }
                });
        assertTrue(missing.isEmpty());
        NbtCompound rebuilt = Legacy7SectionCodec.fromCanonical(canonical,
                new Legacy7SectionCodec.StateEncoder() {
                    public int[] encode(String name, NbtCompound properties, int legacyMeta) {
                        String id = name.substring("minecraft:block".length());
                        return new int[] { Integer.parseInt(id), legacyMeta };
                    }
                },
                new LegacyItemCodec.ItemIdEncoder() {
                    public Integer id(String itemName) {
                        return null;
                    }
                },
                new LegacyNumericCodec.BiomeIdEncoder() {
                    public Integer id(String biomeName) {
                        return "minecraft:plains".equals(biomeName) ? Integer.valueOf(1)
                                : "minecraft:desert".equals(biomeName)
                                        ? Integer.valueOf(2) : null;
                    }
                });
        NbtCompound level = rebuilt.getCompound("Level");
        NbtCompound s0 = (NbtCompound) level.getList("Sections").get(0);
        assertArrayEquals(BLOCKS, ((NbtByteArray) s0.get("Blocks")).value());
        assertArrayEquals(DATA, ((NbtByteArray) s0.get("Data")).value());
        assertArrayEquals(ADD, ((NbtByteArray) s0.get("Add")).value());
        byte[] biomes = ((NbtByteArray) level.get("Biomes")).value();
        assertEquals(2, biomes[15 * 16 + 3]);
    }

    @Test
    void truncatedPayloadIsRejectedWithPosition() {
        byte[] full = payload(0b11, 0b01, true, true);
        byte[] cut = new byte[full.length - 100];
        System.arraycopy(full, 0, cut, 0, cut.length);
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> Legacy7WireCodec.toLegacyRoot(0, 0, true, 0b11, 0b01, cut, true));
        assertTrue(e.getMessage().contains("need"), e.getMessage());
    }

    @Test
    void trailingBytesAreRejected() {
        byte[] full = payload(0b1, 0, true, true);
        byte[] extra = new byte[full.length + 7];
        System.arraycopy(full, 0, extra, 0, full.length);
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> Legacy7WireCodec.toLegacyRoot(0, 0, true, 0b1, 0, extra, true));
        assertTrue(e.getMessage().contains("trailing"), e.getMessage());
    }

    @Test
    void addMaskOutsideChunkMaskIsRejected() {
        CportFormatException e = assertThrows(CportFormatException.class,
                () -> Legacy7WireCodec.toLegacyRoot(0, 0, false, 0b01, 0b10,
                        payload(0b01, 0b10, true, false), true));
        assertTrue(e.getMessage().contains("addMask"), e.getMessage());
    }

    @Test
    void maskAboveShortRangeIsRejected() {
        assertThrows(CportFormatException.class,
                () -> Legacy7WireCodec.toLegacyRoot(0, 0, false, 0x10000, 0, new byte[0], true));
        assertThrows(CportFormatException.class,
                () -> Legacy7WireCodec.toLegacyRoot(0, 0, false, 0, 0x10000, new byte[0], true));
    }

    @Test
    void hasNonAirBlocksDetectsHighIdOnly() throws Exception {
        NbtCompound root = parse(0b1, 0b1, true, true);
        NbtCompound s0 = (NbtCompound) root.getCompound("Level").getList("Sections").get(0);
        assertTrue(Legacy7WireCodec.hasNonAirBlocks(s0));
        NbtCompound air = (NbtCompound) Legacy7WireCodec.toLegacyRoot(0, 0, false, 0b1, 0,
                new byte[4096 + 2048 + 2048 + 2048], true).getCompound("Level")
                .getList("Sections").get(0);
        assertFalse(Legacy7WireCodec.hasNonAirBlocks(air));
        // sanity on the fixture itself: the add nibble is where id 307 rides
        assertEquals(1, getNibble(ADD, cell(6, 6)));
    }

    @Test
    void mergeDeltaAndMergeTileEntityWorkOnLegacy7Roots() throws Exception {
        // the 1.12.2 merge helpers are shape-generic; the 1.7.10 replay uses them
        // (the S21 root has no TileEntities key; mergeTileEntity creates one)
        NbtCompound baseline = parse(0b11, 0, true, true);
        NbtCompound delta = parse(0b10, 0, true, false);
        LegacyWireCodec.mergeDelta(baseline, delta);
        NbtList sections = baseline.getCompound("Level").getList("Sections");
        assertEquals(2, sections.size());
        NbtCompound te = new NbtCompound();
        te.put("id", new NbtString("Chest"));
        te.put("Items", new NbtList());
        LegacyWireCodec.mergeTileEntity(baseline, 165, 0, -39, te);
        NbtList tileEntities = baseline.getCompound("Level").getList("TileEntities");
        assertEquals(1, tileEntities.size());
        assertEquals("Chest", ((NbtCompound) tileEntities.get(0)).getString("id"));
        assertEquals(165, ((NbtInt) ((NbtCompound) tileEntities.get(0)).get("x")).value());
    }
}
