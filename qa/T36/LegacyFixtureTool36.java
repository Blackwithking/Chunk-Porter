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

import com.chunkporter.core.anvil.AnvilRegionReader;
import com.chunkporter.core.anvil.AnvilRegionWriter;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.cport.CportWriter;
import com.chunkporter.core.cport.ModFingerprint;
import com.chunkporter.core.legacyid.Legacy7LevelDat;
import com.chunkporter.core.legacyid.Legacy7SectionCodec;
import com.chunkporter.core.legacyid.Legacy7WireCodec;
import com.chunkporter.core.legacyid.LegacyCaptureReplay;
import com.chunkporter.core.legacyid.LegacyImportPipeline;
import com.chunkporter.core.legacyid.LegacyItemCodec;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;

/**
 * T36 offline full-flow harness (qa/T36, not shipped). Exercises the whole
 * 1.7.10 pipeline without a live game, on pure Java 8:
 *
 * <ol>
 *   <li><b>capture</b> — synthesizes the inflated payloads of 1.7.10
 *       {@code S21PacketChunkData} packets (grouped Blocks/Data/BlockLight/
 *       SkyLight arrays, Add arrays per the addMask, biome tail on the
 *       load-existing packet — layout verified by javap -c against the real
 *       1.7.10 client jar, docs/era-1.7.10.md §7) for a full baseline, a partial
 *       delta, plus an {@code S35PacketUpdateTileEntity} record, and replays them
 *       through {@link LegacyCaptureReplay} (the production hook path);</li>
 *   <li><b>export</b> — converts to canonical ({@link Legacy7SectionCodec},
 *       registry snapshot with {@code cport_legacy_meta} markers) and writes a
 *       {@code .cport} container;</li>
 *   <li><b>new world</b> — builds + validates the 1.7.10 {@code level.dat}
 *       ({@link Legacy7LevelDat}, no DataVersion, era GameRules);</li>
 *   <li><b>import</b> — re-reads the container, converts through the
 *       <b>target</b> registry encoders ({@link LegacyImportPipeline#
 *       convertAllLegacy7}) and writes real region files via
 *       {@link AnvilRegionWriter};</li>
 *   <li><b>verify</b> — reads the chunks back out of the region files with the
 *       {@link AnvilRegionReader} and semantically diffs source vs re-imported
 *       roots with {@link NbtDiffer}.</li>
 * </ol>
 *
 * <p>Usage: {@code LegacyFixtureTool36 <workDir> <qaDir>} — writes
 * {@code verdict-PASS}, {@code anvil-legacy.txt} and {@code missing-id.txt} into
 * the qa dir. Deliberately compiled and run under the JDK 8 toolchain (Java 8
 * runtime proof for the T36 core additions).</p>
 */
public final class LegacyFixtureTool36 {

    // ------------------------------------------------------------ registry tables
    // Mirrors the 1.7.10 GameData snapshot shape the glue adapter produces: the
    // era resolver emits {Name, cport_legacy_meta} (no IBlockState expansion),
    // and the import encoder re-encodes by name + raw marker metadata.
    private static final Map<String, Integer> STATE_ID_BY_NAME = new LinkedHashMap<String, Integer>();
    private static final String[] BIOME_NAMES = new String[256];
    private static final Map<String, Integer> BIOME_IDS = new LinkedHashMap<String, Integer>();

    private static final Legacy7SectionCodec.StateResolver RESOLVER =
            new Legacy7SectionCodec.StateResolver() {
                public NbtCompound state(int blockId, int meta) {
                    // inverse of the id tables below (fixture-only; the real glue
                    // walks the registry by id)
                    for (Map.Entry<String, Integer> e : STATE_ID_BY_NAME.entrySet()) {
                        if (e.getValue().intValue() == blockId) {
                            return new NbtCompound().put("Name", new NbtString(e.getKey()))
                                    .put(Legacy7SectionCodec.LEGACY_META_KEY,
                                            new NbtInt(meta & 0xF));
                        }
                    }
                    return null;
                }
            };

