package com.chunkporter.tools;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import com.chunkporter.core.anvil.AnvilRegionReader;
import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDiffer;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Semantic NBT comparator for QA round trips.
 *
 * <pre>
 * java -cp tools/build/classes/java/main;core/build/classes/java/main \
 *      com.chunkporter.tools.NbtDiff &lt;left&gt; &lt;right&gt; [options]
 * </pre>
 *
 * <p>Inputs may be two {@code .cport} containers, two Anvil region files (or
 * region directories), or two plain NBT files. Chunk-bearing inputs are compared
 * by chunk coordinate; a missing chunk is a difference like any other. Compound
 * member order never matters, types must match exactly, and the default whitelist
 * ignores recomputed lighting and update timestamps. Output is a per-path report
 * ending in {@code PASS} or {@code FAIL}; the exit code mirrors the verdict (0
 * pass, 1 difference, 2 usage/I/O).</p>
 *
 * <p>Options: {@code --ignore-key a,b} adds ignored member names,
 * {@code --unordered A,B} makes the named list members order-insensitive,
 * {@code --max N} caps the report, {@code --header} also compares cport headers,
 * {@code --report &lt;file&gt;} writes the report to a file, and {@code --quiet}
 * suppresses the echoed report on stdout.</p>
 */
public final class NbtDiff {

    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    private NbtDiff() {
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            usage();
            System.exit(2);
            return;
        }
        Path leftPath = Paths.get(args[0]);
        Path rightPath = Paths.get(args[1]);
        Set<String> ignored = new LinkedHashSet<String>();
        Set<String> unordered = new LinkedHashSet<String>();
        int max = 200;
        boolean header = false;
        boolean quiet = false;
        boolean onlyLeft = false;
        Path report = null;

        for (int i = 2; i < args.length; i++) {
            String arg = args[i];
            if ("--ignore-key".equals(arg) && i + 1 < args.length) {
                addCsv(ignored, args[++i]);
            } else if ("--unordered".equals(arg) && i + 1 < args.length) {
                addCsv(unordered, args[++i]);
            } else if ("--max".equals(arg) && i + 1 < args.length) {
                max = Integer.parseInt(args[++i]);
            } else if ("--report".equals(arg) && i + 1 < args.length) {
                report = Paths.get(args[++i]);
            } else if ("--header".equals(arg)) {
                header = true;
            } else if ("--only-left".equals(arg)) {
                onlyLeft = true;
            } else if ("--quiet".equals(arg)) {
                quiet = true;
            } else {
                System.err.println("unknown or incomplete option: " + arg);
                usage();
                System.exit(2);
                return;
            }
        }

