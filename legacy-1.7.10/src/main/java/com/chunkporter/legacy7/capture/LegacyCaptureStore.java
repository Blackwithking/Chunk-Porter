package com.chunkporter.legacy7.capture;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * In-memory capture log with an on-disk envelope (gzipped NBT), the 1.7.10
 * counterpart of the 1.12.2 store. Each record is
 * {@code {Kind: int, Seq: int, X: int, Z: int, [Y: int,] Data: compound}} —
 * exactly the shape {@code LegacyCaptureReplay} consumes. Unlike the 1.12.2
 * envelope there is no {@code DataVersion} field: 1.7.10 is pre-DataVersion and
 * the envelope carries the era string instead.
 */
public final class LegacyCaptureStore {

    /** Envelope format version. */
    public static final int FORMAT = 1;
    /** Era marker written into the envelope header. */
    public static final String ERA = "1.7.10";

    private static final String DIM_DEFAULT = "minecraft:overworld";
    private static volatile String dim = DIM_DEFAULT;
    private static final Map<String, List<NbtCompound>> RECORDS =
            new LinkedHashMap<String, List<NbtCompound>>();

    private LegacyCaptureStore() {
    }

    /** The dimension this capture bucket belongs to (single-dimension for T36). */
    public static String dimension() {
        return dim;
    }

    /** Appends one capture record (called from the capture hook only). */
    public static synchronized void record(int kind, int x, int y, int z,
            NbtCompound data, int sequence) {
        NbtCompound record = new NbtCompound();
        record.put("Kind", new NbtInt(kind));
        record.put("Seq", new NbtInt(sequence));
        record.put("X", new NbtInt(x));
        record.put("Z", new NbtInt(z));
        if (y >= 0) {
            record.put("Y", new NbtInt(y));
        }
        record.put("Data", data);
        String key = x + "," + z;
        List<NbtCompound> list = RECORDS.get(key);
        if (list == null) {
            list = new ArrayList<NbtCompound>();
            RECORDS.put(key, list);
        }
        list.add(record);
    }

    /** Read-only view of the recorded chunk keys. */
    public static synchronized List<String> chunkKeys() {
        return Collections.unmodifiableList(new ArrayList<String>(RECORDS.keySet()));
    }

    /** Read-only view of one chunk's records. */
    public static synchronized List<NbtCompound> records(String chunkKey) {
        List<NbtCompound> list = RECORDS.get(chunkKey);
        return list == null ? Collections.<NbtCompound>emptyList()
                : Collections.unmodifiableList(list);
    }

    /** Number of recorded chunks (for the export summary). */
    public static synchronized int chunkCount() {
        return RECORDS.size();
    }

    /** Drops all records (the export loop keeps working after a partial failure). */
    public static synchronized void clear() {
        RECORDS.clear();
    }

    /** Writes the whole store as a gzipped NBT envelope. */
    public static synchronized void saveEnvelope(Path file, String dimension)
            throws IOException, CportFormatException {
        NbtCompound root = new NbtCompound();
        root.put("Format", new NbtInt(FORMAT));
        root.put("Era", new NbtString(ERA));
        root.put("Dim", new NbtString(dimension));
        NbtCompound chunks = new NbtCompound();
        for (Map.Entry<String, List<NbtCompound>> entry : RECORDS.entrySet()) {
            NbtList records = new NbtList();
            for (NbtCompound record : entry.getValue()) {
                records.add(record);
            }
            chunks.put(entry.getKey(), records);
        }
        root.put("Chunks", chunks);
        OutputStream out = new GZIPOutputStream(Files.newOutputStream(file), 8192);
        try {
            NbtWriter.writeRoot(out, "ChunkPorterCapture", root);
        } finally {
            out.close();
        }
    }

    /** Loads an envelope written by {@link #saveEnvelope}. */
    public static synchronized void loadEnvelope(Path file, String dimension)
            throws IOException, CportFormatException {
        InputStream in = new GZIPInputStream(Files.newInputStream(file), 8192);
        NbtCompound root;
        try {
            root = NbtReader.readRoot(in).compound();
        } finally {
            in.close();
        }
        if (((NbtInt) root.get("Format")).value() != FORMAT) {
            throw new CportFormatException("unsupported capture envelope format "
                    + root.get("Format"));
        }
        NbtTag era = root.get("Era");
        if (era instanceof NbtString && !ERA.equals(((NbtString) era).value())) {
            throw new CportFormatException("capture envelope is from era "
                    + ((NbtString) era).value() + ", not " + ERA);
        }
        dim = dimension;
        RECORDS.clear();
        NbtCompound chunks = root.getCompound("Chunks");
        for (Map.Entry<String, NbtTag> entry : chunks.entries()) {
            NbtList records = (NbtList) entry.getValue();
            List<NbtCompound> list = new ArrayList<NbtCompound>();
            for (int i = 0; i < records.size(); i++) {
                list.add((NbtCompound) records.get(i));
            }
            RECORDS.put(entry.getKey(), list);
        }
    }
}