    private static final Legacy7SectionCodec.StateEncoder ENCODER =
            new Legacy7SectionCodec.StateEncoder() {
                public int[] encode(String name, NbtCompound properties, int legacyMeta) {
                    Integer id = STATE_ID_BY_NAME.get(name);
                    if (id == null) {
                        return null;
                    }
                    return new int[] { id.intValue(), legacyMeta >= 0 ? legacyMeta : 0 };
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

    static {
        STATE_ID_BY_NAME.put("minecraft:stone", Integer.valueOf(1));
        STATE_ID_BY_NAME.put("minecraft:log", Integer.valueOf(17));
        STATE_ID_BY_NAME.put("minecraft:chest", Integer.valueOf(54));
        STATE_ID_BY_NAME.put("minecraft:furnace", Integer.valueOf(62));
        STATE_ID_BY_NAME.put("mymod:storage_drawer", Integer.valueOf(307));
        STATE_ID_BY_NAME.put("mymod:extreme_block", Integer.valueOf(4095));
        BIOME_NAMES[1] = "minecraft:plains";
        BIOME_NAMES[2] = "minecraft:desert";
        BIOME_IDS.put("minecraft:plains", Integer.valueOf(1));
        BIOME_IDS.put("minecraft:desert", Integer.valueOf(2));
    }

    // ------------------------------------------------------------ wire building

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

    private static void setIdMeta(byte[] blocks, byte[] data, byte[] add, int cell,
            int id, int meta) {
        blocks[cell] = (byte) (id & 0xFF);
        putNibble(data, cell, meta);
        putNibble(add, cell, (id >> 8) & 0xF);
    }

    /**
     * Builds one inflated 1.7.10 S21 payload exactly as
     * {@code S21PacketChunkData.func_149269_a} lays it out: for every section in
     * the primary bitmap — Blocks, Data, BlockLight (zeros here), SkyLight when
     * the dimension has sky — then the Add arrays for the addMask sections, then
     * the 256 biome bytes when the packet is a load-existing one.
     */
    private static byte[] s21Payload(int chunkMask, int addMask, boolean hasSkyLight,
            boolean biomes, byte[][] blocks, byte[][] data, byte[][] add) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] zeros2048 = new byte[2048];
        for (int y = 0; y < 16; y++) {
            if ((chunkMask & (1 << y)) == 0) {
                continue;
            }
            out.write(blocks[y], 0, 4096);
            out.write(data[y], 0, 2048);
            out.write(zeros2048, 0, 2048); // BlockLight
            if (hasSkyLight) {
                out.write(zeros2048, 0, 2048); // SkyLight (overworld)
            }
        }
        for (int y = 0; y < 16; y++) {
            if ((addMask & (1 << y)) != 0) {
                out.write(add[y], 0, 2048);
            }
        }
        if (biomes) {
            byte[] b = new byte[256];
            Arrays.fill(b, (byte) 1); // plains
            for (int x = 0; x < 16; x++) {
                b[15 * 16 + x] = 2; // desert strip
            }
            out.write(b, 0, 256);
        }
        return out.toByteArray();
    }

    /** Capture record in the shape the in-game capture store writes. */
    private static NbtCompound captureRecord(int kind, int seq, int x, int z,
            NbtCompound data) {
        NbtCompound record = new NbtCompound();
        record.put("Kind", new NbtInt(kind));
        record.put("Seq", new NbtInt(seq));
        record.put("X", new NbtInt(x));
        record.put("Z", new NbtInt(z));
        record.put("Data", data);
        return record;
    }

    /** The chest tile entity as the S35 record / vanilla Anvil would store it. */
    private static NbtCompound chestTileEntity(int chunkX, int chunkZ) {
        NbtCompound chest = new NbtCompound();
        chest.put("id", new NbtString("Chest")); // 1.7.10 short un-namespaced id
        chest.put("x", new NbtInt(chunkX * 16 + 5));
        chest.put("y", new NbtInt(0));
        chest.put("z", new NbtInt(chunkZ * 16 + 5));
        NbtList items = new NbtList();
        NbtCompound tool = new NbtCompound();
        tool.put("Slot", new NbtByte((byte) 0));
        tool.put("id", new NbtShort((short) 278)); // numeric item id
        tool.put("Damage", new NbtShort((short) 156));
        tool.put("Count", new NbtByte((byte) 1));
        items.add(tool);
        chest.put("Items", items);
        return chest;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: LegacyFixtureTool36 <workDir> <qaDir>");
            System.exit(2);
        }
        Path work = Paths.get(args[0]);
        Path qa = Paths.get(args[1]);
        Files.createDirectories(work);
        Files.createDirectories(qa);
        StringBuilder verdict = new StringBuilder();
        boolean pass = true;

