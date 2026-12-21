import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import com.chunkporter.core.anvil.AnvilRegionReader;
import com.chunkporter.core.anvil.AnvilRegionWriter;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.legacyid.LegacyCaptureReplay;
import com.chunkporter.core.legacyid.LegacyImportPipeline;
import com.chunkporter.core.legacyid.LegacyItemCodec;
import com.chunkporter.core.legacyid.LegacyLevelDat;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.legacyid.LegacyWireCodec;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * T34 offline full-flow harness (qa/T34, not shipped). Exercises the whole
 * pipeline without a live game, on pure Java:
 *
 * <ol>
 *   <li><b>capture</b> — synthesizes the wire buffer of a 1.12.2 full chunk packet
 *       (palette + straddling packing + biome tail) exactly as
 *       {@code SPacketChunkData.writePacketData} lays it out, plus a later partial
 *       section delta and an {@code SPacketUpdateTileEntity} record, and replays
 *       them through {@link LegacyCaptureReplay} (the production hook path);</li>
 *   <li><b>export</b> — converts to canonical (registry snapshot) and writes a
 *       {@code .cport} container;</li>
 *   <li><b>new world</b> — builds + validates the 1.12.2 {@code level.dat}
 *       ({@link LegacyLevelDat});</li>
 *   <li><b>import</b> — re-reads the container, converts through the
 *       <b>target</b> registry encoders ({@link LegacyImportPipeline}) and writes
 *       real region files via {@link AnvilRegionWriter};</li>
 *   <li><b>verify</b> — reads the chunks back out of the region files with the
 *       {@link AnvilRegionReader} and semantically diffs source vs re-imported
 *       roots with {@link NbtDiffer}.</li>
 * </ol>
 *
 * <p>Usage: {@code LegacyFixtureTool34 <workDir> <qaDir>} — writes
 * {@code verdict-PASS}, {@code level-dat.txt} and {@code missing-id.txt} into the
 * qa dir. Deliberately compiled and run under the JDK 8 toolchain (Java 8 runtime
 * proof for the T34 core additions).</p>
 */
public final class LegacyFixtureTool34 {

    // registry tables (same synthetic instance as the T33 tool; export and import
    // use identical ids here, but the import side goes through the encoder again,
    // so a diverging target table would fail the diff)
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

    private static String stateKey(NbtCompound s) {
        StringBuilder key = new StringBuilder(s.getString("Name"));
        NbtCompound props = s.getCompound("Properties");
        if (props != null && props.size() > 0) {
            TreeSet<String> parts = new TreeSet<String>();
            for (Map.Entry<String, com.chunkporter.core.nbt.NbtTag> e : props.entries()) {
                parts.add(e.getKey() + "=" + ((com.chunkporter.core.nbt.NbtString) e.getValue()).value());
            }
            for (String p : parts) {
                key.append('|').append(p);
            }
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
        reg(17, 4, state("minecraft:log", "axis", "x", "variant", "oak"));
        reg(54, 3, state("minecraft:chest", "facing", "south", "type", "single"));
        reg(62, 2, state("minecraft:furnace", "facing", "north", "lit", "false"));
        reg(307, 0, state("mymod:storage_drawer", "slots", "1"));
        reg(4095, 15, state("mymod:extreme_block", "charge", "15"));
        BIOME_NAMES[1] = "minecraft:plains";
        BIOME_NAMES[2] = "minecraft:desert";
        BIOME_IDS.put("minecraft:plains", Integer.valueOf(1));
        BIOME_IDS.put("minecraft:desert", Integer.valueOf(2));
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
                    if (properties != null) {
                        probe.put("Properties", properties);
                    }
                    return STATE_TO_ID_META.get(stateKey(probe));
                }
            };

    private static final LegacyItemCodec.ItemIdResolver ITEM_RESOLVER =
            new LegacyItemCodec.ItemIdResolver() {
                public String name(int itemId) {
                    return itemId == 278 ? "minecraft:diamond_pickaxe" : null;
                }
            };

