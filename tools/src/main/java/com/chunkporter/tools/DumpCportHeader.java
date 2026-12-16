package com.chunkporter.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtList;

/**
 * Prints the validated header of a produced {@code .cport} file plus a summary of
 * its chunk entries, for QA evidence (the T10 {@code header.txt}).
 *
 * <pre>
 * java -cp forge-1.20.1/build/classes/java/main;core/build/classes/java/main \
 *      com.chunkporter.tools.DumpCportHeader &lt;file.cport&gt;
 * </pre>
 */
public final class DumpCportHeader {

    private DumpCportHeader() {
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: DumpCportHeader <.cport file>");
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
            CportContainer container = CportReader.read(file);
            print(file, container);
        } catch (CportFormatException e) {
            System.err.println("invalid cport container: " + e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println("I/O failure reading " + file.toAbsolutePath() + ": " + e.getMessage());
            System.exit(1);
        }
    }

    private static void print(Path file, CportContainer container) {
        CportHeader h = container.header();
        System.out.println("file            : " + file.toAbsolutePath());
        System.out.println("sizeBytes       : " + size(file));
        System.out.println("FormatVersion   : " + h.formatVersion());
        System.out.println("SourceMC        : " + h.sourceMC());
        System.out.println("SourceLoader    : " + h.sourceLoader());
        System.out.println("ModFingerprint  : " + h.modFingerprint());
        System.out.println("Dim             : " + h.dim());
        System.out.println("RangeMode       : " + h.rangeMode());
        if (CportHeader.RANGE_MODE_RADIUS.equals(h.rangeMode())) {
            System.out.println("CenterX         : " + h.centerX());
            System.out.println("CenterZ         : " + h.centerZ());
            System.out.println("Radius          : " + h.radius());
        } else {
            System.out.println("X1              : " + h.x1());
            System.out.println("Z1              : " + h.z1());
            System.out.println("X2              : " + h.x2());
            System.out.println("Z2              : " + h.z2());
        }
        System.out.println("CoordMode       : " + h.coordMode());
        System.out.println("Chunks          : " + container.chunkCount());

        int withEntities = 0;
        int withBlockEntities = 0;
        int withItems = 0;
        int itemsTotal = 0;
        for (ChunkEntry entry : container.chunks()) {
            NbtCompound data = entry.data();
            if (listSize(data, "Entities") > 0) {
                withEntities++;
            }
            int items = itemsInBlockEntities(data);
            if (items > 0) {
                withItems++;
                itemsTotal += items;
            }
            if (listSize(data, "block_entities") > 0) {
                withBlockEntities++;
            }
        }
        System.out.println("chunksWithEntities     : " + withEntities);
        System.out.println("chunksWithBlockEntities: " + withBlockEntities);
        System.out.println("chunksWithItems        : " + withItems);
        System.out.println("itemsInBlockEntities   : " + itemsTotal);

        int shown = 0;
        for (ChunkEntry entry : container.chunks()) {
            if (shown++ == 12) {
                System.out.println("... and " + (container.chunkCount() - shown + 1) + " more chunks");
                break;
            }
            NbtCompound data = entry.data();
            System.out.println("  chunk " + entry.x() + "," + entry.z()
                    + " sections=" + listSize(data, "sections")
                    + " block_entities=" + listSize(data, "block_entities")
                    + " items=" + itemsInBlockEntities(data)
                    + " Entities=" + listSize(data, "Entities")
                    + " Status=" + data.getString("Status")
                    + " DataVersion=" + intValue(data, "DataVersion"));
        }
    }

    /** Total entries in every block entity's {@code Items} list of one chunk. */
    private static int itemsInBlockEntities(NbtCompound data) {
        NbtList blockEntities = data.getList("block_entities");
        if (blockEntities == null) {
            return 0;
        }
        int items = 0;
        for (com.chunkporter.core.nbt.NbtTag tag : blockEntities) {
            if (tag instanceof NbtCompound) {
                NbtList list = ((NbtCompound) tag).getList("Items");
                if (list != null) {
                    items += list.size();
                }
            }
        }
        return items;
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return -1L;
        }
    }

    private static int listSize(NbtCompound compound, String key) {
        NbtList list = compound.getList(key);
        return list == null ? 0 : list.size();
    }

    private static int intValue(NbtCompound compound, String key) {
        return compound.get(key) instanceof com.chunkporter.core.nbt.NbtInt
                ? ((com.chunkporter.core.nbt.NbtInt) compound.get(key)).value() : -1;
    }
}
