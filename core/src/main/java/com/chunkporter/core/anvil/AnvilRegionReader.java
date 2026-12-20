package com.chunkporter.core.anvil;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtReader;

/**
 * Minimal, read-only Anvil {@code .mca} region reader for the {@code entities/}
 * directory (and, in tests, any region folder).
 *
 * <p>The server-side export runs on the live save while the game's own
 * {@code EntityStorage} also has IOWorker handles open on the same files; this reader
 * therefore opens its own {@link RandomAccessFile} handles, never writes, and does not
 * share any game state. Handles are cached per region file and released by
 * {@link #close()}, so a large export does not reopen the same region thousands of
 * times.</p>
 *
 * <p>Supported compression ids are 1 (gzip), 2 (zlib) and 3 (none), which is every
 * compression vanilla Minecraft writes for chunk payloads. Oversized chunks stored
 * externally (the payload byte has the {@code 0x80} flag and the real data lives in
 * {@code c.<x>.<z>.mcc}) are followed transparently. A chunk that is absent (zero
 * location word, an absent region file or a 0-byte file as freshly created by a
 * new world's entities folder) returns {@code null}; structural corruption — a
 * truncated header/payload or an unknown compression id — surfaces as
 * {@link CportFormatException} rather than a partial compound.</p>
 */
public final class AnvilRegionReader implements Closeable {

    /** Region edge in chunks. */
    public static final int REGION_CHUNKS = 32;

    /** Sector size of an Anvil file. */
    public static final int SECTOR_BYTES = 4096;

    private static final int HEADER_BYTES = 2 * 1024 * 4;

    private static final int COMPRESSION_GZIP = 1;
    private static final int COMPRESSION_ZLIB = 2;
    private static final int COMPRESSION_NONE = 3;

    /** Set in the payload's compression byte when the real data lives in an .mcc file. */
    private static final int EXTERNAL_FLAG = 0x80;

    private final Path regionFolder;
    private final Map<Long, RandomAccessFile> openFiles = new HashMap<Long, RandomAccessFile>();

    public AnvilRegionReader(Path regionFolder) {
        if (regionFolder == null) {
            throw new IllegalArgumentException("regionFolder must not be null");
        }
        this.regionFolder = regionFolder;
    }

    /**
     * Reads the chunk compound stored at ({@code chunkX}, {@code chunkZ}).
     *
     * @return the root compound, or {@code null} when the region file or the chunk
     *         slot does not exist (a 0-byte region file counts as absent)
     * @throws IOException on filesystem failures
     * @throws CportFormatException on a corrupt/truncated/unsupported region payload
     */
    public synchronized NbtCompound readChunk(int chunkX, int chunkZ)
            throws IOException, CportFormatException {
        int regionX = chunkX >> 5;
        int regionZ = chunkZ >> 5;
        Path file = regionFolder.resolve("r." + regionX + "." + regionZ + ".mca");
        if (!Files.isRegularFile(file)) {
            return null;
        }

        RandomAccessFile raf = openFiles.get(regionKey(regionX, regionZ));
        if (raf == null) {
            raf = new RandomAccessFile(file.toFile(), "r");
            openFiles.put(regionKey(regionX, regionZ), raf);
        }

        int localIndex = (chunkX & 31) + (chunkZ & 31) * 32;
        long fileLength = raf.length();
        if (fileLength == 0) {
            // A brand-new world creates the region file lazily and Minecraft itself
            // may leave an empty file behind (EntityStorage flushes an 8 KiB header
            // before the first chunk is stored). An empty file holds no chunks, so
            // it is not corruption - every slot is simply absent.
            return null;
        }
        if (fileLength < HEADER_BYTES) {
            throw new CportFormatException("region file " + file.getFileName()
                    + " is truncated: " + fileLength + " byte(s), expected at least " + HEADER_BYTES);
        }

        raf.seek(localIndex * 4L);
        int location = raf.readInt();
        if (location == 0) {
            return null;
        }

        int sectorCount = location & 0xFF;
        long sectorOffset = (location >>> 8) & 0xFFFFFFL;
        if (sectorCount == 0) {
            throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                    + file.getFileName() + " has a location word with zero sectors");
        }
        long payloadOffset = sectorOffset * SECTOR_BYTES;
        if (payloadOffset < HEADER_BYTES || payloadOffset + 5 > fileLength) {
            throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                    + file.getFileName() + " points outside the file (sector " + sectorOffset + ")");
        }

        raf.seek(payloadOffset);
        int payloadLength;
        try {
            payloadLength = raf.readInt();
        } catch (EOFException e) {
            throw new CportFormatException("region file " + file.getFileName()
                    + " ends inside a chunk length header", e);
        }
        if (payloadLength < 1) {
            throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                    + file.getFileName() + " has invalid payload length " + payloadLength);
        }
        long payloadEnd = payloadOffset + 4L + payloadLength;
        if (payloadEnd > fileLength) {
            throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                    + file.getFileName() + " is truncated: payload needs " + payloadLength
                    + " byte(s), file ends after " + fileLength);
        }

        int compression = raf.readUnsignedByte();
        byte[] raw;
        if ((compression & EXTERNAL_FLAG) != 0) {
            Path external = regionFolder.resolve("c." + chunkX + "." + chunkZ + ".mcc");
            if (!Files.isRegularFile(external)) {
                throw new CportFormatException("chunk " + chunkX + "," + chunkZ
                        + " is stored externally but " + external.getFileName() + " is missing");
            }
            raw = decompress(compression & ~EXTERNAL_FLAG, Files.readAllBytes(external),
                    file, chunkX, chunkZ);
        } else {
            byte[] compressed = new byte[payloadLength - 1];
            raf.readFully(compressed);
            raw = decompress(compression, compressed, file, chunkX, chunkZ);
        }
        return NbtReader.readRoot(new ByteArrayInputStream(raw)).compound();
    }

    private byte[] decompress(int compression, byte[] payload, Path file, int chunkX, int chunkZ)
            throws IOException, CportFormatException {
        switch (compression) {
            case COMPRESSION_GZIP:
                return readAll(new GZIPInputStream(new ByteArrayInputStream(payload)), file, chunkX, chunkZ);
            case COMPRESSION_ZLIB:
                return readAll(new InflaterInputStream(new ByteArrayInputStream(payload)), file, chunkX, chunkZ);
            case COMPRESSION_NONE:
                return payload;
            default:
                throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                        + file.getFileName() + " uses unsupported region compression id " + compression);
        }
    }

    private byte[] readAll(java.io.InputStream in, Path file, int chunkX, int chunkZ)
            throws IOException, CportFormatException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(4096);
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (ZipException e) {
            throw new CportFormatException("chunk " + chunkX + "," + chunkZ + " in "
                    + file.getFileName() + " has corrupt compressed data: " + e.getMessage(), e);
        } finally {
            in.close();
        }
    }

    private static long regionKey(int regionX, int regionZ) {
        return ((long) regionX << 32) ^ (regionZ & 0xFFFFFFFFL);
    }

    @Override
    public synchronized void close() throws IOException {
        IOException failure = null;
        for (RandomAccessFile raf : openFiles.values()) {
            try {
                raf.close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        openFiles.clear();
        if (failure != null) {
            throw failure;
        }
    }
}