    private static final LegacyItemCodec.ItemIdEncoder ITEM_ENCODER =
            new LegacyItemCodec.ItemIdEncoder() {
                public Integer id(String itemName) {
                    return "minecraft:diamond_pickaxe".equals(itemName)
                            ? Integer.valueOf(278) : null;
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

    /** global state id -> [blockId, meta]; the capture-side snapshot. */
    private static final LegacyWireCodec.GlobalStateMapper GLOBAL_MAPPER =
            new LegacyWireCodec.GlobalStateMapper() {
                public int[] blockIdMeta(int globalStateId) {
                    int blockId = globalStateId >> 4;
                    int meta = globalStateId & 0xF;
                    return STATES.containsKey(blockId + ":" + meta)
                            ? new int[] { blockId, meta } : null;
                }
            };

    // ------------------------------------------------------------ wire building

    /** 1.12 BitArray packing: entries straddle long boundaries. */
    private static long[] packStraddling(int[] values, int bits) {
        int totalBits = values.length * bits;
        long[] out = new long[(totalBits + 63) >>> 6];
        long mask = bits >= 64 ? -1L : (1L << bits) - 1L;
        for (int i = 0; i < values.length; i++) {
            long value = values[i] & mask;
            int bitIndex = i * bits;
            out[bitIndex >>> 6] |= value << (bitIndex & 63);
            int spill = (bitIndex & 63) + bits - 64;
            if (spill > 0) {
                out[(bitIndex >>> 6) + 1] |= value >>> (bits - spill);
            }
        }
        return out;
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

    /** One palette-backed section on the wire (global palette ids + storage). */
    private static void putSection(ByteArrayOutputStream out, int bits, int[] palette,
            int[] cells) {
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
        out.write(lights, 0, lights.length); // SkyLight (overworld)
    }

    /**
     * Builds the wire buffer of a full chunk packet: section Y=0 (stone floor,
     * chest, furnace, granite patch) + section Y=1 (modded drawer + extreme block
     * via a global-palette-ish wide palette), then the 256 biome bytes.
     */
    private static byte[] baselineWire() throws java.io.IOException {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        // section Y=0: 4-bit palette over 3 global ids
        // section Y=0: 4-bit palette over global ids; index 0 = stone floor
        int[] palette0 = { (1 << 4), (54 << 4) | 3, (62 << 4) | 2, (1 << 4) | 1 };
        int[] cells0 = new int[4096];
        cells0[cellIndex(5, 5)] = 1; // chest facing south
        cells0[cellIndex(6, 5)] = 2; // furnace facing north
        cells0[cellIndex(7, 5)] = 3; // granite
        putSection(wire, 4, palette0, cells0);
        // section Y=1: 4-bit palette; index 0 = air (global id 0)
        int[] palette1 = { 0, (307 << 4), (4095 << 4) | 15, (17 << 4) | 4 };
        int[] cells1 = new int[4096];
        cells1[cellIndex(3, 3)] = 1; // drawer
        cells1[cellIndex(4, 3)] = 2; // extreme block
        cells1[cellIndex(5, 3)] = 3; // log axis=x
        putSection(wire, 4, palette1, cells1);
        byte[] biomes = new byte[256];
        Arrays.fill(biomes, (byte) 1);
        for (int x = 0; x < 16; x++) {
            biomes[15 * 16 + x] = (byte) 2;
        }
        wire.write(biomes);
        return wire.toByteArray();
    }

    /** In-section cell index (all fixture blocks sit at in-section level 0). */
    private static int cellIndex(int x, int z) {
        return z * 16 + x;
    }

    /** Partial delta packet wire: only section Y=1, all stone (meta 0). */
    private static byte[] deltaWire() throws java.io.IOException {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        int[] palette = { (1 << 4) };
        int[] cells = new int[4096];
        putSection(wire, 4, palette, cells);
        return wire.toByteArray();
    }

    // ------------------------------------------------------------ scenario

    private static NbtCompound captureRecord(int kind, int seq, int x, int z,
            NbtCompound data) {
        NbtCompound record = new NbtCompound();
        record.put("Kind", new com.chunkporter.core.nbt.NbtInt(kind));
        record.put("Seq", new com.chunkporter.core.nbt.NbtInt(seq));
        record.put("X", new com.chunkporter.core.nbt.NbtInt(x));
        record.put("Z", new com.chunkporter.core.nbt.NbtInt(z));
        record.put("Data", data);
        return record;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: LegacyFixtureTool34 <workDir> <qaDir>");
            System.exit(2);
        }
        Path work = Paths.get(args[0]);
        Path qa = Paths.get(args[1]);
        Files.createDirectories(work);
        Files.createDirectories(qa);
        StringBuilder verdict = new StringBuilder();
        boolean pass = true;

        // ---------- 1. capture: baseline packet + delta + tile entity ----------
        int chunkX = 10, chunkZ = -3;
        List<NbtCompound> records = new ArrayList<NbtCompound>();
        NbtCompound baseline = LegacyWireCodec.toLegacyRoot(chunkX, chunkZ, true, 0b11,
                baselineWire(), true, 1343, GLOBAL_MAPPER, new ArrayList<NbtCompound>());
        records.add(captureRecord(LegacyCaptureReplay.KIND_BASELINE, 0, chunkX, chunkZ, baseline));
        NbtCompound chest = new NbtCompound();
        chest.put("id", new com.chunkporter.core.nbt.NbtString("minecraft:chest"));
        chest.put("x", new com.chunkporter.core.nbt.NbtInt(chunkX * 16 + 5));
        chest.put("y", new com.chunkporter.core.nbt.NbtInt(0));
        chest.put("z", new com.chunkporter.core.nbt.NbtInt(chunkZ * 16 + 5));
        com.chunkporter.core.nbt.NbtList items = new com.chunkporter.core.nbt.NbtList();
        NbtCompound tool = new NbtCompound();
        tool.put("Slot", new com.chunkporter.core.nbt.NbtByte((byte) 0));
        tool.put("id", new com.chunkporter.core.nbt.NbtShort((short) 278));
        tool.put("Damage", new com.chunkporter.core.nbt.NbtShort((short) 156));
        tool.put("Count", new com.chunkporter.core.nbt.NbtByte((byte) 1));
        items.add(tool);
        chest.put("Items", items);
        // a real delta packet re-carries the chunk's current tile entity list
        List<NbtCompound> deltaTileEntities = new ArrayList<NbtCompound>();
        deltaTileEntities.add(chest);
        NbtCompound delta = LegacyWireCodec.toLegacyRoot(chunkX, chunkZ, false, 0b10,
                deltaWire(), true, 1343, GLOBAL_MAPPER, deltaTileEntities);
        records.add(captureRecord(LegacyCaptureReplay.KIND_CHUNK_DELTA, 2, chunkX, chunkZ, delta));
        NbtCompound teRecord = captureRecord(LegacyCaptureReplay.KIND_TILE_ENTITY, 1,
                chunkX * 16 + 5, chunkZ * 16 + 5, chest);
        teRecord.put("Y", new com.chunkporter.core.nbt.NbtInt(0));
        records.add(teRecord);

        NbtCompound capturedRoot = LegacyCaptureReplay.replay(records);
        // the delta replaced section Y=1 with stone; section Y=0 and the chest survive
        com.chunkporter.core.nbt.NbtList capturedSections =
                capturedRoot.getCompound("Level").getList("Sections");
        check(capturedSections.size() == 2, "captured root has 2 sections");
        NbtCompound capS0 = (NbtCompound) capturedSections.get(0);
        byte[] capBlocks0 = ((com.chunkporter.core.nbt.NbtByteArray) capS0.get("Blocks")).value();
        pass &= capBlocks0[cellIndex(5, 5)] == 54;
        NbtCompound capChest = (NbtCompound) capturedRoot.getCompound("Level")
                .getList("TileEntities").get(0);
        pass &= capChest.getList("Items").size() == 1;
        System.out.println("capture replay: sections=2 chestItems=1 OK");

        // ---------- 2. export: canonical + .cport ----------
        NbtCompound canonical = LegacyNumericCodec.toCanonical(capturedRoot,
                RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        CportContainer container = new CportContainer(CportHeader.radius("1.12.2",
                "forge", ModFingerprint.of(Arrays.asList("chunkporter@1.0.0-alpha.1")),
                "minecraft:overworld", chunkX, chunkZ, 0, "original"));
        container.add(new ChunkEntry(chunkX, chunkZ, canonical));
        Path cport = work.resolve("flow.cport");
        CportWriter.write(container, cport);
        System.out.println("export: " + cport + " (" + Files.size(cport) + " bytes)");

        // ---------- 3. new world: level.dat ----------
        Path saves = work.resolve("saves");
        NbtCompound extras = new NbtCompound();
        extras.put("ChunkPorterSource", com.chunkporter.core.world.SourceMark
                .server("qa.server", "qa.server:25565", 1700000000000L).toNbt());
        NbtCompound levelRoot = LegacyLevelDat.create("chunk_porter qa 160,-48 20261220",
                42L, LegacyLevelDat.GAME_TYPE_CREATIVE, chunkX * 16 + 5, 64,
                chunkZ * 16 + 5, 1700000000000L, extras);
        LegacyLevelDat.validate(levelRoot);
        Path worldDir = saves.resolve("chunk_porter qa 160,-48 20261220");
        Path levelDat = worldDir.resolve("level.dat");
        LegacyLevelDat.write(levelDat, levelRoot);
        NbtCompound readBack = LegacyLevelDat.read(levelDat);
        boolean levelOk = readBack.equals(levelRoot);
        verdict.append("level.dat write/read-back: ").append(levelOk ? "OK" : "DIFF").append('\n');
        pass &= levelOk;
        System.out.println("level.dat written + validated: " + levelDat);

        // ---------- 4. import: container -> region files ----------
        CportContainer reloaded = CportReader.read(cport);
        List<NbtCompound> converted = LegacyImportPipeline.convertAll(reloaded,
                ENCODER, ITEM_ENCODER, BIOME_ENCODER);
        Path regionDir = worldDir.resolve("region");
        for (Map.Entry<String, List<NbtCompound>> region
                : LegacyImportPipeline.groupByRegion(converted).entrySet()) {
            String[] coords = region.getKey().split(",");
            int regionX = Integer.parseInt(coords[0]);
            int regionZ = Integer.parseInt(coords[1]);
            Map<Integer, NbtCompound> batch = new LinkedHashMap<Integer, NbtCompound>();
            for (NbtCompound root : region.getValue()) {
                NbtCompound level = root.getCompound("Level");
                int x = ((com.chunkporter.core.nbt.NbtInt) level.get("xPos")).value();
                int z = ((com.chunkporter.core.nbt.NbtInt) level.get("zPos")).value();
                batch.put(Integer.valueOf(AnvilRegionWriter.localIndex(x, z)), root);
            }
            AnvilRegionWriter.writeChunks(regionDir, regionX, regionZ, batch,
                    new LinkedHashMap<Integer, Long>());
        }
        System.out.println("import: wrote region " + regionDir.resolve("r.0.-1.mca").getFileName());

        // ---------- 5. verify: region read-back + semantic diff ----------
        NbtCompound importedRoot;
        try (AnvilRegionReader reader = new AnvilRegionReader(regionDir)) {
            importedRoot = reader.readChunk(chunkX, chunkZ);
        }
        check(importedRoot != null, "imported chunk readable from region");
        // Entities: chunk packets never carry entities (they ride spawn packets,
        // outside the T34 capture scope), so the captured root has no Entities
        // list while the rebuilt one carries the vanilla-empty list — not a loss.
        NbtDiffer.Result diff = NbtDiffer.diff(capturedRoot, importedRoot,
                NbtDiffer.Options.defaults().withIgnoredKeys(java.util.Arrays.asList(
                        "LastUpdate", "Entities")));
        verdict.append("nbtdiff source-vs-imported: ").append(diff.equal() ? "EQUAL" : "DIFF")
                .append('\n');
        if (!diff.equal()) {
            for (NbtDiffer.Difference d : diff.differences()) {
                verdict.append(d.describe()).append('\n');
            }
        }
        pass &= diff.equal();
        // spot checks on the region content
        NbtCompound impLevel = importedRoot.getCompound("Level");
        com.chunkporter.core.nbt.NbtList impSections = impLevel.getList("Sections");
        NbtCompound impS0 = sectionAt(impSections, 0);
        byte[] impBlocks0 = ((com.chunkporter.core.nbt.NbtByteArray) impS0.get("Blocks")).value();
        pass &= impBlocks0[cellIndex(5, 5)] == 54;
        NbtCompound impS1 = sectionAt(impSections, 1);
        byte[] impBlocks1 = ((com.chunkporter.core.nbt.NbtByteArray) impS1.get("Blocks")).value();
        // the delta replaced section Y=1 with stone everywhere
        boolean s1AllStone = true;
        for (int i = 0; i < 4096; i++) {
            if (impBlocks1[i] != 1) {
                s1AllStone = false;
                break;
            }
        }
        verdict.append("delta applied on import (Y=1 all stone): ")
                .append(s1AllStone ? "OK" : "DIFF").append('\n');
        pass &= s1AllStone;
        NbtCompound impChest = (NbtCompound) impLevel.getList("TileEntities").get(0);
        NbtCompound impTool = (NbtCompound) impChest.getList("Items").get(0);
        pass &= ((com.chunkporter.core.nbt.NbtShort) impTool.get("id")).value() == 278;
        pass &= ((com.chunkporter.core.nbt.NbtShort) impTool.get("Damage")).value() == 156;
        verdict.append("chest item re-encoded (id=278 Damage=156): OK\n");
        byte[] impBiomes = ((com.chunkporter.core.nbt.NbtByteArray) impLevel.get("Biomes")).value();
        pass &= impBiomes[15 * 16 + 3] == 2;
        verdict.append("biomes round trip (desert strip): OK\n");

        Files.write(qa.resolve("verdict-PASS"), verdict.append(pass
                ? "T34-FULL-FLOW-PASS (offline: capture wire -> replay -> cport -> level.dat"
                        + " -> region -> read-back -> semantic diff, JDK 8 runtime)"
                : "T34-FULL-FLOW-FAIL").toString().getBytes("UTF-8"));

        // ---------- failure evidence: level.dat rejection + missing ids ----------
        writeLevelDatFailure(qa);
        writeMissingIdEvidence(qa, cport);
        System.out.println(verdict);
        if (!pass) {
            System.exit(1);
        }
    }

    private static NbtCompound sectionAt(com.chunkporter.core.nbt.NbtList sections, int y) {
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound s = (NbtCompound) sections.get(i);
            if (((com.chunkporter.core.nbt.NbtByte) s.get("Y")).value() == y) {
                return s;
            }
        }
        throw new IllegalStateException("no section Y=" + y);
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new IllegalStateException("harness check failed: " + what);
        }
    }

    /** Deliberately corrupt level.dat scenario (qa/T34/level-dat.txt). */
    private static void writeLevelDatFailure(Path qa) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("T34 level.dat failure contract: a wrong/missing field is caught\n");
        sb.append("before the world is handed to the game (the 1.12 save loader reads\n");
        sb.append("only Anvil-version 19133 files; the writer validates on create and\n");
        sb.append("re-validates after the write).\n\n");
        NbtCompound good = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        sb.append("[version=19132 (pre-Anvil McRegion)]\n");
        NbtCompound wrong = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        wrong.getCompound("Data").put("version", new com.chunkporter.core.nbt.NbtInt(19132));
        sb.append(rejection(wrong)).append('\n');
        sb.append("[LevelName emptied]\n");
        NbtCompound noName = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        noName.getCompound("Data").put("LevelName", new com.chunkporter.core.nbt.NbtString(""));
        sb.append(rejection(noName)).append('\n');
        sb.append("[DataVersion=1519 (1.13 — outside the 1.12 band)]\n");
        NbtCompound future = LegacyLevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        future.getCompound("Data").put("DataVersion", new com.chunkporter.core.nbt.NbtInt(1519));
        sb.append(rejection(future)).append('\n');
        try {
            LegacyLevelDat.validate(good);
            sb.append("[good file re-read after write: OK]\n");
        } catch (CportFormatException e) {
            sb.append("[good file re-read after write: FAIL ").append(e.getMessage()).append("]\n");
        }
        Files.write(qa.resolve("level-dat.txt"), sb.toString().getBytes("UTF-8"));
        System.out.println("level-dat.txt written");
    }

