import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.legacyid.LegacyItemCodec;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtFloat;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;
import com.chunkporter.core.nbt.NbtReader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * T33 evidence tool, compiled and run with the JDK 8 toolchain against the Java 8
 * core bytecode. Generates the synthetic golden 1.12.2 chunk fixture (with an Add
 * nibble array for modded ids > 255, a chest with numeric legacy items, facing /
 * subtype / durability metadata), verifies the full round trip and the missing-id
 * error contract, and writes the qa/T33 evidence files.
 *
 * Usage: LegacyFixtureTool12 generate <goldenDir> | roundtrip <outFile> | missing <outFile>
 */
public class LegacyFixtureTool12 {

    // ------------------------------------------------------------ registry tables (mirror LegacyNumericCodecTest)
    private static final Map<String, NbtCompound> STATES = new LinkedHashMap<String, NbtCompound>();
    private static final Map<String, int[]> STATE_TO_ID_META = new LinkedHashMap<String, int[]>();

    private static NbtCompound state(String name, String... kv) {
        NbtCompound c = new NbtCompound().put("Name", new NbtString(name));
        if (kv.length > 0) {
            NbtCompound props = new NbtCompound();
            for (int i = 0; i < kv.length; i += 2) props.put(kv[i], new NbtString(kv[i + 1]));
            c.put("Properties", props);
        }
        return c;
    }

    private static String stateKey(NbtCompound s) {
        StringBuilder key = new StringBuilder(s.getString("Name"));
        NbtCompound props = s.getCompound("Properties");
        if (props != null && props.size() > 0) {
            TreeSet<String> parts = new TreeSet<String>();
            for (Map.Entry<String, com.chunkporter.core.nbt.NbtTag> e : props.entries()) {
                parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
            }
            for (String p : parts) key.append('|').append(p);
        }
        return key.toString();
    }

    private static void reg(int id, int meta, NbtCompound s) {
        STATES.put(id + ":" + meta, s);
        STATE_TO_ID_META.put(stateKey(s), new int[] { id, meta });
    }