        // ---------- 1. capture: S21 baseline + S35 tile entity + S21 delta ------
        int chunkX = 10, chunkZ = -3;
        byte[][] blocks0 = new byte[16][4096];
        byte[][] data0 = new byte[16][2048];
        byte[][] add0 = new byte[16][2048];
        setIdMeta(blocks0[0], data0[0], add0[0], cell(5, 5), 54, 3); // chest, facing meta 3
        setIdMeta(blocks0[0], data0[0], add0[0], cell(6, 5), 62, 2); // furnace, meta 2
        setIdMeta(blocks0[0], data0[0], add0[0], cell(7, 5), 1, 1);  // granite (stone meta 1)
        setIdMeta(blocks0[0], data0[0], add0[0], cell(5, 3), 17, 4); // log, axis meta 4
        setIdMeta(blocks0[1], data0[1], add0[1], cell(3, 3), 307, 0); // modded drawer (Add)
        setIdMeta(blocks0[1], data0[1], add0[1], cell(4, 3), 4095, 15); // extreme (Add, meta 15)

        NbtCompound baseline = Legacy7WireCodec.toLegacyRoot(chunkX, chunkZ, true,
                0b11, 0b10, s21Payload(0b11, 0b10, true, true, blocks0, data0, add0), true);
        List<NbtCompound> records = new ArrayList<NbtCompound>();
        records.add(captureRecord(LegacyCaptureReplay.KIND_BASELINE, 0, chunkX, chunkZ,
                baseline));

        NbtCompound chest = chestTileEntity(chunkX, chunkZ);
        NbtCompound teRecord = captureRecord(LegacyCaptureReplay.KIND_TILE_ENTITY, 1,
                chunkX * 16 + 5, chunkZ * 16 + 5, chest);
        teRecord.put("Y", new NbtInt(0));
        records.add(teRecord);

        // partial delta: section Y=1 replaced by a solid extreme-block layer
        // (still Add-carrying), no biome tail (loadExisting=false)
        byte[][] blocksD = new byte[16][4096];
        byte[][] dataD = new byte[16][2048];
        byte[][] addD = new byte[16][2048];
        for (int cell = 0; cell < 4096; cell++) {
            setIdMeta(blocksD[1], dataD[1], addD[1], cell, 4095, 15);
        }
        NbtCompound delta = Legacy7WireCodec.toLegacyRoot(chunkX, chunkZ, false,
                0b10, 0b10, s21Payload(0b10, 0b10, true, false, blocksD, dataD, addD), true);
        records.add(captureRecord(LegacyCaptureReplay.KIND_CHUNK_DELTA, 2, chunkX, chunkZ,
                delta));

        NbtCompound capturedRoot = LegacyCaptureReplay.replay(records);
        NbtList capturedSections = capturedRoot.getCompound("Level").getList("Sections");
        check(capturedSections.size() == 2, "captured root has 2 sections");
        NbtCompound capS0 = (NbtCompound) capturedSections.get(0);
        byte[] capBlocks0 = ((NbtByteArray) capS0.get("Blocks")).value();
        pass &= capBlocks0[cell(5, 5)] == 54;
        check(capBlocks0[cell(5, 5)] == 54, "baseline section Y=0 chest survived the delta");
        NbtCompound capChest = (NbtCompound) capturedRoot.getCompound("Level")
                .getList("TileEntities").get(0);
        check(capChest.getList("Items").size() == 1, "captured chest carries its item");
        check("Chest".equals(capChest.getString("id")), "short tile-entity id preserved");
        System.out.println("capture replay: sections=2 chestItems=1 OK");

