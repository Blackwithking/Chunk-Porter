package com.chunkporter.core.anvil;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Anvil {@code .mca} region writer for the import write-back. The region layout is
 * identical across every Anvil era (1.2 to current), so this writer is shared by all
 * legacy adapters.
 *
 * <p>Writing a chunk into an existing region file merges with the file's current
 * contents: untouched chunk payloads are carried over byte-for-byte (including
 * their original compression id and timestamp, and external {@code .mcc} payloads,
 * which are re-inlined), and only the targeted slots are replaced. The whole file
 * is rewritten in one pass to a temporary file that is then moved into place, so a
 * crash mid-write never truncates the target.</p>
 *
 * <p>New payloads are zlib compressed (compression id 2) — every Anvil reader
 * understands it. The chunk root is written under the empty name vanilla uses.</p>
 */
public final class AnvilRegionWriter {

    /** Region edge in chunks (same constant as {@link AnvilRegionReader}). */
    public static final int REGION_CHUNKS = 32;
    /** Sector size of an Anvil file. */
    public static final int SECTOR_BYTES = 4096;

    private static final int HEADER_BYTES = 2 * 1024 * 4;
    private static final int COMPRESSION_GZIP = 1;
    private static final int COMPRESSION_ZLIB = 2;
    private static final int COMPRESSION_NONE = 3;
    /** Set in the payload's compression byte when the data lives in an .mcc file. */
    private static final int EXTERNAL_FLAG = 0x80;

    private AnvilRegionWriter() {
    }

    /**
     * Writes one chunk into the region folder. Existing chunks in the same region
     * file are preserved.
     *
     * @throws IOException on filesystem failures
     * @throws CportFormatException when the existing region file is corrupt
     */
    public static void writeChunk(Path regionFolder, int chunkX, int chunkZ,
            NbtCompound root) throws IOException, CportFormatException {
        Map<Integer, NbtCompound> chunk = new HashMap<Integer, NbtCompound>();
        chunk.put(Integer.valueOf(localIndex(chunkX, chunkZ)), root);
        Map<Integer, Long> timestamps = new HashMap<Integer, Long>();
        timestamps.put(Integer.valueOf(localIndex(chunkX, chunkZ)),
                Long.valueOf(System.currentTimeMillis() / 1000L));
        writeChunks(regionFolder, chunkX >> 5, chunkZ >> 5, chunk, timestamps);
    }

    /**
     * Writes a batch of chunks belonging to one region file, merging with the
     * file's current contents.
     *
     * @param regionFolder the {@code region/} directory the {@code .mca} files live in
     * @param regionX region x coordinate ({@code chunkX >> 5})
     * @param regionZ region z coordinate ({@code chunkZ >> 5})
     * @param chunks chunks keyed by local index {@code (chunkX & 31) + (chunkZ & 31) * 32}
     * @param timestamps new chunk timestamps (epoch seconds) keyed the same way;
     *        missing entries get the current time
     * @throws IOException on filesystem failures
     * @throws CportFormatException when the existing region file is corrupt
     */
    public static void writeChunks(Path regionFolder, int regionX, int regionZ,
            Map<Integer, NbtCompound> chunks, Map<Integer, Long> timestamps)
            throws IOException, CportFormatException {
        if (regionFolder == null || chunks == null || chunks.isEmpty()) {
            throw new IllegalArgumentException("regionFolder and chunks must be given");
        }
        for (Integer index : chunks.keySet()) {
            if (index.intValue() < 0 || index.intValue() >= REGION_CHUNKS * REGION_CHUNKS) {
                throw new IllegalArgumentException("chunk index out of range: " + index);
            }
        }
        Path file = regionFolder.resolve("r." + regionX + "." + regionZ + ".mca");

        // 1. carry over the current contents (compressed payloads + compression ids)
        Map<Integer, byte[]> payloads = new HashMap<Integer, byte[]>();
        Map<Integer, Integer> compressionIds = new HashMap<Integer, Integer>();
        Map<Integer, Long> stamps = new HashMap<Integer, Long>();
        if (Files.isRegularFile(file) && Files.size(file) > 0) {
            readExisting(file, payloads, compressionIds, stamps);
        }
        long now = System.currentTimeMillis() / 1000L;
        for (Map.Entry<Integer, NbtCompound> entry : chunks.entrySet()) {
            payloads.put(entry.getKey(), zlib(rootBytes(entry.getValue())));
            compressionIds.put(entry.getKey(), Integer.valueOf(COMPRESSION_ZLIB));
            Long stamp = timestamps.get(entry.getKey());
            stamps.put(entry.getKey(), stamp == null ? Long.valueOf(now) : stamp);
        }

        // 2. rewrite the whole file atomically
        regionFolder.toFile().mkdirs();
        Path tmp = regionFolder.resolve("r." + regionX + "." + regionZ + ".mca.cporttmp");
        writeRegionFile(tmp, payloads, compressionIds, stamps);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Serializes the chunk root as vanilla does: raw NBT under the empty name. */
    private static byte[] rootBytes(NbtCompound root) throws IOException,
            CportFormatException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(8192);
        NbtWriter.writeRoot(buf, "", root);
        return buf.toByteArray();
    }