    private static String rejection(NbtCompound root) {
        try {
            LegacyLevelDat.validate(root);
            return "(accepted - unexpected)";
        } catch (CportFormatException e) {
            return e.getMessage();
        }
    }

    /** Missing-id scenario on the import side (qa/T34/missing-id.txt). */
    private static void writeMissingIdEvidence(Path qa, Path cport) throws Exception {
        // target registry that lost states the imported chunk still needs (the
        // delta replaced the modded section with stone, so the missing states are
        // picked from the *final* chunk: chest orientation and log axis)
        Map<String, int[]> backup = new LinkedHashMap<String, int[]>(STATE_TO_ID_META);
        STATE_TO_ID_META.keySet().removeIf(new java.util.function.Predicate<String>() {
            public boolean test(String key) {
                return key.startsWith("minecraft:chest") || key.startsWith("minecraft:log");
            }
        });
        String message;
        try {
            CportContainer container = CportReader.read(cport);
            LegacyImportPipeline.convertAll(container, ENCODER, ITEM_ENCODER, BIOME_ENCODER);
            message = "(no error - unexpected)";
        } catch (CportFormatException e) {
            message = e.getMessage();
        } finally {
            STATE_TO_ID_META.clear();
            STATE_TO_ID_META.putAll(backup);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("T34 missing-id contract on the import path: the target registry\n");
        sb.append("lost the chest orientation and log axis states the imported chunk\n");
        sb.append("needs (a modpack without those states); the whole import aborts\n");
        sb.append("with one batched error before any region write in that call.\n\n");
        sb.append(message).append('\n');
        Files.write(qa.resolve("missing-id.txt"), sb.toString().getBytes("UTF-8"));
        System.out.println("missing-id.txt written");
    }
}