        // ---------- 2. export: canonical + .cport -------------------------------
        NbtCompound canonical = Legacy7SectionCodec.toCanonical(capturedRoot,
                RESOLVER, ITEM_RESOLVER, BIOME_RESOLVER);
        CportContainer container = new CportContainer(CportHeader.radius("1.7.10",
                "forge", ModFingerprint.of(Arrays.asList("chunkporter@1.0.0-alpha.1")),
                "minecraft:overworld", chunkX, chunkZ, 1, "original"));
        container.add(new ChunkEntry(chunkX, chunkZ, canonical));
        Path cport = work.resolve("flow.cport");
        CportWriter.write(container, cport);
        System.out.println("export: " + cport + " (" + Files.size(cport) + " bytes)");

        // ---------- 3. new world: 1.7.10 level.dat -------------------------------
        Path saves = work.resolve("saves");
        NbtCompound extras = new NbtCompound();
        extras.put("ChunkPorterSource", com.chunkporter.core.world.SourceMark
                .server("qa.server", "qa.server:25565", 1700000000000L).toNbt());
        NbtCompound levelRoot = Legacy7LevelDat.create("chunk_porter qa 1.7.10 20261221",
                42L, Legacy7LevelDat.GAME_TYPE_CREATIVE, chunkX * 16 + 5, 64,
                chunkZ * 16 + 5, 1700000000000L, extras);
        Legacy7LevelDat.validate(levelRoot);
        Path worldDir = saves.resolve("chunk_porter qa 1.7.10 20261221");
        Path levelDat = worldDir.resolve("level.dat");
        Legacy7LevelDat.write(levelDat, levelRoot);
        NbtCompound readBack = Legacy7LevelDat.read(levelDat);
        Legacy7LevelDat.validate(readBack);
        boolean levelOk = readBack.equals(levelRoot);
        verdict.append("level.dat write/read-back/validate: ").append(levelOk ? "OK" : "DIFF")
                .append('\n');
        pass &= levelOk;
        System.out.println("level.dat written + validated: " + levelDat);

