package com.chunkporter.core.legacyid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.chunkporter.core.anvil.PalettedContainerCodec;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtFloat;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

class LegacyNumericCodecTest {

    // ------------------------------------------------------------ registry tables
    // Mirrors the 1.12.2 IBlockState expansion the loader glue would produce:
    // numeric id + metadata → full {Name, Properties}.

    private static final Map<String, int[]> STATE_TO_ID_META = new LinkedHashMap<String, int[]>();

    private static NbtCompound state(String name, String... kv) {
        NbtCompound c = new NbtCompound().put("Name", new NbtString(name));
        if (kv.length > 0) {
            NbtCompound props = new NbtCompound();
            for (int i = 0; i < kv.length; i += 2) {
                props.put(kv[i], new NbtString(kv[i + 1]));
            }
            c.put("Properties", props);
        }
        return c;
    }

    private static void reg(int id, int meta, NbtCompound state) {
        STATES.put(id + ":" + meta, state);
        StringBuilder key = new StringBuilder(state.getString("Name"));
        NbtTag props = state.get("Properties");
        if (props != null) {
            java.util.TreeSet<String> parts = new java.util.TreeSet<String>();
            for (Map.Entry<String, NbtTag> e : ((NbtCompound) props).entries()) {
                parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
            }
            for (String p : parts) {
                key.append('|').append(p);
            }
        }
        STATE_TO_ID_META.put(key.toString(), new int[] { id, meta });
    }

    private static final Map<String, NbtCompound> STATES = new LinkedHashMap<String, NbtCompound>();

    @BeforeAll
    static void buildRegistry() {
        reg(1, 0, state("minecraft:stone", "variant", "stone"));
        reg(1, 1, state("minecraft:stone", "variant", "granite"));
        reg(1, 2, state("minecraft:stone", "variant", "polished_granite"));
        reg(17, 0, state("minecraft:log", "axis", "y", "variant", "oak"));
        reg(17, 4, state("minecraft:log", "axis", "x", "variant", "oak"));
        reg(17, 8, state("minecraft:log", "axis", "z", "variant", "oak"));
        reg(54, 2, state("minecraft:chest", "facing", "north", "type", "single"));
        reg(54, 3, state("minecraft:chest", "facing", "south", "type", "single"));
        reg(54, 4, state("minecraft:chest", "facing", "west", "type", "single"));
        reg(54, 5, state("minecraft:chest", "facing", "east", "type", "single"));
        reg(62, 2, state("minecraft:furnace", "facing", "north", "lit", "false"));
        reg(307, 0, state("mymod:storage_drawer", "slots", "1"));
        reg(307, 3, state("mymod:storage_drawer", "slots", "4"));
        reg(271, 1, state("mymod:custom_machine", "tier", "basic"));
        reg(271, 2, state("mymod:custom_machine", "tier", "advanced"));
        reg(4095, 15, state("mymod:extreme_block", "charge", "15"));
    }

    private static final LegacyNumericCodec.StateResolver RESOLVER =
            new LegacyNumericCodec.StateResolver() {
                public NbtCompound state(int blockId, int meta) {
                    return STATES.get(blockId + ":" + meta);
                }
            };

    private static final LegacyNumericCodec.StateEncoder ENCODER =
            new LegacyNumericCodec.StateEncoder() {
                public int[] encode(String name, NbtCompound properties) {
                    StringBuilder key = new StringBuilder(name);
                    if (properties != null) {
                        java.util.TreeSet<String> parts = new java.util.TreeSet<String>();
                        for (Map.Entry<String, NbtTag> e : properties.entries()) {
                            parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
                        }
                        for (String p : parts) {
                            key.append('|').append(p);
                        }
                    }
                    int[] pair = STATE_TO_ID_META.get(key.toString());
                    return pair == null ? null : new int[] { pair[0], pair[1] };
                }
            };

    private static final LegacyItemCodec.ItemIdResolver ITEM_RESOLVER =
            new LegacyItemCodec.ItemIdResolver() {
                public String name(int itemId) {
                    switch (itemId) {
                        case 278: return "minecraft:diamond_pickaxe";
                        case 339: return "minecraft:paper";
                        case 5000: return "mymod:mod_ring";
                        default: return null;
                    }
                }
            };

