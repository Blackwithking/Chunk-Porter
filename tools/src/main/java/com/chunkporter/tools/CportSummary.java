package com.chunkporter.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

import com.chunkporter.core.cport.ChunkEntry;
import com.chunkporter.core.cport.CportContainer;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.cport.CportReader;
import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Machine-readable summary of a {@code .cport} container for QA evidence.
 *
 * <pre>
 * java -cp tools/build/classes/java/main;core/build/classes/java/main \
 *      com.chunkporter.tools.CportSummary &lt;file.cport&gt;
 * </pre>
 *
 * <p>Prints the header, then one line per entity ({@code id}, {@code Pos},
 * {@code CustomName}) and per block entity ({@code id}, coordinates, item count and
 * item ids), plus the chunk's top-level {@code isLightOn}. The format is stable and
 * line-oriented so a shell script can assert on it.</p>
 */
public final class CportSummary {

    private CportSummary() {
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: CportSummary <file.cport>");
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
            System.err.println("I/O failure: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void print(Path file, CportContainer container) {
        CportHeader header = container.header();
        System.out.println("file=" + file.toAbsolutePath());
        System.out.println("formatVersion=" + header.formatVersion());
        System.out.println("sourceMC=" + header.sourceMC());
        System.out.println("sourceLoader=" + header.sourceLoader());
        System.out.println("dim=" + header.dim());
        System.out.println("rangeMode=" + header.rangeMode());
        System.out.println("coordMode=" + header.coordMode());
        System.out.println("chunks=" + container.chunkCount());

        int entities = 0;
        int blockEntities = 0;
        for (ChunkEntry entry : container.chunks()) {
            NbtCompound data = entry.data();
            NbtList entityList = data.getList("Entities");
            NbtList beList = data.getList("block_entities");
            System.out.println("chunk " + entry.x() + "," + entry.z()
                    + " sections=" + size(data.getList("sections"))
                    + " entities=" + size(entityList)
                    + " block_entities=" + size(beList)
                    + " isLightOn=" + byteValue(data.get("isLightOn")));
            if (entityList != null) {
                for (NbtTag tag : entityList) {
                    if (tag instanceof NbtCompound) {
                        entities++;
                        System.out.println("  entity " + entityLine((NbtCompound) tag));
                    }
                }
            }
            if (beList != null) {
                for (NbtTag tag : beList) {
                    if (tag instanceof NbtCompound) {
                        blockEntities++;
                        System.out.println("  block_entity " + blockEntityLine((NbtCompound) tag));
                    }
                }
            }
        }
        System.out.println("totalEntities=" + entities);
        System.out.println("totalBlockEntities=" + blockEntities);
    }

    private static String entityLine(NbtCompound entity) {
        StringBuilder out = new StringBuilder();
        out.append("id=").append(stringValue(entity.get("id")));
        out.append(" pos=").append(position(entity.getList("Pos")));
        String name = stringValue(entity.get("CustomName"));
        if (name != null) {
            out.append(" name=").append(name);
        }
        String item = itemId(entity.getCompound("Item"));
        if (item != null) {
            out.append(" item=").append(item);
        }
        String passengers = Integer.toString(size(entity.getList("Passengers")));
        out.append(" passengers=").append(passengers);
        return out.toString();
    }

    private static String blockEntityLine(NbtCompound blockEntity) {
        StringBuilder out = new StringBuilder();
        out.append("id=").append(stringValue(blockEntity.get("id")));
        out.append(" pos=").append(intValue(blockEntity.get("x"))).append(',')
                .append(intValue(blockEntity.get("y"))).append(',')
                .append(intValue(blockEntity.get("z")));
        NbtList items = blockEntity.getList("Items");
        out.append(" items=").append(size(items));
        if (items != null && !items.isEmpty()) {
            out.append(" item_ids=");
            boolean first = true;
            for (NbtTag tag : items) {
                if (tag instanceof NbtCompound) {
                    String id = stringValue(((NbtCompound) tag).get("id"));
                    if (!first) {
                        out.append(',');
                    }
                    out.append(id);
                    first = false;
                }
            }
        }
        return out.toString();
    }

    private static String itemId(NbtCompound item) {
        return item == null ? null : stringValue(item.get("id"));
    }

    private static String position(NbtList pos) {
        if (pos == null || pos.size() < 3) {
            return "?";
        }
        return round(pos.get(0)) + "," + round(pos.get(1)) + "," + round(pos.get(2));
    }

    private static String round(NbtTag tag) {
        if (tag instanceof NbtDouble) {
            return String.format(Locale.ROOT, "%.3f", ((NbtDouble) tag).value());
        }
        if (tag instanceof com.chunkporter.core.nbt.NbtFloat) {
            return String.format(Locale.ROOT, "%.3f",
                    ((com.chunkporter.core.nbt.NbtFloat) tag).value());
        }
        return String.valueOf(tag);
    }

    private static int size(NbtList list) {
        return list == null ? 0 : list.size();
    }

    private static int byteValue(NbtTag tag) {
        return tag instanceof NbtByte ? ((NbtByte) tag).value() : -1;
    }

    private static int intValue(NbtTag tag) {
        return tag instanceof NbtInt ? ((NbtInt) tag).value() : Integer.MIN_VALUE;
    }

    private static String stringValue(NbtTag tag) {
        return tag instanceof NbtString ? ((NbtString) tag).value() : null;
    }
}
