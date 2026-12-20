import com.chunkporter.core.anvil.LegacySectionCodec;
import com.chunkporter.core.anvil.PalettedContainerCodec;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * QA tool for T28 (qa/T28, not shipped). Builds and verifies the synthetic 1.14.4 /
 * 1.16.5 / 1.17.1 golden fixtures used by {@code LegacySectionCodecTest}.
 *
 * <p>Usage: {@code java LegacyFixtureTool generate <resourceDir>} writes the three
 * uncompressed {@code .nbt} fixtures; {@code verify <resourceDir> <qaDir>} reloads
 * them, converts them with {@link LegacySectionCodec} and writes the
 * {@code roundtrip-<version>.txt} / {@code direct-palette.txt} evidence files.</p>
 *
 * <p>Provenance: these fixtures are <b>synthetic</b> — no real 1.14/1.16/1.17 world is
 * available on this machine — but every field, palette layout, biome layout and
 * long-array packing matches the documented era format (see
 * {@code docs/era-1.14-1.17.md}).</p>
 */
public final class LegacyFixtureTool {

    private static final String[] BIOMES = {
            "minecraft:plains", "minecraft:desert", "minecraft:forest",
    };
    private static final int[] SECTIONS_Y = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
    private static final int MARKER = 1234567;

    private LegacyFixtureTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "generate".equals(args[0])) {
            generate(args[1]);
        } else if (args.length == 3 && "verify".equals(args[0])) {
            verify(args[1], args[2], false);
        } else if (args.length == 4 && "verify".equals(args[0])) {
            verify(args[1], args[2], "java8".equals(args[3]));
        } else {
            System.err.println("usage: generate <resourceDir> | verify <resourceDir> <qaDir> [java8]");
            System.exit(2);
        }
    }

    // ------------------------------------------------------------------ generation

    static void generate(String resourceDir) throws IOException, CportFormatException {
        Path dir = Paths.get(resourceDir);
        Files.createDirectories(dir);
        write(dir.resolve("legacy-1.14.4.nbt"), fixture(1976, "1.14.4", true));
        write(dir.resolve("legacy-1.16.5.nbt"), fixture(2586, "1.16.5", true));
        write(dir.resolve("legacy-1.17.1.nbt"), fixture(2730, "1.17.1", false));
        System.out.println("generated " + dir.toAbsolutePath());
    }

    private static void write(Path file, NbtCompound root) throws IOException, CportFormatException {
        OutputStream out = new BufferedOutputStream(new FileOutputStream(file.toFile()));
        try {
            NbtWriter.writeRoot(out, "", root);
        } finally {
            out.close();
        }
    }

    /**
     * Builds a full 16-section legacy chunk.
     *
     * @param version data version
     * @param label human label
     * @param embedEntities true for 1.14/1.16 (entities live in the chunk NBT)
     */
    static NbtCompound fixture(int version, String label, boolean embedEntities)
            throws CportFormatException {
        NbtCompound root = new NbtCompound();
        root.put("DataVersion", new NbtInt(version));
        NbtCompound level = new NbtCompound();
        level.put("xPos", new NbtInt(3));
        level.put("zPos", new NbtInt(-2));
        level.put("LastUpdate", new NbtLong(123456789L));
        level.put("InhabitedTime", new NbtLong(987654321L));
        level.put("Status", new NbtString("full"));
        level.put("isLightOn", new NbtByte((byte) 1));
        level.put("CustomMod", new NbtCompound().put("answer", new NbtInt(42)));

        NbtList sections = new NbtList();
        for (int y : SECTIONS_Y) {
            sections.add(section(y, version, label));
        }
        level.put("Sections", sections);

        level.put("Biomes", new NbtIntArray(biomes(version, label)));
        level.put("Heightmaps", heightmaps(version));

        NbtList tileEntities = new NbtList();
        tileEntities.add(new NbtCompound().put("id", new NbtString("minecraft:sign"))
                .put("x", new NbtInt(1)).put("y", new NbtInt(2)).put("z", new NbtInt(3))
                .put("Text1", new NbtString("{\"text\":\"hi\"}")));
        level.put("TileEntities", tileEntities);

        if (embedEntities) {
            NbtList entities = new NbtList();
            NbtList pos = new NbtList();
            pos.add(new NbtDouble(0.5D)).add(new NbtDouble(64.0D)).add(new NbtDouble(0.5D));
            entities.add(new NbtCompound().put("id", new NbtString("minecraft:zombie"))
                    .put("Pos", pos));
            level.put("Entities", entities);
        }

        NbtList tileTicks = new NbtList();
        tileTicks.add(tick("minecraft:water"));
        level.put("TileTicks", tileTicks);
        NbtList liquidTicks = new NbtList();
        liquidTicks.add(tick("minecraft:lava"));
        level.put("LiquidTicks", liquidTicks);
        level.put("ToBeTicked", positionLists());

        NbtCompound structures = new NbtCompound();
        structures.put("Starts", new NbtCompound().put("minecraft:village",
                new NbtCompound().put("ChunkX", new NbtInt(0)).put("ChunkZ", new NbtInt(0))
                        .put("id", new NbtString("minecraft:village"))
                        .put("Children", new NbtList())));
        structures.put("References", new NbtCompound());
        level.put("Structures", structures);

        root.put("Level", level);
        return root;
    }

    private static NbtCompound section(int y, int version, String label)
            throws CportFormatException {
        NbtCompound out = new NbtCompound();
        out.put("Y", new NbtByte((byte) y));
        if (y == 0) {
            NbtList palette = new NbtList();
            palette.add(new NbtCompound().put("Name", new NbtString("minecraft:air")));
            out.put("Palette", palette);
            out.put("BlockStates", new NbtLongArray(new long[256]));
        } else if (y == 1) {
            NbtList palette = new NbtList();
            palette.add(new NbtCompound().put("Name", new NbtString("minecraft:stone")));
            palette.add(new NbtCompound().put("Name", new NbtString("minecraft:dirt")));
            palette.add(new NbtCompound().put("Name", new NbtString("minecraft:oak_log"))
                    .put("Properties", new NbtCompound().put("axis", new NbtString("x"))));
            out.put("Palette", palette);
            out.put("BlockStates", new NbtLongArray(pack(3, version, label)));
            out.put("ModExtra", new NbtCompound().put("flag", new NbtByte((byte) 7)));
        } else if (y == 2) {
            out.put("Palette", simplePalette(17));
            out.put("BlockStates", new NbtLongArray(pack(17, version, label)));
        } else if (y == 3) {
            out.put("Palette", simplePalette(300));
            out.put("BlockStates", new NbtLongArray(pack(300, version, label)));
        }
        if (y <= 2) {
            out.put("BlockLight", new NbtByteArray(fill(2048, (byte) y)));
            out.put("SkyLight", new NbtByteArray(fill(2048, (byte) (y + 1))));
        }
        return out;
    }

    private static NbtList simplePalette(int size) {
        NbtList palette = new NbtList();
        for (int i = 0; i < size; i++) {
            palette.add(new NbtCompound().put("Name", new NbtString("t28:block_" + i)));
        }
        return palette;
    }

    private static long[] pack(int paletteSize, int version, String label)
            throws CportFormatException {
        int[] indices = new int[4096];
        for (int cell = 0; cell < indices.length; cell++) {
            indices[cell] = cell % paletteSize;
        }
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        return LegacySectionCodec.usesStraddlingPacking(version)
                ? packStraddling(indices, bits) : PalettedContainerCodec.pack(indices, bits, 4096);
    }

    static long[] packStraddling(int[] indices, int bits) {
        int longs = (indices.length * bits + 63) / 64;
        long[] out = new long[longs];
        for (int cell = 0; cell < indices.length; cell++) {
            long bit = (long) cell * bits;
            int longIndex = (int) (bit >>> 6);
            int offset = (int) (bit & 63L);
            out[longIndex] |= ((long) indices[cell]) << offset;
            if (offset + bits > 64) {
                out[longIndex + 1] |= ((long) indices[cell]) >>> (64 - offset);
            }
        }
        return out;
    }

    private static int[] biomes(int version, String label) {
        if (version == 1976) {
            int[] out = new int[256];
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    out[z * 16 + x] = ((x >> 3) + (z >> 3)) % 3;
                }
            }
            return out;
        }
        int[] out = new int[1024];
        for (int y = 0; y < 16; y++) {
            for (int cell = 0; cell < 64; cell++) {
                out[y * 64 + cell] = (y * 7 + cell) % 3;
            }
        }
        return out;
    }

    private static NbtCompound heightmaps(int version) {
        int[] motion = new int[256];
        int[] surface = new int[256];
        for (int i = 0; i < 256; i++) {
            motion[i] = i;
            surface[i] = 255 - i;
        }
        NbtCompound out = new NbtCompound();
        out.put("MOTION_BLOCKING", new NbtLongArray(
                packHeightmap(motion, LegacySectionCodec.usesStraddlingPacking(version))));
        out.put("WORLD_SURFACE", new NbtLongArray(
                packHeightmap(surface, LegacySectionCodec.usesStraddlingPacking(version))));
        return out;
    }

    static long[] packHeightmap(int[] values, boolean straddling) {
        int bits = 9;
        if (straddling) {
            return packStraddling(values, bits);
        }
        int perLong = 64 / bits;
        long[] out = new long[(values.length + perLong - 1) / perLong];
        for (int i = 0; i < values.length; i++) {
            out[i / perLong] |= ((long) values[i]) << ((i % perLong) * bits);
        }
        return out;
    }

    private static NbtCompound tick(String id) {
        return new NbtCompound().put("i", new NbtString(id)).put("x", new NbtInt(1))
                .put("y", new NbtInt(2)).put("z", new NbtInt(3)).put("t", new NbtInt(5))
                .put("p", new NbtInt(0));
    }

    private static NbtList positionLists() {
        NbtList out = new NbtList();
        for (int i = 0; i < 16; i++) {
            NbtList inner = new NbtList();
            inner.add(new NbtShort((short) i));
            out.add(inner);
        }
        return out;
    }

    private static byte[] fill(int length, byte value) {
        byte[] out = new byte[length];
        Arrays.fill(out, value);
        return out;
    }

    // ------------------------------------------------------------------ verification

    static void verify(String resourceDir, String qaDir, boolean java8) throws Exception {
        Path dir = Paths.get(resourceDir);
        Path evidence = Paths.get(qaDir);
        Files.createDirectories(evidence);
        StringBuilder boundary = new StringBuilder();
        boundary.append("# T28 direct-palette / bit-width boundary evidence\n");
        checkBoundaries(boundary);
        writeEvidence(evidence.resolve("direct-palette.txt"), boundary.toString());

        String[][] versions = {
                {"1.14.4", "legacy-1.14.4.nbt"},
                {"1.16.5", "legacy-1.16.5.nbt"},
                {"1.17.1", "legacy-1.17.1.nbt"},
        };
        for (String[] entry : versions) {
            StringBuilder report = new StringBuilder();
            report.append("# T28 round-trip ").append(entry[0]).append('\n');
            report.append("runtime=").append(java8 ? "JDK 8" : "JDK 17").append('\n');
            NbtCompound root = load(dir.resolve(entry[1]));
            int version = ((NbtInt) root.get("DataVersion")).value();
            report.append("DataVersion=").append(version).append('\n');
            report.append("straddlingPacking=")
                    .append(LegacySectionCodec.usesStraddlingPacking(version)).append('\n');
            report.append("biomesInput=")
                    .append(((NbtIntArray) root.getCompound("Level").get("Biomes")).length())
                    .append('\n');
            NbtCompound canonical = LegacySectionCodec.toCanonical(root, BIOMES);
            verifyCanonical(root, canonical, version, report);
            report.append("PASS legacy ").append(entry[0]).append('\n');
            writeEvidence(evidence.resolve("roundtrip-" + entry[0] + ".txt"), report.toString());
            System.out.println(report);
        }
    }

    private static void verifyCanonical(NbtCompound root, NbtCompound canonical, int version,
            StringBuilder report) throws Exception {
        NbtCompound level = root.getCompound("Level");
        NbtList sections = canonical.getList("sections");
        check(sections != null && sections.size() == 16, "canonical has 16 sections");
        for (int y = 0; y < 16; y++) {
            NbtCompound section = (NbtCompound) sections.get(y);
            check(((NbtByte) section.get("Y")).value() == y, "section Y order");
        }
        check(canonical.get("DataVersion").equals(root.get("DataVersion")),
                "DataVersion retained");
        check("minecraft:full".equals(canonical.getString("Status")), "Status canonical");
        check(!canonical.contains("Level"), "Level flattened away");
        check(!canonical.contains("isLightOn"), "isLightOn stripped");
        NbtDiffer.Result heightmap = NbtDiffer.diff(level.getCompound("Heightmaps"),
                canonical.getCompound("Heightmaps"));
        check(heightmap.equal(), "Heightmaps passed through: " + heightmap);
        check(canonical.getList("block_entities").size() == 1, "block_entities lifted");
        check(canonical.getList("Entities").isEmpty() == (version == 2730),
                "Entities lifted for 1.14/1.16, empty for 1.17");
        check(canonical.getCompound("structures") != null
                && canonical.getCompound("structures").getCompound("starts") != null,
                "structures.starts mapped");
        check(canonical.getList("block_ticks").size() == 1, "TileTicks -> block_ticks");
        check(canonical.getList("fluid_ticks").size() == 1, "LiquidTicks -> fluid_ticks");
        check(canonical.getList("ToBeTicked") != null, "ToBeTicked retained");
        check(canonical.getCompound("CustomMod") != null, "mod field retained");
        check(((NbtLong) canonical.get("InhabitedTime")).value() == 987654321L,
                "InhabitedTime retained");

        checkSection(sections, 0, 1, null, "air-only section");
        checkSection(sections, 1, 3, 256, "3-entry palette");
        checkSection(sections, 2, 17, 342, "17-entry palette");
        checkSection(sections, 3, 300, 586, "300-entry palette");
        for (int y = 4; y < 16; y++) {
            checkSection(sections, y, 1, null, "empty section Y=" + y);
        }
        check(!((NbtCompound) sections.get(1)).contains("BlockLight"), "BlockLight stripped");
        check(!((NbtCompound) sections.get(1)).contains("SkyLight"), "SkyLight stripped");

        boolean perColumn = ((NbtIntArray) level.get("Biomes")).length() == 256;
        for (int y = 0; y < 16; y++) {
            NbtCompound section = (NbtCompound) sections.get(y);
            NbtCompound biome = section.getCompound("biomes");
            for (int cell = 0; cell < 64; cell++) {
                String actual = biomeName(biome, cell);
                String expected = BIOMES[perColumn
                        ? columnBiomeId(cell) : cellBiomeId(y, cell)];
                check(actual.equals(expected), "biome cell " + y + "/" + cell + " = " + actual);
            }
        }
        report.append("sections=16 blockLong[1]=")
                .append(((NbtLongArray) ((NbtCompound) sections.get(1))
                        .getCompound("block_states").get("data")).length())
                .append(" blockLong[3]=")
                .append(((NbtLongArray) ((NbtCompound) sections.get(3))
                        .getCompound("block_states").get("data")).length())
                .append('\n');

        NbtCompound binary = binaryRoundtrip(canonical);
        NbtDiffer.Result diff = NbtDiffer.diff(canonical, binary);
        check(diff.equal(), "canonical binary NBT round-trip");
    }

    private static void checkSection(NbtList sections, int y, int paletteSize, Integer dataLength,
            String what) throws Exception {
        NbtCompound section = (NbtCompound) sections.get(y);
        NbtCompound blocks = section.getCompound("block_states");
        int size = blocks.getList("palette").size();
        check(size == paletteSize, what + ": palette size " + size + " == " + paletteSize);
        if (dataLength == null) {
            check(!blocks.contains("data"), what + ": no data for single-entry palette");
        } else {
            long[] data = ((NbtLongArray) blocks.get("data")).value();
            check(data.length == dataLength, what + ": data length " + data.length + " == "
                     + dataLength);
            int[] cells = unpack(blocks, 4096);
            for (int cell = 0; cell < 4096; cell++) {
                check(cells[cell] == cell % paletteSize, what + ": cell " + cell);
            }
        }
    }

    private static void checkBoundaries(StringBuilder report) throws Exception {
        int[] sizes = {1, 2, 3, 4, 16, 17, 256, 257, 300, 4096};
        for (int size : sizes) {
            for (int version : new int[] {1976, 2730}) {
                int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(size - 1));
                int[] indices = new int[4096];
                for (int cell = 0; cell < indices.length; cell++) {
                    indices[cell] = cell % size;
                }
                NbtCompound section = new NbtCompound();
                section.put("Y", new NbtByte((byte) 1));
                section.put("Palette", simplePalette(size));
                section.put("BlockStates", new NbtLongArray(
                        LegacySectionCodec.usesStraddlingPacking(version)
                                ? packStraddling(indices, bits)
                                : PalettedContainerCodec.pack(indices, bits, 4096)));
                NbtCompound canonical = LegacySectionCodec.toCanonicalSection(section, 0, version);
                NbtCompound blocks = canonical.getCompound("block_states");
                long[] source = ((NbtLongArray) section.get("BlockStates")).value();
                if (size == 1) {
                    check(!blocks.contains("data"), "single entry omits data");
                    report.append(String.format("palette=1 version=%d bits=4 sourceLongs=%d "
                            + "canonicalLongs=0 (data omitted) unpackOK=PASS%n", version,
                            source.length));
                    continue;
                }
                long[] data = ((NbtLongArray) blocks.get("data")).value();
                int[] cells = unpack(blocks, 4096);
                boolean ok = true;
                for (int cell = 0; cell < 4096; cell++) {
                    if (cells[cell] != cell % size) {
                        ok = false;
                        break;
                    }
                }
                check(ok, "size " + size + " v" + version + " re-pack");
                report.append(String.format("palette=%d version=%d bits=%d sourceLongs=%d "
                                + "canonicalLongs=%d unpackOK=%s%n", size, version, bits,
                        source.length, data.length, ok ? "PASS" : "FAIL"));
            }
        }
        // Out-of-range palette index and wrong array length must fail with no output.
        NbtCompound section = new NbtCompound();
        section.put("Y", new NbtByte((byte) 1));
        section.put("Palette", simplePalette(17));
        int[] bad = new int[4096];
        Arrays.fill(bad, 0);
        bad[0] = 17;
        long[] packed = PalettedContainerCodec.pack(bad, 5, 4096);
        section.put("BlockStates", new NbtLongArray(packed));
        try {
            LegacySectionCodec.toCanonicalSection(section, 0, 2730);
            check(false, "out-of-range palette index must throw");
        } catch (CportFormatException expected) {
            check(expected.getMessage().contains("out of range"), "out-of-range message");
            report.append("out-of-range index -> ").append(expected.getMessage()).append('\n');
        }
        section.put("BlockStates", new NbtLongArray(new long[341]));
        try {
            LegacySectionCodec.toCanonicalSection(section, 0, 2730);
            check(false, "wrong array length must throw");
        } catch (CportFormatException expected) {
            check(expected.getMessage().contains("expected 342"), "wrong-length message");
            report.append("wrong long length -> ").append(expected.getMessage()).append('\n');
        }
        report.append("PASS direct-palette boundary\n");
    }

    static int columnBiomeId(int cell) {
        int x = (cell & 3) * 4 + 2;
        int z = ((cell >> 2) & 3) * 4 + 2;
        return ((x >> 3) + (z >> 3)) % 3;
    }

    static int cellBiomeId(int sectionY, int cell) {
        return (sectionY * 7 + cell) % 3;
    }

    static String biomeName(NbtCompound biome, int cell) {
        NbtList palette = biome.getList("palette");
        if (palette.size() == 1) {
            return ((NbtString) palette.get(0)).value();
        }
        long[] data = ((NbtLongArray) biome.get("data")).value();
        int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        int perLong = 64 / bits;
        int index = (int) ((data[cell / perLong] >>> ((cell % perLong) * bits))
                & ((1L << bits) - 1L));
        return ((NbtString) palette.get(index)).value();
    }

    static int[] unpack(NbtCompound container, int cells) {
        NbtList palette = container.getList("palette");
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        long[] data = ((NbtLongArray) container.get("data")).value();
        int perLong = 64 / bits;
        int[] out = new int[cells];
        for (int i = 0; i < cells; i++) {
            out[i] = (int) ((data[i / perLong] >>> ((i % perLong) * bits))
                    & ((1L << bits) - 1L));
        }
        return out;
    }

    static NbtCompound binaryRoundtrip(NbtCompound input) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        NbtWriter.writeRoot(out, "", input);
        return NbtReader.readRoot(new java.io.ByteArrayInputStream(out.toByteArray())).compound();
    }

    static NbtCompound load(Path file) throws Exception {
        java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(
                file.toFile()));
        try {
            return NbtReader.readRoot(in).compound();
        } finally {
            in.close();
        }
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            throw new AssertionError("FAIL: " + what);
        }
    }

    private static void writeEvidence(Path file, String content) throws IOException {
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }
}