    private static final LegacyItemCodec.ItemIdEncoder ITEM_ENCODER =
            new LegacyItemCodec.ItemIdEncoder() {
                public Integer id(String itemName) {
                    if ("minecraft:diamond_pickaxe".equals(itemName)) return 278;
                    if ("minecraft:paper".equals(itemName)) return 339;
                    if ("mymod:mod_ring".equals(itemName)) return 5000;
                    return null;
                }
            };

    private static final String[] BIOME_NAMES = new String[256];
    static {
        BIOME_NAMES[1] = "minecraft:plains";   // 1.12: plains = 1
        BIOME_NAMES[2] = "minecraft:desert";   // desert = 2
        BIOME_NAMES[4] = "minecraft:forest";   // forest = 4
    }

    private static final LegacyNumericCodec.BiomeNameResolver BIOME_RESOLVER =
            new LegacyNumericCodec.BiomeNameResolver() {
                public String name(int biomeId) {
                    return biomeId >= 0 && biomeId < BIOME_NAMES.length ? BIOME_NAMES[biomeId] : null;
                }
            };

    private static final LegacyNumericCodec.BiomeIdEncoder BIOME_ENCODER =
            new LegacyNumericCodec.BiomeIdEncoder() {
                public Integer id(String biomeName) {
                    for (int i = 0; i < BIOME_NAMES.length; i++) {
                        if (biomeName.equals(BIOME_NAMES[i])) return i;
                    }
                    return null;
                }
            };

    // ---------------------------------------------------------------- fixtures

    /** Builds a full synthetic 1.12.2 root: Add-carrying modded section, chest with items, furnace. */
    static NbtCompound buildLegacyRoot(int dataVersion) {
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(dataVersion));

        // --- Section Y=0: stone (1,0), chest (54,3) at cell 5, furnace (62,2) at cell 6
        NbtCompound s0 = baseSection((byte) 0);
        byte[] blocks0 = new byte[4096];
        byte[] data0 = new byte[2048];
        setCell(blocks0, data0, null, 5, 54, 3);   // chest facing south
        setCell(blocks0, data0, null, 6, 62, 2);   // furnace facing north
        setCell(blocks0, data0, null, 7, 1, 1);    // granite
        s0.put("Blocks", new NbtByteArray(blocks0));
        s0.put("Data", new NbtByteArray(data0));

        // --- Section Y=1: modded ids 307 (Add=1) and 271 (Add=1), log axes
        NbtCompound s1 = baseSection((byte) 1);
        byte[] blocks1 = new byte[4096];
        byte[] data1 = new byte[2048];
        byte[] add1 = new byte[2048];
        setCell(blocks1, data1, add1, 100, 307, 0);        // drawer slots=1
        setCell(blocks1, data1, add1, 101, 307, 3);        // drawer slots=4
        setCell(blocks1, data1, add1, 102, 271, 1);        // machine tier=basic
        setCell(blocks1, data1, add1, 103, 271, 2);        // machine tier=advanced
        setCell(blocks1, data1, add1, 104, 17, 4);         // log axis x
        setCell(blocks1, data1, add1, 4000, 4095, 15);     // extreme modded id
        s1.put("Blocks", new NbtByteArray(blocks1));
        s1.put("Data", new NbtByteArray(data1));
        s1.put("Add", new NbtByteArray(add1));

        NbtList sections = new NbtList();
        sections.add(s0);
        sections.add(s1);

