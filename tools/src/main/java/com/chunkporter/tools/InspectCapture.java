package com.chunkporter.tools;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Command-line inspector for the debug capture documents produced by the Forge
 * client's {@code DebugDumpSink}.
 *
 * <pre>
 * java -cp tools/build/classes/java/main;core/build/libs/core-&lt;version&gt;.jar \
 *      com.chunkporter.tools.InspectCapture &lt;x&gt;_&lt;z&gt;.nbt.gz
 * </pre>
 *
 * <p>Prints the chunk coordinates, the raw section byte length, the block-entity
 * count, the registry-snapshot sizes/hash and the delta log summary (count per
 * delta kind, in arrival order). The dump carries the snapshot hash rather than the
 * full registry mapping, so this tool is an evidence reader, not a chunk decoder.</p>
 */
public final class InspectCapture {

    private InspectCapture() {
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: InspectCapture <capture .nbt.gz>");
            System.exit(2);
            return;
        }
        Path file = Paths.get(args[0]);
        if (!Files.isRegularFile(file)) {
            System.err.println("not a file: " + file.toAbsolutePath());
            System.exit(2);
            return;
        }
        try {
            NbtReader.Root root = read(file);
            print(file, root);
        } catch (CportFormatException e) {
            System.err.println("invalid capture document: " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("I/O failure reading " + file.toAbsolutePath() + ": " + e.getMessage());
            System.exit(1);
        }
    }

    private static NbtReader.Root read(Path file) throws IOException, CportFormatException {
        try (InputStream raw = Files.newInputStream(file);
             GZIPInputStream gzip = new GZIPInputStream(raw)) {
            return NbtReader.readRoot(gzip);
        }
    }

    private static void print(Path file, NbtReader.Root root) {
        NbtCompound document = root.compound();
        System.out.println("file            : " + file.toAbsolutePath());
        System.out.println("root            : " + root.name());
        System.out.println("formatVersion   : " + intOr(document, "FormatVersion", -1));
        System.out.println("dumpKind        : " + stringOr(document, "DumpKind", "<missing>"));
        System.out.println("source          : " + stringOr(document, "Source", "<missing>"));
        System.out.println("dimension       : " + stringOr(document, "Dimension", "<missing>"));
        System.out.println("capturedAt      : " + longOr(document, "CapturedAt", 0L));

        NbtCompound baseline = document.getCompound("Baseline");
        if (baseline == null) {
            System.out.println("baseline        : <missing>");
            return;
        }
        System.out.println("chunkX          : " + intOr(baseline, "X", 0));
        System.out.println("chunkZ          : " + intOr(baseline, "Z", 0));
        System.out.println("generation      : " + longOr(baseline, "Generation", 0L));
        System.out.println("receivedAt      : " + longOr(baseline, "ReceivedAt", 0L));
        System.out.println("rawSectionBytes : " + byteLength(baseline, "RawSections"));

        NbtCompound heightmaps = baseline.getCompound("Heightmaps");
        System.out.println("heightmaps      : " + (heightmaps == null ? "<missing>" : heightmaps.keys()));

        NbtList blockEntities = baseline.getList("BlockEntities");
        System.out.println("blockEntityCount: " + (blockEntities == null ? 0 : blockEntities.size()));

        System.out.println("snapshotHash    : " + stringOr(baseline, "SnapshotHash", "<missing>"));
        System.out.println("snapshotStates  : " + intOr(baseline, "SnapshotBlockStates", -1));
        System.out.println("snapshotBiomes  : " + intOr(baseline, "SnapshotBiomes", -1));

        NbtList deltas = document.getList("Deltas");
        int deltaCount = deltas == null ? 0 : deltas.size();
        System.out.println("deltaCount      : " + deltaCount);
        Map<String, Integer> perKind = new TreeMap<String, Integer>();
        if (deltas != null) {
            for (NbtTag tag : deltas) {
                if (!(tag instanceof NbtCompound)) {
                    continue;
                }
                String kind = stringOr((NbtCompound) tag, "Kind", "<missing>");
                Integer previous = perKind.get(kind);
                perKind.put(kind, previous == null ? 1 : previous + 1);
            }
        }
        for (Map.Entry<String, Integer> entry : perKind.entrySet()) {
            System.out.println("delta." + entry.getKey() + " : " + entry.getValue());
        }
        if (deltas != null) {
            StringBuilder sequences = new StringBuilder();
            for (NbtTag tag : deltas) {
                if (tag instanceof NbtCompound) {
                    if (sequences.length() > 0) {
                        sequences.append(", ");
                    }
                    sequences.append(longOr((NbtCompound) tag, "Sequence", -1L));
                }
            }
            System.out.println("deltaSequences  : [" + sequences + "]");
        }
    }

    private static int byteLength(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtByteArray ? ((NbtByteArray) tag).value().length : -1;
    }

    private static int intOr(NbtCompound compound, String key, int fallback) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtInt ? ((NbtInt) tag).value() : fallback;
    }

    private static long longOr(NbtCompound compound, String key, long fallback) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtLong ? ((NbtLong) tag).value() : fallback;
    }

    private static String stringOr(NbtCompound compound, String key, String fallback) {
        NbtTag tag = compound.get(key);
        return tag instanceof NbtString ? ((NbtString) tag).value() : fallback;
    }
}