    static {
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
                    NbtCompound probe = new NbtCompound().put("Name", new NbtString(name));
                    if (properties != null) probe.put("Properties", properties);
                    int[] pair = STATE_TO_ID_META.get(stateKey(probe));
                    return pair == null ? null : new int[] { pair[0], pair[1] };
                }
            };

    private static final LegacyItemCodec.ItemIdResolver ITEM_RESOLVER =
            new LegacyItemCodec.ItemIdResolver() {
                public String name(int itemId) {
                    if (itemId == 278) return "minecraft:diamond_pickaxe";
                    if (itemId == 339) return "minecraft:paper";
                    if (itemId == 5000) return "mymod:mod_ring";
                    return null;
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
        BIOME_NAMES[1] = "minecraft:plains";
        BIOME_NAMES[2] = "minecraft:desert";
        BIOME_NAMES[4] = "minecraft:forest";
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
                        if (biomeName.equals(BIOME_NAMES[i])) return Integer.valueOf(i);
                    }
                    return null;
                }
            };

    // ------------------------------------------------------------ fixture builder

    static NbtCompound buildLegacyRoot(int dataVersion) {
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(dataVersion));

        NbtCompound s0 = new NbtCompound();
        s0.put("Y", new NbtByte((byte) 0));
        byte[] blocks0 = new byte[4096];
        byte[] data0 = new byte[2048];
        setCell(blocks0, data0, null, 5, 54, 3);
        setCell(blocks0, data0, null, 6, 62, 2);
        setCell(blocks0, data0, null, 7, 1, 1);
        s0.put("Blocks", new NbtByteArray(blocks0));
        s0.put("Data", new NbtByteArray(data0));

        NbtCompound s1 = new NbtCompound();
        s1.put("Y", new NbtByte((byte) 1));
        byte[] blocks1 = new byte[4096];
        byte[] data1 = new byte[2048];
        byte[] add1 = new byte[2048];
        setCell(blocks1, data1, add1, 100, 307, 0);
        setCell(blocks1, data1, add1, 101, 307, 3);
        setCell(blocks1, data1, add1, 102, 271, 1);
        setCell(blocks1, data1, add1, 103, 271, 2);
        setCell(blocks1, data1, add1, 104, 17, 4);
        setCell(blocks1, data1, add1, 4000, 4095, 15);
        s1.put("Blocks", new NbtByteArray(blocks1));
        s1.put("Data", new NbtByteArray(data1));
        s1.put("Add", new NbtByteArray(add1));

        NbtList sections = new NbtList();
        sections.add(s0);
        sections.add(s1);

        NbtList items = new NbtList();
        items.add(item((byte) 0, (short) 278, (short) 156, (byte) 1, true));
        items.add(item((byte) 1, (short) 5000, (short) 3, (byte) 6, true));
        items.add(item((byte) 2, (short) 339, (short) 0, (byte) 24, false));

        NbtCompound chestBe = new NbtCompound();
        chestBe.put("id", new NbtString("minecraft:chest"));
        chestBe.put("x", new NbtInt(5));
        chestBe.put("y", new NbtInt(0));
        chestBe.put("z", new NbtInt(5));
        chestBe.put("Items", items);
        NbtCompound furnaceBe = new NbtCompound();
        furnaceBe.put("id", new NbtString("minecraft:furnace"));
        furnaceBe.put("x", new NbtInt(6));
        furnaceBe.put("y", new NbtInt(0));
        furnaceBe.put("z", new NbtInt(5));
        NbtList tileEntities = new NbtList();
        tileEntities.add(chestBe);
        tileEntities.add(furnaceBe);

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

        byte[] biomes = new byte[256];
        Arrays.fill(biomes, (byte) 1);
        for (int x = 0; x < 16; x++) biomes[15 * 16 + x] = (byte) 2;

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
        Arrays.fill(surface, 64);
        heightmaps.put("MOTION_BLOCKING", new NbtIntArray(surface));
        level.put("Heightmaps", heightmaps);

        root.put("Level", level);
        return root;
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

    // ------------------------------------------------------------ scenarios

    static void generate(String goldenDir) throws Exception {
        Path dir = Paths.get(goldenDir);
        Files.createDirectories(dir);
        Path target = dir.resolve("legacy-1.12.2.nbt");
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        NbtWriter.writeRoot(buf, "", buildLegacyRoot(1343));
        Files.write(target, buf.toByteArray());
        System.out.println("generated " + target.toAbsolutePath());
    }

    static void roundtrip(String outFile) throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        NbtCompound canonical = LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        NbtCompound rebuilt = LegacyNumericCodec.fromCanonical(canonical, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
        NbtCompound origLevel = legacy.getCompound("Level");
        NbtCompound rebLevel = rebuilt.getCompound("Level");

        StringBuilder sb = new StringBuilder();
        boolean pass = true;
        String[] levelKeys = { "xPos", "zPos", "InhabitedTime", "TerrainPopulated", "HasStructures",
                "Heightmaps", "Biomes", "TileEntities", "Entities", "LastUpdate" };
        for (String key : levelKeys) {
            boolean eq = origLevel.get(key).equals(rebLevel.get(key));
            pass &= eq;
            sb.append("Level." + key + ": " + (eq ? "OK" : "DIFF") + "\n");
        }
        NbtList origSections = origLevel.getList("Sections");
        NbtList rebSections = rebLevel.getList("Sections");
        sb.append("sections kept: " + origSections.size() + " -> " + rebSections.size() + "\n");
        for (int i = 0; i < origSections.size(); i++) {
            NbtCompound o = (NbtCompound) origSections.get(i);
            NbtCompound r = (NbtCompound) rebSections.get(i);
            boolean eqBlocks = o.get("Blocks").equals(r.get("Blocks"));
            boolean eqData = o.get("Data").equals(r.get("Data"));
            boolean eqAdd = o.get("Add") == null ? r.get("Add") == null : o.get("Add").equals(r.get("Add"));
            pass &= eqBlocks && eqData && eqAdd;
            sb.append("section Y=").append(((NbtByte) o.get("Y")).value())
                    .append(": Blocks ").append(eqBlocks ? "OK" : "DIFF")
                    .append(", Data ").append(eqData ? "OK" : "DIFF")
                    .append(", Add ").append(eqAdd ? "OK" : "DIFF").append('\n');
        }
        // items reversal spot-checks
        NbtList origItems = ((NbtCompound) origLevel.getList("TileEntities").get(0)).getList("Items");
        NbtList rebItems = ((NbtCompound) rebLevel.getList("TileEntities").get(0)).getList("Items");
        boolean itemsEq = origItems.equals(rebItems);
        pass &= itemsEq;
        sb.append("chest items (numeric id + Damage + tag reversible): ").append(itemsEq ? "OK" : "DIFF").append('\n');
        NbtCompound first = (NbtCompound) rebItems.get(0);
        sb.append("sample restored item: id=" + ((NbtShort) first.get("id")).value()
                + " Damage=" + ((NbtShort) first.get("Damage")).value()
                + " Count=" + ((NbtByte) first.get("Count")).value() + "\n");

        sb.append(pass ? "ROUNDTRIP-PASS (1.12.2 -> canonical -> 1.12.2 semantic lossless)"
                : "ROUNDTRIP-FAIL").append('\n');
        java.nio.file.Files.write(Paths.get(outFile), sb.toString().getBytes("UTF-8"));
        System.out.println(sb.toString());
        if (!pass) System.exit(1);
    }

    static void missing(String outFile) throws Exception {
        NbtCompound legacy = buildLegacyRoot(1343);
        Map<String, NbtCompound> backup = new LinkedHashMap<String, NbtCompound>(STATES);
        STATES.keySet().removeIf(new java.util.function.Predicate<String>() {
            public boolean test(String k) { return k.startsWith("307:") || k.startsWith("271:"); }
        });
        String exportMsg;
        try {
            LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
            exportMsg = "(no error - unexpected)";
        } catch (CportFormatException e) {
            exportMsg = e.getMessage();
        } finally {
            STATES.clear();
            STATES.putAll(backup);
        }
        // import side: target registry lacks modded block
        NbtCompound canonical = LegacyNumericCodec.toCanonical(legacy, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        Map<String, int[]> backupEnc = new LinkedHashMap<String, int[]>(STATE_TO_ID_META);
        STATE_TO_ID_META.remove(stateKey(state("mymod:storage_drawer", "slots", "1")));
        String importMsg;
        try {
            LegacyNumericCodec.fromCanonical(canonical, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
            importMsg = "(no error - unexpected)";
        } catch (CportFormatException e) {
            importMsg = e.getMessage();
        } finally {
            STATE_TO_ID_META.clear();
            STATE_TO_ID_META.putAll(backupEnc);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("T33 missing-id contract (unknown numeric ids must produce an explicit error ").append('\n');
        sb.append("listing every missing id and never a corrupt/partial chunk).\n\n");
        sb.append("[export] source registry missing modded state ids 307/271:\n").append(exportMsg).append("\n\n");
        sb.append("[import] target registry missing canonical state 'mymod:storage_drawer':\n")
                .append(importMsg).append('\n');
        java.nio.file.Files.write(Paths.get(outFile), sb.toString().getBytes("UTF-8"));
        System.out.println(sb.toString());
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: LegacyFixtureTool12 generate|roundtrip|missing <path>");
            System.exit(2);
        }
        if ("generate".equals(args[0])) generate(args[1]);
        else if ("roundtrip".equals(args[0])) roundtrip(args[1]);
        else if ("missing".equals(args[0])) missing(args[1]);
        else { System.err.println("unknown mode"); System.exit(2); }
    }
}