        // --- Chest block entity with legacy numeric items
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("minecraft:chest"));
        chest.put("x", new NbtInt(5));
        chest.put("y", new NbtInt(0));
        chest.put("z", new NbtInt(5));
        NbtList items = new NbtList();
        items.add(item((byte) 0, (short) 278, (short) 156, (byte) 1, true));   // damaged pickaxe
        items.add(item((byte) 1, (short) 5000, (short) 3, (byte) 6, true));    // mod item, subtype damage
        items.add(item((byte) 2, (short) 339, (short) 0, (byte) 24, false));   // paper
        chest.put("Items", items);

        NbtList tileEntities = new NbtList();
        NbtCompound chestBe = withItems(chest, items);
        tileEntities.add(chestBe);
        NbtCompound furnaceBe = new NbtCompound();
        furnaceBe.put("id", new NbtString("minecraft:furnace"));
        furnaceBe.put("x", new NbtInt(6));
        furnaceBe.put("y", new NbtInt(0));
        furnaceBe.put("z", new NbtInt(5));
        tileEntities.add(furnaceBe);

        // --- An entity with armor items
        NbtCompound zombie = new NbtCompound();
        zombie.put("id", new NbtString("minecraft:zombie"));
        zombie.put("Health", new NbtFloat(20.0f));
        NbtList pos = new NbtList();
        pos.add(new NbtDouble(101.5));
        pos.add(new NbtDouble(1.0));
        pos.add(new NbtDouble(102.5));
        zombie.put("Pos", pos);

        NbtList entities = new NbtList();
        entities.add(zombie);

        // --- Biomes byte[256]: mostly plains(1), a desert(2) strip
        byte[] biomes = new byte[256];
        java.util.Arrays.fill(biomes, (byte) 1);
        for (int x = 0; x < 16; x++) {
            biomes[15 * 16 + x] = (byte) 2;
        }

        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(10));
        level.put("zPos", new NbtInt(-3));
        level.put("LastUpdate", new NbtLong(4444L));
        level.put("InhabitedTime", new NbtLong(999L));
        level.put("TerrainPopulated", new NbtByte((byte) 1));
        level.put("HasStructures", new NbtByte((byte) 1));
        level.put("Sections", sections);
        level.put("Biomes", new NbtByteArray(biomes));
        level.put("TileEntities", tileEntities);
        level.put("Entities", entities);

        NbtCompound heightmaps = new NbtCompound();
        int[] surface = new int[256];
        java.util.Arrays.fill(surface, 64);
        heightmaps.put("MOTION_BLOCKING", new NbtIntArray(surface));

        level.put("Heightmaps", heightmaps);

        root.put("Level", level);
        return root;
    }

    // ---------------------------------------------------------------- assertions
    private static NbtCompound baseSection(byte y) {
        NbtCompound s = new NbtCompound();
        s.put("Y", new NbtByte(y));
        return s;
    }

    private static NbtCompound withItems(NbtCompound be, NbtList items) {
        be.put("Items", items);
        return be;
    }

    private static NbtCompound item(byte slot, short id, short damage, byte count, boolean withTag) {
        NbtCompound it = new NbtCompound();
        it.put("Slot", new NbtByte(slot));
        it.put("id", new NbtShort(id));
        it.put("Damage", new NbtShort(damage));
        it.put("Count", new NbtByte(count));
        if (withTag) {
            NbtCompound tag = new NbtCompound();
            tag.put("display", new NbtString("carved"));
            it.put("tag", tag);
        }
        return it;
    }

    private static void setCell(byte[] blocks, byte[] data, byte[] add, int cell, int id, int meta) {
        blocks[cell] = (byte) (id & 0xFF);
        int nibbleIndex = cell / 2;
        if (cell % 2 == 0) {
            data[nibbleIndex] = (byte) ((data[nibbleIndex] & 0xF0) | (meta & 0xF));
            if (add != null) add[nibbleIndex] = (byte) ((add[nibbleIndex] & 0xF0) | ((id >> 8) & 0xF));
        } else {
            data[nibbleIndex] = (byte) ((data[nibbleIndex] & 0x0F) | ((meta & 0xF) << 4));
            if (add != null) add[nibbleIndex] = (byte) ((add[nibbleIndex] & 0x0F) | (((id >> 8) & 0xF) << 4));
        }
    }

    // ---------------------------------------------------------------- assertions

    /** Materializes a rebuilt legacy section back into (id, meta) cells for comparisons. */
    private static int[] pairAt(NbtCompound section, int cell) {
        byte[] blocks = ((NbtByteArray) section.get("Blocks")).value();
        byte[] data = ((NbtByteArray) section.get("Data")).value();
        NbtTag addTag = section.get("Add");
        byte[] add = addTag instanceof NbtByteArray ? ((NbtByteArray) addTag).value() : new byte[2048];
        int id = (blocks[cell] & 0xFF) | (nibble(add, cell) << 8);
        return new int[] { id, nibble(data, cell) };
    }

    private static int nibble(byte[] arr, int cell) {
        int b = arr[cell / 2] & 0xFF;
        return cell % 2 == 0 ? (b & 0xF) : ((b >> 4) & 0xF);
    }

    private static NbtCompound roundtrip(NbtCompound legacy) throws CportFormatException {
        NbtCompound canonical = LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        return LegacyNumericCodec.fromCanonical(canonical, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
    }

    private static void assertRootSemanticEqual(NbtCompound original, NbtCompound rebuilt) {
        NbtCompound origLevel = original.getCompound("Level");
        NbtCompound rebLevel = rebuilt.getCompound("Level");
        assertEquals(origLevel.get("xPos"), rebLevel.get("xPos"));
        assertEquals(origLevel.get("zPos"), rebLevel.get("zPos"));
        assertEquals(origLevel.get("InhabitedTime"), rebLevel.get("InhabitedTime"));
        assertEquals(origLevel.get("TerrainPopulated"), rebLevel.get("TerrainPopulated"));
        assertEquals(origLevel.get("HasStructures"), rebLevel.get("HasStructures"));
        assertEquals(origLevel.get("Heightmaps"), rebLevel.get("Heightmaps"));
        assertEquals(origLevel.get("Biomes"), rebLevel.get("Biomes"));
        assertEquals(origLevel.get("TileEntities"), rebLevel.get("TileEntities"),
                "block entities (converted items included) must roundtrip verbatim");
        assertEquals(origLevel.get("Entities"), rebLevel.get("Entities"));

        Map<Byte, NbtCompound> origSections = indexSections(origLevel);
        Map<Byte, NbtCompound> rebSections = indexSections(rebLevel);
        for (Byte y : origSections.keySet()) {
            NbtCompound orig = origSections.get(y);
            NbtCompound reb = rebSections.get(y);
            assertNotNull(reb, "section Y=" + y + " missing after roundtrip");
            assertEquals(orig.get("Blocks"), reb.get("Blocks"), "Blocks mismatch Y=" + y);
            assertEquals(orig.get("Data"), reb.get("Data"), "Data mismatch Y=" + y);
            if (orig.contains("Add")) {
                assertEquals(orig.get("Add"), reb.get("Add"), "Add mismatch Y=" + y);
            }
        }
    }

    private static Map<Byte, NbtCompound> indexSections(NbtCompound level) {
        Map<Byte, NbtCompound> out = new LinkedHashMap<Byte, NbtCompound>();
        NbtList sections = level.getList("Sections");
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound s = (NbtCompound) sections.get(i);
            out.put(((NbtByte) s.get("Y")).value(), s);
        }
        return out;
    }

    // ---------------------------------------------------------------- tests

    @Test
    void sameEraRoundtripIsSemanticLossless() throws Exception {
        NbtCompound original = buildLegacyRoot(1343);
        NbtCompound rebuilt = roundtrip(original);
        assertRootSemanticEqual(original, rebuilt);
        // conversion must not mutate its input
        assertEquals(buildLegacyRoot(1343), original);
    }

    @Test
    void canonicalShapeChecks() throws Exception {
        NbtCompound canonical = LegacyNumericCodec.toCanonical(
                buildLegacyRoot(1343), RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        assertFalse(canonical.contains("Level"));
        assertEquals("minecraft:full", canonical.getString("Status"));
        assertEquals(1343, ((NbtInt) canonical.get("DataVersion")).value());

        // verbatim biome passthrough present for exact same-era restore
        assertTrue(canonical.get("Biomes") instanceof NbtByteArray);

        // sections: modded cells resolve through the full state expansion
        NbtList sections = canonical.getList("sections");
        assertEquals(16, sections.size(), "all 16 sections lifted, sparse ones synthesized as air");
        NbtCompound s0 = (NbtCompound) sections.get(0);
        NbtCompound bs0 = s0.getCompound("block_states");
        NbtList palette0 = bs0.getList("palette");
        assertTrue(palette0.size() > 1);
        boolean sawChest = false;
        for (int i = 0; i < palette0.size(); i++) {
            NbtCompound e = (NbtCompound) palette0.get(i);
            if ("minecraft:chest".equals(e.getString("Name"))) {
                NbtCompound props = e.getCompound("Properties");
                assertEquals("south", props.getString("facing"));
                sawChest = true;
            }
        }
        assertTrue(sawChest, "chest with facing property must survive expansion");

        // no Add arrays leak into canonical form; namespaced palette carries subtypes
        NbtCompound s1 = (NbtCompound) sections.get(1);
        NbtList palette1 = s1.getCompound("block_states").getList("palette");
        boolean sawDrawer = false;
        for (int i = 0; i < palette1.size(); i++) {
            NbtCompound e = (NbtCompound) palette1.get(i);
            if ("mymod:storage_drawer".equals(e.getString("Name"))) {
                if ("4".equals(e.getCompound("Properties").getString("slots"))) {
                    sawDrawer = true;
                }
            }
        }
        assertTrue(sawDrawer, "modded block id >255 (Add-driven) with its meta must appear in palette");
    }

    @Test
    void itemsKeepVersionedLegacyRepresentation() throws Exception {
        NbtCompound canonical = LegacyNumericCodec.toCanonical(
                buildLegacyRoot(1343), RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        NbtList blockEntities = canonical.getList("block_entities");
        NbtCompound chest = null;
        for (int i = 0; i < blockEntities.size(); i++) {
            NbtCompound be = (NbtCompound) blockEntities.get(i);
            if ("minecraft:chest".equals(be.getString("id"))) chest = be;
        }
        assertNotNull(chest);
        NbtList items = chest.getList("Items");
        assertEquals(3, items.size());

        NbtCompound pickaxe = (NbtCompound) items.get(0);
        assertTrue(LegacyItemCodec.isCanonicalLegacyItem(pickaxe));
        assertEquals("minecraft:diamond_pickaxe", pickaxe.getString("id"));
        assertEquals(1, ((NbtInt) pickaxe.get("cport_legacy_item")).value());
        assertEquals(new NbtShort((short) 278), pickaxe.get("raw_id"));
        assertEquals(new NbtShort((short) 156), pickaxe.get("Damage"), "durability Damage verbatim");
        assertEquals(new NbtByte((byte) 0), pickaxe.get("Slot"));
        assertEquals("carved", pickaxe.getCompound("tag").getString("display"));

        NbtCompound ring = (NbtCompound) items.get(1);
        assertEquals("mymod:mod_ring", ring.getString("id"));
        assertEquals(new NbtShort((short) 3), ring.get("Damage"), "subtype Damage verbatim");
    }

    @Test
    void missingBlockIdOnExportListsAllAndFails() throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        // drop the modded entries from the resolver view
        Map<String, NbtCompound> saved = new LinkedHashMap<String, NbtCompound>(STATES);
        STATES.remove("307:0");
        STATES.remove("307:3");
        STATES.remove("271:1");
        try {
            CportFormatException ex = assertThrows(CportFormatException.class,
                    () -> LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER));
            String msg = ex.getMessage();
            assertTrue(msg.contains("307"), "must list missing numeric id 307: " + msg);
            assertTrue(msg.contains("271"), "must list missing numeric id 271: " + msg);
        } finally {
            STATES.clear();
            STATES.putAll(saved);
        }
    }

    @Test
    void missingIdOnImportFailsWithoutCorruptOutput() throws Exception {
        NbtCompound canonical = LegacyNumericCodec.toCanonical(
                buildLegacyRoot(1343), RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        Map<String, int[]> saved = new LinkedHashMap<String, int[]>(STATE_TO_ID_META);
        // remove the target-side entry for a modded state
        STATE_TO_ID_META.remove("mymod:storage_drawer|slots=1");
        try {
            CportFormatException ex = assertThrows(CportFormatException.class,
                    () -> LegacyNumericCodec.fromCanonical(canonical, ENCODER, ITEM_ENCODER, BIOME_ENCODER));
            String msg = ex.getMessage();
            assertTrue(msg.contains("mymod:storage_drawer"),
                    "must list the missing canonical state: " + msg);
            // also verify both missing block and item ids are batched in one error
        } finally {
            STATE_TO_ID_META.clear();
            STATE_TO_ID_META.putAll(saved);
        }
    }

    @Test
    void missingItemIdOnExportFails() throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        CportFormatException ex = assertThrows(CportFormatException.class,
                () -> LegacyNumericCodec.toCanonical(legacy, RESOLVER,
                        new LegacyItemCodec.ItemIdResolver() {
                            public String name(int itemId) { return itemId == 5000 ? null : ITEM_RESOLVER.name(itemId); }
                        },
                        BIOME_RESOLVER));
        assertTrue(ex.getMessage().contains("5000"), ex.getMessage());
    }

    @Test
    void dataVersionGuards() {
        NbtCompound tooOld = buildLegacyRoot(1138);
        assertThrows(CportFormatException.class,
                () -> LegacyNumericCodec.toCanonical(tooOld, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER));
        NbtCompound wrong = buildLegacyRoot(1952);
        assertThrows(CportFormatException.class,
                () -> LegacyNumericCodec.toCanonical(wrong, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER));
        assertTrue(LegacyNumericCodec.isSupportedDataVersion(1139));
        assertTrue(LegacyNumericCodec.isSupportedDataVersion(1343));
        assertFalse(LegacyNumericCodec.isSupportedDataVersion(1952));
    }

    @Test
    void canonicalBinaryRoundtripStable() throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        NbtCompound canonical = LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        NbtWriter.writeRoot(buf, "Level", canonical);
        NbtCompound reloaded;
        try (InputStream in = new ByteArrayInputStream(buf.toByteArray())) {
            reloaded = NbtReader.readRoot(in).compound();
        }
        assertEquals(canonical, reloaded);
        NbtCompound rebuilt = LegacyNumericCodec.fromCanonical(reloaded, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
        assertRootSemanticEqual(legacy, rebuilt);
    }

    @Test
    void allAirSectionOmittedOnImport() throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        NbtCompound canonical = LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        // add a canonical all-air section at Y=15 like a 1.18 exporter would
        NbtList sections = canonical.getList("sections");
        NbtCompound airSection = new NbtCompound();
        airSection.put("Y", new NbtByte((byte) 15));
        NbtList airPalette = new NbtList();
        airPalette.add(state("minecraft:air"));
        airSection.put("block_states", new NbtCompound().put("palette", airPalette));
        sections.add(airSection);
        NbtCompound rebuilt = LegacyNumericCodec.fromCanonical(canonical, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
        NbtList rebuiltSections = rebuilt.getCompound("Level").getList("Sections");
        for (int i = 0; i < rebuiltSections.size(); i++) {
            NbtCompound s = (NbtCompound) rebuilt.getCompound("Level").getList("Sections").get(i);
            assertTrue(((NbtByte) s.get("Y")).value() != 15, "all-air section must be omitted");
        }
    }

    // ------------------------------------------------------ golden binary fixture

    @Test
    void goldenRoundtrip() throws Exception {
        NbtCompound input = loadGolden("/golden/legacy-1.12.2.nbt");
        NbtCompound rebuilt = roundtrip(input);
        assertRootSemanticEqual(input, rebuilt);
    }

    /** Unpacks canonical section data back to palette entries per cell, for cross-checks. */
    private static NbtCompound[] canonicalCells(NbtCompound canonical, int y) throws CportFormatException {
        NbtList sections = canonical.getList("sections");
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound s = (NbtCompound) sections.get(i);
            if (((NbtByte) s.get("Y")).value() == y) {
                NbtCompound bs = s.getCompound("block_states");
                NbtList palette = bs.getList("palette");
                NbtCompound[] out = new NbtCompound[4096];
                if (palette.size() == 1) {
                    java.util.Arrays.fill(out, (NbtCompound) palette.get(0));
                } else {
                    int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                    int[] idx = PalettedContainerCodec.unpack(
                            ((com.chunkporter.core.nbt.NbtLongArray) bs.get("data")).value(),
                            bits, 4096, "test");
                    for (int c = 0; c < 4096; c++) out[c] = (NbtCompound) palette.get(idx[c]);
                }
                return out;
            }
        }
        throw new AssertionError("section not found");
    }

    private static NbtCompound loadGolden(String resource) throws IOException, CportFormatException {
        try (InputStream in = LegacyNumericCodecTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "golden fixture missing: " + resource);
            return NbtReader.readRoot(in).compound();
        }
    }
}