    private static byte[] zlib(byte[] raw) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(raw.length / 2 + 64);
        DeflaterOutputStream deflater = new DeflaterOutputStream(buf);
        try {
            deflater.write(raw);
        } finally {
            deflater.close();
        }
        return buf.toByteArray();
    }

    /**
     * Reads every chunk payload of an existing region file as-is (compressed).
     * Externally stored ({@code .mcc}) chunks are read and re-inlined with their
     * real compression id.
     */
    private static void readExisting(Path file, Map<Integer, byte[]> payloads,
            Map<Integer, Integer> compressionIds, Map<Integer, Long> stamps)
            throws IOException, CportFormatException {
        Path regionFolder = file.getParent();
        RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r");
        try {
            long fileLength = raf.length();
            if (fileLength < HEADER_BYTES) {
                throw new CportFormatException("region file " + file.getFileName()
                        + " is truncated: " + fileLength + " byte(s)");
            }
            for (int index = 0; index < REGION_CHUNKS * REGION_CHUNKS; index++) {
                raf.seek(index * 4L);
                int location = raf.readInt();
                if (location == 0) {
                    continue;
                }
                int sectorCount = location & 0xFF;
                long sectorOffset = (location >>> 8) & 0xFFFFFFL;
                if (sectorCount == 0 || sectorOffset * (long) SECTOR_BYTES < HEADER_BYTES) {
                    throw new CportFormatException("region file " + file.getFileName()
                            + " has an invalid location word for chunk slot " + index);
                }
                raf.seek(sectorOffset * SECTOR_BYTES);
                int payloadLength;
                try {
                    payloadLength = raf.readInt();
                } catch (EOFException e) {
                    throw new CportFormatException("region file " + file.getFileName()
                            + " ends inside a chunk length header", e);
                }
                if (payloadLength < 1
                        || sectorOffset * SECTOR_BYTES + 4L + payloadLength > fileLength) {
                    throw new CportFormatException("region file " + file.getFileName()
                            + " has a truncated payload for chunk slot " + index);
                }
                raf.seek(sectorOffset * SECTOR_BYTES + 4);
                int compression = raf.readUnsignedByte();
                byte[] payload;
                if ((compression & EXTERNAL_FLAG) != 0) {
                    Path mcc = regionFolder.resolve("c." + externalChunkX(file, index)
                            + "." + externalChunkZ(file, index) + ".mcc");
                    if (!Files.isRegularFile(mcc)) {
                        throw new CportFormatException("chunk slot " + index
                                + " is stored externally but " + mcc.getFileName()
                                + " is missing");
                    }
                    payload = decompress(compression & ~EXTERNAL_FLAG,
                            Files.readAllBytes(mcc), file, index);
                    compressionIds.put(Integer.valueOf(index),
                            Integer.valueOf(compression & ~EXTERNAL_FLAG));
                } else {
                    payload = new byte[payloadLength - 1];
                    raf.readFully(payload);
                    compressionIds.put(Integer.valueOf(index), Integer.valueOf(compression));
                }
                raf.seek(index * 4L + REGION_CHUNKS * REGION_CHUNKS * 4L);
                stamps.put(Integer.valueOf(index), Long.valueOf(raf.readInt() & 0xFFFFFFFFL));
                payloads.put(Integer.valueOf(index), payload);
            }
        } finally {
            raf.close();
        }
    }

    /**
     * Resolves the absolute chunk x of an externally stored slot: the region
     * coords are in the file name, the slot index gives the local chunk coords.
     */
    private static int externalChunkX(Path file, int index) {
        return (regionCoordOf(file.getFileName().toString(), 1) << 5) + (index & 31);
    }

    private static int externalChunkZ(Path file, int index) {
        return (regionCoordOf(file.getFileName().toString(), 2) << 5) + ((index >> 5) & 31);
    }

    /** Parses {@code r.<x>.<z>.mca} and returns the n-th region coordinate. */
    private static int regionCoordOf(String fileName, int nth) {
        String[] parts = fileName.split("\\.");
        try {
            return Integer.parseInt(parts[nth]);
        } catch (RuntimeException e) {
            throw new IllegalStateException("unexpected region file name: " + fileName);
        }
    }

    private static byte[] decompress(int compression, byte[] payload, Path file, int index)
            throws IOException, CportFormatException {
        java.io.InputStream in;
        if (compression == COMPRESSION_GZIP) {
            in = new GZIPInputStream(new java.io.ByteArrayInputStream(payload));
        } else if (compression == COMPRESSION_ZLIB) {
            in = new InflaterInputStream(new java.io.ByteArrayInputStream(payload));
        } else if (compression == COMPRESSION_NONE) {
            return payload;
        } else {
            throw new CportFormatException("region file " + file.getFileName()
                    + " chunk slot " + index + " uses unsupported compression id "
                    + compression);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeRegionFile(Path file, Map<Integer, byte[]> payloads,
            Map<Integer, Integer> compressionIds, Map<Integer, Long> stamps)
            throws IOException {
        // layout pass: assign sector offsets in chunk index order
        int[] offsets = new int[REGION_CHUNKS * REGION_CHUNKS];
        int[] counts = new int[REGION_CHUNKS * REGION_CHUNKS];
        List<Integer> order = new ArrayList<Integer>(payloads.keySet());
        java.util.Collections.sort(order);
        long nextSector = HEADER_BYTES / SECTOR_BYTES;
        for (Integer index : order) {
            int total = 4 + 1 + payloads.get(index).length;
            int sectors = (total + SECTOR_BYTES - 1) / SECTOR_BYTES;
            offsets[index.intValue()] = (int) nextSector;
            counts[index.intValue()] = sectors;
            nextSector += sectors;
        }

        java.io.RandomAccessFile out = new java.io.RandomAccessFile(file.toFile(), "rw");
        try {
            long totalBytes = nextSector * (long) SECTOR_BYTES;
            out.setLength(totalBytes);
            writeLocationTable(out, offsets, counts);
            writeTimestamps(out, stamps);
            for (Integer index : order) {
                out.seek(offsets[index.intValue()] * (long) SECTOR_BYTES);
                byte[] payload = payloads.get(index);
                out.writeInt(1 + payload.length);
                out.writeByte(compressionIds.get(index).intValue());
                out.write(payload);
            }
        } finally {
            out.close();
        }
    }

    private static void writeLocationTable(java.io.RandomAccessFile out, int[] offsets,
            int[] counts) throws IOException {
        out.seek(0);
        for (int index = 0; index < offsets.length; index++) {
            int value = offsets[index] == 0 ? 0
                    : ((offsets[index] << 8) | counts[index]);
            out.writeInt(value);
        }
    }

    private static void writeTimestamps(java.io.RandomAccessFile out,
            Map<Integer, Long> stamps) throws IOException {
        out.seek(REGION_CHUNKS * REGION_CHUNKS * 4L);
        for (int index = 0; index < REGION_CHUNKS * REGION_CHUNKS; index++) {
            Long stamp = stamps.get(Integer.valueOf(index));
            out.writeInt(stamp == null ? 0 : stamp.intValue());
        }
    }

    /** Local slot index of a chunk inside its region file. */
    public static int localIndex(int chunkX, int chunkZ) {
        return (chunkX & 31) + (chunkZ & 31) * 32;
    }
}