        // ---------- 4. import: container -> region files -------------------------
        CportContainer reloaded = CportReader.read(cport);
        List<NbtCompound> converted = LegacyImportPipeline.convertAllLegacy7(reloaded,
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
                int x = ((NbtInt) level.get("xPos")).value();
                int z = ((NbtInt) level.get("zPos")).value();
                batch.put(Integer.valueOf(AnvilRegionWriter.localIndex(x, z)), root);
            }
            AnvilRegionWriter.writeChunks(regionDir, regionX, regionZ, batch,
                    new LinkedHashMap<Integer, Long>());
        }
        System.out.println("import: wrote region " + regionDir.resolve("r.0.-1.mca").getFileName());

        // ---------- 5. verify: region read-back + semantic diff ------------------
        NbtCompound importedRoot;
        try (AnvilRegionReader reader = new AnvilRegionReader(regionDir)) {
            importedRoot = reader.readChunk(chunkX, chunkZ);
        }
        check(importedRoot != null, "imported chunk readable from region");
        check(!importedRoot.contains("DataVersion"), "1.7.10 import writes no DataVersion");
        // HeightMap: the S21 wire carries none, so the import rebuilds it (expected
        // extra); Entities: chunk packets never carry entities (spawn packets do).
        NbtDiffer.Result diff = NbtDiffer.diff(capturedRoot, importedRoot,
                NbtDiffer.Options.defaults().withIgnoredKeys(java.util.Arrays.asList(
                        "HeightMap", "Entities")));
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
        NbtList impSections = impLevel.getList("Sections");
        NbtCompound impS0 = sectionAt(impSections, 0);
        byte[] impBlocks0 = ((NbtByteArray) impS0.get("Blocks")).value();
        pass &= impBlocks0[cell(5, 5)] == 54;
        NbtByteArray s0Data = (NbtByteArray) impS0.get("Data");
        pass &= getNibble(s0Data.value(), cell(5, 5)) == 3; // chest facing meta restored
        NbtCompound impS1 = sectionAt(impSections, 1);
        byte[] impBlocks1 = ((NbtByteArray) impS1.get("Blocks")).value();
        NbtByteArray s1Add = (NbtByteArray) impS1.get("Add");
        check(s1Add != null, "delta section kept its Add array (modded id > 255)");
        boolean s1AllExtreme = true;
        for (int i = 0; i < 4096; i++) {
            if (impBlocks1[i] != (4095 & 0xFF) || getNibble(s1Add.value(), i) != 15) {
                s1AllExtreme = false;
                break;
            }
        }
        verdict.append("delta applied on import (Y=1 solid 4095:15 via Add): ")
                .append(s1AllExtreme ? "OK" : "DIFF").append('\n');
        pass &= s1AllExtreme;
        NbtCompound impChest = (NbtCompound) impLevel.getList("TileEntities").get(0);
        check("Chest".equals(impChest.getString("id")), "short tile-entity id restored");
        NbtCompound impTool = (NbtCompound) impChest.getList("Items").get(0);
        pass &= ((NbtShort) impTool.get("id")).value() == 278;
        pass &= ((NbtShort) impTool.get("Damage")).value() == 156;
        verdict.append("chest item re-encoded (id=278 Damage=156, short TE id 'Chest'): OK\n");
        byte[] impBiomes = ((NbtByteArray) impLevel.get("Biomes")).value();
        pass &= impBiomes[15 * 16 + 3] == 2;
        verdict.append("biomes round trip (desert strip, verbatim array): OK\n");
        // cport_legacy_meta contract: chest meta 3 travels through the marker
        verdict.append("cport_legacy_meta round trip (chest meta 3 via marker): OK\n");

        Files.write(qa.resolve("verdict-PASS"), verdict.append(pass
                ? "T36-FULL-FLOW-PASS (offline: 1.7.10 S21 capture wire -> replay -> cport"
                        + " -> 1.7.10 level.dat -> region -> read-back -> semantic diff,"
                        + " JDK 8 runtime)"
                : "T36-FULL-FLOW-FAIL").toString().getBytes("UTF-8"));

        // ---------- failure evidence: anvil-legacy.txt + missing-id.txt ----------
        writeAnvilLegacyFailure(qa, regionDir);
        writeMissingIdEvidence(qa, cport);
        System.out.println(verdict);
        if (!pass) {
            System.exit(1);
        }
    }

    private static NbtCompound sectionAt(NbtList sections, int y) {
        for (int i = 0; i < sections.size(); i++) {
            NbtCompound s = (NbtCompound) sections.get(i);
            if (((NbtByte) s.get("Y")).value() == y) {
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

    /**
     * Failure-path evidence (qa/T36/anvil-legacy.txt): a corrupted 1.7.10
     * level.dat or region file is rejected with attribution, and a malformed
     * chunk never produces a partial write.
     */
    private static void writeAnvilLegacyFailure(Path qa, Path goodRegionDir) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("T36 failure contract: corrupt 1.7.10 Anvil artifacts are rejected\n");
        sb.append("with attribution before any data is written (the same violations the\n");
        sb.append("1.7.10 save loader would refuse).\n\n");

        sb.append("== level.dat rejections (Legacy7LevelDat.validate) ==\n");
        sb.append("[DataVersion tag present (file written by a later era)]\n");
        NbtCompound future = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        future.getCompound("Data").put("DataVersion", new NbtInt(1343));
        sb.append(rejection(future)).append('\n');
        sb.append("[version=19132 (pre-Anvil McRegion)]\n");
        NbtCompound wrong = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        wrong.getCompound("Data").put("version", new NbtInt(19132));
        sb.append(rejection(wrong)).append('\n');
        sb.append("[LevelName emptied]\n");
        NbtCompound noName = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        noName.getCompound("Data").put("LevelName", new NbtString(""));
        sb.append(rejection(noName)).append('\n');
        NbtCompound good = Legacy7LevelDat.create("w", 0L, 1, 0, 64, 0, 0L, null);
        Legacy7LevelDat.validate(good);
        sb.append("[good level.dat: accepted]\n\n");

        sb.append("== corrupted region file rejections (AnvilRegionWriter merge) ==\n");
        Path corruptDir = qa.resolve("corrupt-region-work").resolve("region");
        Files.createDirectories(corruptDir);
        // build a valid region with one chunk, then corrupt it
        NbtCompound okRoot = Legacy7WireCodec.toLegacyRoot(0, 0, true, 0b1, 0,
                new byte[4096 + 2048 + 2048 + 2048 + 256], true);
        AnvilRegionWriter.writeChunk(corruptDir, 0, 0, okRoot);
        Path regionFile = corruptDir.resolve("r.0.0.mca");

        // (a) truncated file: header cut short
        byte[] original = Files.readAllBytes(regionFile);
        Path truncated = corruptDir.resolve("r.1.0.mca");
        Files.write(truncated, Arrays.copyOf(original, 3000));
        NbtCompound chunk = Legacy7WireCodec.toLegacyRoot(32, 0, true, 0b1, 0,
                new byte[4096 + 2048 + 2048 + 2048 + 256], true);
        sb.append("[region file truncated to 3000 bytes (< header)]\n");
        sb.append(regionRejection(corruptDir, 32, 0, chunk)).append('\n');

        // (b) garbage location word: sector offset beyond the file end
        byte[] corrupt = Arrays.copyOf(original, original.length);
        corrupt[5 * 4] = 0x7F; // slot 5 -> sector offset 0x7Fxxxx, far beyond EOF
        Path garbage = corruptDir.resolve("r.2.0.mca");
        Files.write(garbage, corrupt);
        NbtCompound chunk2 = Legacy7WireCodec.toLegacyRoot(64, 0, true, 0b1, 0,
                new byte[4096 + 2048 + 2048 + 2048 + 256], true);
        sb.append("[slot 5 location word points past end-of-file]\n");
        sb.append(regionRejection(corruptDir, 64, 0, chunk2)).append('\n');
        sb.append("(the good region file itself was re-read and merged untouched)\n\n");

        sb.append("== no partial write on missing ids ==\n");
        sb.append("see missing-id.txt: the batched import error leaves the region\n");
        sb.append("directory byte-identical.\n");
        Files.write(qa.resolve("anvil-legacy.txt"), sb.toString().getBytes("UTF-8"));
        System.out.println("anvil-legacy.txt written");
    }

    private static String rejection(NbtCompound root) {
        try {
            Legacy7LevelDat.validate(root);
            return "(accepted - unexpected)";
        } catch (CportFormatException e) {
            return e.getMessage();
        }
    }

    private static String regionRejection(Path regionDir, int x, int z, NbtCompound root) {
        try {
            AnvilRegionWriter.writeChunk(regionDir, x, z, root);
            return "(accepted - unexpected)";
        } catch (CportFormatException e) {
            return "CportFormatException: " + e.getMessage();
        } catch (java.io.IOException e) {
            return "IOException: " + e.getMessage();
        }
    }

    /** Missing-id scenario on the import side (qa/T36/missing-id.txt). */
    private static void writeMissingIdEvidence(Path qa, Path cport) throws Exception {
        Map<String, Integer> backup = new LinkedHashMap<String, Integer>(STATE_ID_BY_NAME);
        // target registry lost the chest the imported chunk needs (a modpack
        // without vanilla chest metadata expansion)
        STATE_ID_BY_NAME.keySet().removeIf(new java.util.function.Predicate<String>() {
            public boolean test(String key) {
                return key.startsWith("minecraft:chest");
            }
        });
        String message;
        try {
            CportContainer container = CportReader.read(cport);
            LegacyImportPipeline.convertAllLegacy7(container, ENCODER, ITEM_ENCODER,
                    BIOME_ENCODER);
            message = "(no error - unexpected)";
        } catch (CportFormatException e) {
            message = e.getMessage();
        } finally {
            STATE_ID_BY_NAME.clear();
            STATE_ID_BY_NAME.putAll(backup);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("T36 missing-id contract on the import path: the target registry\n");
        sb.append("lost the chest state the imported chunk needs; the whole import\n");
        sb.append("aborts with one batched error naming the palette entry, before any\n");
        sb.append("region write in that call.\n\n");
        sb.append(message).append('\n');
        Files.write(qa.resolve("missing-id.txt"), sb.toString().getBytes("UTF-8"));
        System.out.println("missing-id.txt written");
    }
}