        try {
            Input left = Input.read(leftPath);
            Input right = Input.read(rightPath);
            StringBuilder out = new StringBuilder();
            int exit = compare(leftPath, rightPath, left, right, ignored, unordered, max,
                    header, onlyLeft, out);
            String text = out.toString();
            if (!quiet) {
                System.out.print(text);
            }
            if (report != null) {
                if (report.getParent() != null) {
                    Files.createDirectories(report.getParent());
                }
                Files.write(report, text.getBytes(StandardCharsets.UTF_8));
            }
            System.exit(exit);
        } catch (CportFormatException e) {
            System.err.println("invalid input: " + e.getMessage());
            System.exit(2);
        } catch (IOException e) {
            System.err.println("I/O failure: " + e.getMessage());
            System.exit(2);
        } catch (RuntimeException e) {
            System.err.println("comparison failed: " + e.getMessage());
            System.exit(2);
        }
    }

    private static int compare(Path leftPath, Path rightPath, Input left, Input right,
                               Set<String> ignored, Set<String> unordered, int max,
                               boolean header, boolean onlyLeft, StringBuilder out) throws IOException {
        out.append("nbtdiff\n");
        out.append("  left  : ").append(leftPath.toAbsolutePath()).append('\n');
        out.append("  right : ").append(rightPath.toAbsolutePath()).append('\n');
        out.append("  kind  : ").append(left.kind).append(" vs ").append(right.kind)
                .append('\n');

        NbtDiffer.Options options = NbtDiffer.Options.defaults()
                .withIgnoredKeys(ignored)
                .withUnorderedLists(unordered)
                .withMaxDifferences(max);
        NbtDiffer.Collector collector = new NbtDiffer.Collector(options);

        if (left.chunks != null && right.chunks != null) {
            compareChunks(left, right, header, onlyLeft, collector, out);
        } else if (left.root != null && right.root != null) {
            out.append("  root  : ").append(left.rootName).append(" vs ")
                    .append(right.rootName).append('\n');
            collector.compare("", left.root, right.root);
        } else {
            System.err.println("cannot compare " + left.kind + " with " + right.kind);
            return 2;
        }

        NbtDiffer.Result result = collector.result();
        if (result.equal()) {
            out.append("PASS: no semantic difference");
            if (result.truncated()) {
                out.append(" (report capped)");
            }
            out.append('\n');
            return 0;
        }
        for (NbtDiffer.Difference difference : result.differences()) {
            out.append("DIFF ").append(difference.describe()).append('\n');
        }
        out.append("FAIL: ").append(result.size()).append(" semantic difference(s)");
        if (result.truncated()) {
            out.append(" (report capped at ").append(max).append(')');
        }
        out.append('\n');
        return 1;
    }

    private static void compareChunks(Input left, Input right, boolean header, boolean onlyLeft,
                                      NbtDiffer.Collector collector, StringBuilder out) {
        out.append("  chunks: ").append(left.chunks.size()).append(" vs ")
                .append(right.chunks.size()).append(onlyLeft ? " (only left keys)" : "").append('\n');
        if (header && left.header != null && right.header != null) {
            out.append("  header: compared\n");
            collector.compare("header", headerNbt(left.header), headerNbt(right.header));
        } else if (left.header != null || right.header != null) {
            out.append("  header: not compared\n");
        }

        TreeMap<Long, NbtCompound> all = new TreeMap<Long, NbtCompound>();
        all.putAll(left.chunks);
        if (!onlyLeft) {
            for (Long key : right.chunks.keySet()) {
                all.put(key, right.chunks.get(key));
            }
        }
        for (Map.Entry<Long, NbtCompound> entry : all.entrySet()) {
            long key = entry.getKey();
            int x = (int) (key >> 32);
            int z = (int) key;
            collector.compare("chunk[" + x + "," + z + "]",
                    left.chunks.get(key), right.chunks.get(key));
        }
    }

    static NbtCompound headerNbt(CportHeader header) {
        NbtCompound nbt = new NbtCompound();
        nbt.put("FormatVersion", new NbtInt(header.formatVersion()));
        nbt.put("SourceMC", new NbtString(header.sourceMC()));
        nbt.put("SourceLoader", new NbtString(header.sourceLoader()));
        nbt.put("ModFingerprint", new NbtString(header.modFingerprint()));
        nbt.put("Dim", new NbtString(header.dim()));
        nbt.put("RangeMode", new NbtString(header.rangeMode()));
        nbt.put("CoordMode", new NbtString(header.coordMode()));
        if (CportHeader.RANGE_MODE_RADIUS.equals(header.rangeMode())) {
            nbt.put("CenterX", new NbtInt(header.centerX()));
            nbt.put("CenterZ", new NbtInt(header.centerZ()));
            nbt.put("Radius", new NbtInt(header.radius()));
        } else {
            nbt.put("X1", new NbtInt(header.x1()));
            nbt.put("Z1", new NbtInt(header.z1()));
            nbt.put("X2", new NbtInt(header.x2()));
            nbt.put("Z2", new NbtInt(header.z2()));
        }
        return nbt;
    }

    private static void addCsv(Set<String> target, String csv) {
        for (String part : csv.split(",")) {
            String value = part.trim();
            if (!value.isEmpty()) {
                target.add(value);
            }
        }
    }

    private static void usage() {
        System.err.println("usage: NbtDiff <left> <right> [--ignore-key a,b]"
                + " [--unordered A,B] [--max N] [--header] [--only-left] [--report file] [--quiet]");
        System.err.println("  inputs: .cport container, .mca region file/directory,"
                + " or .nbt/.nbt.gz file");
    }

    /** One parsed input: either a chunk map (cport/region) or a single NBT root. */
    private static final class Input {

        final String kind;
        final CportHeader header;
        final TreeMap<Long, NbtCompound> chunks;
        final NbtCompound root;
        final String rootName;

        private Input(String kind, CportHeader header, TreeMap<Long, NbtCompound> chunks,
                      NbtCompound root, String rootName) {
            this.kind = kind;
            this.header = header;
            this.chunks = chunks;
            this.root = root;
            this.rootName = rootName;
        }

        static Input read(Path path) throws IOException, CportFormatException {
            String name = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
            if (name.endsWith(".cport")) {
                CportContainer container = CportReader.read(path);
                TreeMap<Long, NbtCompound> chunks = new TreeMap<Long, NbtCompound>();
                for (ChunkEntry entry : container.chunks()) {
                    chunks.put(key(entry.x(), entry.z()), entry.data());
                }
                return new Input("cport", container.header(), chunks, null, null);
            }
            if (name.endsWith(".mca")) {
                return new Input("region", null, readRegion(path), null, null);
            }
            if (Files.isDirectory(path)) {
                return new Input("region-dir", null, readRegions(path), null, null);
            }
            if (name.endsWith(".nbt") || name.endsWith(".nbt.gz")) {
                NbtReader.Root root = readNbt(path);
                return new Input("nbt", null, null, root.compound(), root.name());
            }
            throw new IllegalArgumentException("unsupported input: " + path
                    + " (expected .cport, .mca, a region directory, or .nbt[.gz])");
        }

        private static TreeMap<Long, NbtCompound> readRegions(Path directory)
                throws IOException, CportFormatException {
            TreeMap<Long, NbtCompound> chunks = new TreeMap<Long, NbtCompound>();
            List<Path> files = new ArrayList<Path>();
            try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
                for (Path candidate : stream) {
                    String file = candidate.getFileName().toString();
                    if (REGION_NAME.matcher(file).matches()) {
                        files.add(candidate);
                    }
                }
            }
            java.util.Collections.sort(files);
            for (Path file : files) {
                chunks.putAll(readRegion(file));
            }
            return chunks;
        }

        private static TreeMap<Long, NbtCompound> readRegion(Path file)
                throws IOException, CportFormatException {
            Matcher matcher = REGION_NAME.matcher(file.getFileName().toString());
            if (!matcher.matches()) {
                throw new IllegalArgumentException("region file name must be r.<x>.<z>.mca: "
                        + file);
            }
            int regionX = Integer.parseInt(matcher.group(1));
            int regionZ = Integer.parseInt(matcher.group(2));
            TreeMap<Long, NbtCompound> chunks = new TreeMap<Long, NbtCompound>();
            try (AnvilRegionReader reader = new AnvilRegionReader(file.getParent())) {
                for (int localX = 0; localX < AnvilRegionReader.REGION_CHUNKS; localX++) {
                    for (int localZ = 0; localZ < AnvilRegionReader.REGION_CHUNKS; localZ++) {
                        int chunkX = regionX * AnvilRegionReader.REGION_CHUNKS + localX;
                        int chunkZ = regionZ * AnvilRegionReader.REGION_CHUNKS + localZ;
                        NbtCompound chunk = reader.readChunk(chunkX, chunkZ);
                        if (chunk != null) {
                            chunks.put(key(chunkX, chunkZ), chunk);
                        }
                    }
                }
            }
            return chunks;
        }

        private static NbtReader.Root readNbt(Path file) throws IOException, CportFormatException {
            if (file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".gz")) {
                try (InputStream raw = Files.newInputStream(file);
                     GZIPInputStream gzip = new GZIPInputStream(raw)) {
                    return NbtReader.readRoot(gzip);
                }
            }
            try (InputStream raw = Files.newInputStream(file)) {
                return NbtReader.readRoot(raw);
            }
        }

        private static long key(int x, int z) {
            return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        }
    }
}
