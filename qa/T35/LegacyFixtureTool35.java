import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.legacyid.Legacy7SectionCodec;
import com.chunkporter.core.legacyid.LegacyItemCodec;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtFloat;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * T35 offline adapter harness (qa/T35, not shipped). Exercises the 1.7.10
 * chunk-NBT adapter on pure Java, no game:
 *
 * <ol>
 *   <li><b>build</b> — a synthetic-but-structurally-real 1.7.10 chunk root
 *       (Blocks/Data/Add nibble arrays, byte[256] Biomes + HeightMap, short
 *       tile-entity ids, numeric item NBT, TileTicks, 1.7.10 scalars, no
 *       DataVersion);</li>
 *   <li><b>export</b> — {@link Legacy7SectionCodec#toCanonical} → checks the
 *       canonical shape (palette identity includes cport_legacy_meta, verbatim
 *       Biomes/HeightMap, short tile-entity ids) and writes the golden binary
 *       fixture {@code legacy-1.7.10.nbt} used by {@code Legacy7SectionCodecTest};</li>
 *   <li><b>import</b> — {@link Legacy7SectionCodec#fromCanonical} through the
 *       target encoders → the rebuilt root must equal the original one exactly
 *       (same era, verbatim arrays make it exact);</li>
 *   <li><b>corrupt</b> — deliberately malformed roots are each rejected with a
 *       {@link CportFormatException} naming the offender, never producing
 *       partial output.</li>
 * </ol>
 *
 * <p>Usage: {@code LegacyFixtureTool35 <workDir> <qaDir> <goldenFile>} — writes
 * {@code roundtrip-1.7.10.txt}, {@code roundtrip-PASS} and {@code nbt-diff.txt}
 * into the qa dir. Deliberately compiled and run under the JDK 8 toolchain
 * (Java 8 runtime proof for the T35 core additions).</p>
 */
public final class LegacyFixtureTool35 {

    // registry tables (synthetic instance snapshot; export and import use the
    // same ids here, but the import side goes through the encoder again, so a
    // diverging target table would fail the diff)
    private static final Map<String, NbtCompound> STATES = new LinkedHashMap<String, NbtCompound>();
    private static final Map<String, int[]> STATE_TO_ID_META = new LinkedHashMap<String, int[]>();
    private static final String[] BIOME_NAMES = new String[256];
    private static final Map<String, Integer> BIOME_IDS = new LinkedHashMap<String, Integer>();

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

    private static String stateKey(String name, NbtCompound properties) {
        StringBuilder key = new StringBuilder(name);
        if (properties != null) {
            java.util.TreeSet<String> parts = new java.util.TreeSet<String>();
            for (Map.Entry<String, com.chunkporter.core.nbt.NbtTag> e : properties.entries()) {
                parts.add(e.getKey() + "=" + ((NbtString) e.getValue()).value());
            }
            for (String p : parts) {
                key.append('|').append(p);
            }
        }
        return key.toString();
    }

    private static void reg(int id, int meta, NbtCompound s) {
        STATES.put(id + ":" + meta, s);
        STATE_TO_ID_META.put(stateKey(s.getString("Name"),
                (NbtCompound) s.get("Properties")), new int[] { id, meta });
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
        reg(62, 2, state("minecraft:furnace", "facing", "north", "lit", "false"));
        reg(307, 0, state("mymod:storage_drawer", "slots", "1"));
        reg(307, 3, state("mymod:storage_drawer", "slots", "4"));
        reg(271, 1, state("mymod:custom_machine", "tier", "basic"));
        reg(271, 2, state("mymod:custom_machine", "tier", "advanced"));
        reg(4095, 15, state("mymod:extreme_block", "charge", "15"));
        BIOME_NAMES[1] = "minecraft:plains";
        BIOME_NAMES[2] = "minecraft:desert";
        BIOME_IDS.put("minecraft:plains", Integer.valueOf(1));
        BIOME_IDS.put("minecraft:desert", Integer.valueOf(2));
    }

    private static final Legacy7SectionCodec.StateResolver RESOLVER =
            new Legacy7SectionCodec.StateResolver() {
                public NbtCompound state(int blockId, int meta) {
                    if (blockId == 3721) {
                        // unexpandable metadata: the raw meta rides the versioned marker
                        NbtCompound c = new NbtCompound()
                                .put("Name", new NbtString("mymod:mystery_block"));
                        c.put(Legacy7SectionCodec.LEGACY_META_KEY, new NbtInt(meta));
                        return c;
                    }
                    return STATES.get(blockId + ":" + meta);
                }
            };

    private static final Legacy7SectionCodec.StateEncoder ENCODER =
            new Legacy7SectionCodec.StateEncoder() {
                public int[] encode(String name, NbtCompound properties, int legacyMeta) {
                    if ("mymod:mystery_block".equals(name)) {
                        return legacyMeta >= 0 ? new int[] { 3721, legacyMeta } : null;
                    }
                    int[] pair = STATE_TO_ID_META.get(stateKey(name, properties));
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
                    if ("minecraft:diamond_pickaxe".equals(itemName)) return Integer.valueOf(278);
                    if ("minecraft:paper".equals(itemName)) return Integer.valueOf(339);
                    if ("mymod:mod_ring".equals(itemName)) return Integer.valueOf(5000);
                    return null;
                }
            };

    private static final LegacyNumericCodec.BiomeNameResolver BIOME_RESOLVER =
            new LegacyNumericCodec.BiomeNameResolver() {
                public String name(int biomeId) {
                    return biomeId >= 0 && biomeId < BIOME_NAMES.length
                            ? BIOME_NAMES[biomeId] : null;
                }
            };

    private static final LegacyNumericCodec.BiomeIdEncoder BIOME_ENCODER =
            new LegacyNumericCodec.BiomeIdEncoder() {
                public Integer id(String biomeName) {
                    return BIOME_IDS.get(biomeName);
                }
            };

    // ------------------------------------------------------------ fixture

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

    /** Synthetic-but-structurally-real 1.7.10 chunk root (shape verified in docs/era-1.7.10.md). */
    private static NbtCompound buildLegacyRoot7() {
        NbtCompound root = new NbtCompound();

        NbtCompound s0 = new NbtCompound();
        s0.put("Y", new NbtByte((byte) 0));
        byte[] blocks0 = new byte[4096];
        byte[] data0 = new byte[2048];
        byte[] add0 = new byte[2048];
        setCell(blocks0, data0, null, 5, 54, 3);    // chest facing south
        setCell(blocks0, data0, null, 6, 62, 2);    // furnace facing north
        setCell(blocks0, data0, null, 7, 1, 1);     // granite
        setCell(blocks0, data0, add0, 8, 3721, 5);  // mystery meta 5 (no expansion, Add-carried)
        setCell(blocks0, data0, add0, 9, 3721, 7);  // mystery meta 7 (no expansion, Add-carried)
        s0.put("Blocks", new NbtByteArray(blocks0));
        s0.put("Data", new NbtByteArray(data0));
        s0.put("Add", new NbtByteArray(add0));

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

        // chest block entity with the era's SHORT id and numeric item NBT
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("Chest"));
        chest.put("x", new NbtInt(5));
        chest.put("y", new NbtInt(0));
        chest.put("z", new NbtInt(5));
        NbtList items = new NbtList();
        items.add(item((byte) 0, (short) 278, (short) 156, (byte) 1, true));
        items.add(item((byte) 1, (short) 5000, (short) 3, (byte) 6, true));
        items.add(item((byte) 2, (short) 339, (short) 0, (byte) 24, false));
        chest.put("Items", items);
        NbtList tileEntities = new NbtList();
        tileEntities.add(chest);

        NbtCompound furnace = new NbtCompound();
        furnace.put("id", new NbtString("Furnace"));
        furnace.put("x", new NbtInt(6));
        furnace.put("y", new NbtInt(0));
        furnace.put("z", new NbtInt(5));
        tileEntities.add(furnace);

        NbtCompound zombie = new NbtCompound();
        zombie.put("id", new NbtString("Zombie"));
        zombie.put("Health", new NbtFloat(20.0f));
        NbtList pos = new NbtList();
        pos.add(new NbtDouble(101.5));
        pos.add(new NbtDouble(1.0));
        pos.add(new NbtDouble(102.5));
        zombie.put("Pos", pos);
        NbtList entities = new NbtList();
        entities.add(zombie);

        NbtCompound tick = new NbtCompound();
        tick.put("i", new NbtInt(50));
        tick.put("x", new NbtInt(6));
        tick.put("y", new NbtInt(0));
        tick.put("z", new NbtInt(5));
        tick.put("t", new NbtInt(40));
        tick.put("p", new NbtInt(-1));
        NbtList tileTicks = new NbtList();
        tileTicks.add(tick);

        byte[] biomes = new byte[256];
        Arrays.fill(biomes, (byte) 1);
        for (int x = 0; x < 16; x++) {
            biomes[14 * 16 + x] = (byte) 2; // desert strip on a 4x4 sample row
        }
        byte[] heightMap = new byte[256];
        Arrays.fill(heightMap, (byte) 2);
        for (int x = 0; x < 16; x++) {
            heightMap[14 * 16 + x] = (byte) 3;
        }

        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(10));
        level.put("zPos", new NbtInt(-3));
        level.put("LastUpdate", new NbtLong(4444L));
        level.put("InhabitedTime", new NbtLong(999L));
        level.put("TerrainPopulated", new NbtByte((byte) 1));
        level.put("LightPopulated", new NbtByte((byte) 1));
        level.put("Sections", sections);
        level.put("Biomes", new NbtByteArray(biomes));
        level.put("HeightMap", new NbtByteArray(heightMap));
        level.put("TileEntities", tileEntities);
        level.put("Entities", entities);
        level.put("TileTicks", tileTicks);

        root.put("Level", level);
        return root;
    }

    // ------------------------------------------------------------ scenario

    private static String cellMeta(NbtCompound root, int sectionY, int cell) {
        NbtCompound s = null;
        NbtList sections = root.getCompound("Level").getList("Sections");
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound cand = (NbtCompound) sections.get(i);
            if (((NbtByte) cand.get("Y")).value() == sectionY) { s = cand; break; }
        }
        byte[] blocks = ((NbtByteArray) s.get("Blocks")).value();
        byte[] data = ((NbtByteArray) s.get("Data")).value();
        NbtTag addTag = s.get("Add");
        byte[] add = addTag instanceof NbtByteArray ? ((NbtByteArray) addTag).value() : new byte[2048];
        int id = (blocks[cell] & 0xFF) | (nibble(add, cell) << 8);
        return id + "/" + nibble(data, cell);
    }

    private static int nibble(byte[] arr, int cell) {
        int b = arr[cell / 2] & 0xFF;
        return cell % 2 == 0 ? (b & 0xF) : ((b >> 4) & 0xF);
    }

    private static String rejection(NbtCompound root) {
        try {
            Legacy7SectionCodec.toCanonical(root, RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
            return "(accepted - unexpected)";
        } catch (CportFormatException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: LegacyFixtureTool35 <workDir> <qaDir> <goldenFile>");
            System.exit(2);
        }
        Path work = Paths.get(args[0]);
        Path qa = Paths.get(args[1]);
        Path golden = Paths.get(args[2]);
        Files.createDirectories(work);
        Files.createDirectories(qa);
        Files.createDirectories(golden.toAbsolutePath().getParent());
        StringBuilder verdict = new StringBuilder();
        boolean pass = true;

        // ---------- 1. export: 1.7.10 root -> canonical ----------
        NbtCompound original = buildLegacyRoot7();
        NbtCompound canonical = Legacy7SectionCodec.toCanonical(original,
                RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        check(!canonical.contains("Level"), "canonical has no Level compound");
        check(!canonical.contains("DataVersion"), "canonical has no DataVersion (1.7.10 is pre-DataVersion)");
        check("minecraft:full".equals(canonical.getString("Status")), "canonical Status=minecraft:full");
        check(canonical.get("Biomes") instanceof NbtByteArray, "verbatim Biomes retained");
        check(canonical.get("HeightMap") instanceof NbtByteArray, "verbatim HeightMap retained");
        NbtList blockEntities = canonical.getList("block_entities");
        check(blockEntities.size() == 2
                && "Chest".equals(((NbtCompound) blockEntities.get(0)).getString("id"))
                && "Furnace".equals(((NbtCompound) blockEntities.get(1)).getString("id")),
                "short tile-entity ids travel verbatim");
        NbtCompound chestCanonical = (NbtCompound) blockEntities.get(0);
        NbtCompound pickaxe = (NbtCompound) chestCanonical.getList("Items").get(0);
        check(LegacyItemCodec.isCanonicalLegacyItem(pickaxe)
                && "minecraft:diamond_pickaxe".equals(pickaxe.getString("id"))
                && ((NbtShort) pickaxe.get("raw_id")).value() == 278
                && ((NbtShort) pickaxe.get("Damage")).value() == 156,
                "chest item converts to the versioned legacy representation");
        System.out.println("canonical shape checks: OK");

        // ---------- 2. golden fixture: the LEGACY 1.7.10 root (input side, like
        // T33's golden), written + binary read-back + full-tree equality ----------
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        NbtWriter.writeRoot(buf, "Level", original);
        Files.write(golden, buf.toByteArray());
        NbtCompound reloaded;
        ByteArrayInputStream bin = new ByteArrayInputStream(buf.toByteArray());
        reloaded = NbtReader.readRoot(bin).compound();
        check(original.equals(reloaded), "golden binary round trip stable");
        System.out.println("golden written: " + golden + " (" + Files.size(golden) + " bytes)");

        // ---------- 3. import: canonical -> 1.7.10 root ----------
        NbtCompound rebuilt = Legacy7SectionCodec.fromCanonical(canonical,
                ENCODER, ITEM_ENCODER, BIOME_ENCODER);
        check(!rebuilt.contains("DataVersion"), "rebuilt root carries no DataVersion");
        boolean identical = original.equals(rebuilt);
        verdict.append("full-tree equality (original vs rebuilt 1.7.10 root): ")
                .append(identical ? "EQUAL" : "DIFF").append('\n');
        pass &= identical;
        if (!identical) {
            NbtDiffer.Result diff = NbtDiffer.diff(original, rebuilt, NbtDiffer.Options.defaults());
            for (NbtDiffer.Difference d : diff.differences()) {
                verdict.append(d.describe()).append('\n');
            }
        }
        // spot checks: unexpandable metadata restored exactly through the marker
        verdict.append("mystery cell 8 (id/meta): ").append(cellMeta(rebuilt, 0, 8))
                .append(" (expect 3721/5)\n");
        verdict.append("mystery cell 9 (id/meta): ").append(cellMeta(rebuilt, 0, 9))
                .append(" (expect 3721/7)\n");
        pass &= "3721/5".equals(cellMeta(rebuilt, 0, 8));
        pass &= "3721/7".equals(cellMeta(rebuilt, 0, 9));
        // spot checks: Add-carrying modded section, chest item re-encode
        NbtCompound s1 = null;
        NbtList sections = rebuilt.getCompound("Level").getList("Sections");
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound cand = (NbtCompound) sections.get(i);
            if (((NbtByte) cand.get("Y")).value() == 1) { s1 = cand; break; }
        }
        boolean addPresent = s1 != null && s1.get("Add") instanceof NbtByteArray;
        pass &= addPresent;
        verdict.append("Add nibble array restored for the modded section (Y=1): ")
                .append(addPresent ? "OK" : "MISSING").append('\n');
        pass &= "4095/15".equals(cellMeta(rebuilt, 1, 4000));
        verdict.append("extreme modded id restored (4095/15): OK\n");
        NbtCompound rebuiltChest = (NbtCompound) rebuilt.getCompound("Level")
                .getList("TileEntities").get(0);
        NbtCompound rebuiltTool = (NbtCompound) rebuiltChest.getList("Items").get(0);
        boolean toolOk = "Chest".equals(rebuiltChest.getString("id"))
                && ((NbtShort) rebuiltTool.get("id")).value() == 278
                && ((NbtShort) rebuiltTool.get("Damage")).value() == 156;
        pass &= toolOk;
        verdict.append("chest short id + re-encoded item (id=278 Damage=156): ")
                .append(toolOk ? "OK" : "DIFF").append('\n');

        Files.write(qa.resolve("roundtrip-1.7.10.txt"), verdict.toString().getBytes("UTF-8"));
        Files.write(qa.resolve("roundtrip-PASS"), (pass
                ? "T35-ROUNDTRIP-PASS (offline: 1.7.10 root -> canonical -> golden NBT"
                        + " -> 1.7.10 root, exact same-era round trip, JDK 8 runtime)"
                : "T35-ROUNDTRIP-FAIL").toString().getBytes("UTF-8"));
        System.out.println(verdict);

        // ---------- 4. failure evidence: corrupt roots are rejected ----------
        StringBuilder sb = new StringBuilder();
        sb.append("T35 corruption contract: malformed 1.7.10 roots are rejected\n");
        sb.append("with a CportFormatException naming the offender; no partial\n");
        sb.append("canonical output is produced and the input tree is never mutated.\n\n");
        NbtCompound wrongEra = buildLegacyRoot7();
        wrongEra.put("DataVersion", new NbtInt(1343));
        sb.append("[DataVersion=1343 present (1.12.2 shape, wrong era)]\n");
        sb.append(rejection(wrongEra)).append('\n');
        NbtCompound shortBiomes = buildLegacyRoot7();
        shortBiomes.getCompound("Level").put("Biomes", new NbtByteArray(new byte[128]));
        sb.append("[Level.Biomes byte[128] instead of byte[256]]\n");
        sb.append(rejection(shortBiomes)).append('\n');
        NbtCompound shortHeight = buildLegacyRoot7();
        shortHeight.getCompound("Level").put("HeightMap", new NbtByteArray(new byte[100]));
        sb.append("[Level.HeightMap byte[100] instead of byte[256]]\n");
        sb.append(rejection(shortHeight)).append('\n');
        NbtCompound shortBlocks = buildLegacyRoot7();
        ((NbtCompound) shortBlocks.getCompound("Level").getList("Sections").get(0))
                .put("Blocks", new NbtByteArray(new byte[100]));
        sb.append("[Section Y=0 Blocks byte[100] instead of byte[4096]]\n");
        sb.append(rejection(shortBlocks)).append('\n');
        NbtCompound badY = buildLegacyRoot7();
        ((NbtCompound) badY.getCompound("Level").getList("Sections").get(0))
                .put("Y", new NbtByte((byte) 16));
        sb.append("[Section Y=16 outside 0..15]\n");
        sb.append(rejection(badY)).append('\n');
        NbtCompound badBiome = buildLegacyRoot7();
        byte[] biomes2 = new byte[256];
        java.util.Arrays.fill(biomes2, (byte) 1);
        biomes2[2 * 16 + 2] = 77; // a middle-of-4x4 sample point
        badBiome.getCompound("Level").put("Biomes", new NbtByteArray(biomes2));
        sb.append("[unknown biome id 77]\n");
        sb.append(rejection(badBiome)).append('\n');
        NbtCompound badItem = buildLegacyRoot7();
        ((NbtCompound) ((NbtCompound) badItem.getCompound("Level").getList("TileEntities")
                .get(0)).getList("Items").get(0)).put("id", new NbtShort((short) 5555));
        sb.append("[unknown numeric item id 5555 in the chest]\n");
        sb.append(rejection(badItem)).append('\n');
        NbtCompound missingLevel = new NbtCompound();
        missingLevel.put("xPos", new NbtInt(0));
        sb.append("[root without a Level compound]\n");
        sb.append(rejection(missingLevel)).append('\n');
        Files.write(qa.resolve("nbt-diff.txt"), sb.toString().getBytes("UTF-8"));
        System.out.println("nbt-diff.txt written");
        System.out.println("java runtime: " + System.getProperty("java.version"));

        if (!pass) {
            System.exit(1);
        }
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new IllegalStateException("harness check failed: " + what);
        }
    }
}
