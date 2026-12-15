package com.chunkporter.core.cport;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.zip.GZIPOutputStream;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;

/**
 * Writes a {@link CportContainer} as a {@code .cport} file: gzip-compressed binary
 * NBT with a single root compound named {@code "CPort"} (see
 * {@code docs/cport-format.md}).
 *
 * <p>Writes are atomic-ish: the payload is fully serialized to
 * {@code <target>.tmp}, the stream is closed, and only then is the temp file moved
 * onto the target with {@code ATOMIC_MOVE}, falling back to {@code REPLACE_EXISTING}
 * where the filesystem does not support it. A crash mid-write can leave a
 * {@code .tmp} file but never a half-written {@code .cport}.</p>
 *
 * <p>Serialization is deterministic (compounds keep insertion order, the gzip
 * header carries {@code MTIME = 0}), so writing the same container twice produces
 * byte-identical files on the same JVM.</p>
 */
public final class CportWriter {

    /** The mandatory name of the root compound. */
    public static final String ROOT_NAME = "CPort";

    private CportWriter() {
    }

    /**
     * Writes the container to {@code file}, creating parent directories when
     * needed and replacing the file when it exists.
     *
     * @throws CportFormatException if the header fails validation (a header built
     *         through the {@code CportHeader} factories cannot) or a string exceeds
     *         the NBT modified-UTF-8 limit
     * @throws java.io.IOException on filesystem or stream failures
     */
    public static void write(CportContainer container, Path file) throws CportFormatException, IOException {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(file, "file");

        NbtCompound root = toNbt(container);

        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = absolute.resolveSibling(absolute.getFileName().toString() + ".tmp");
        try {
            try (OutputStream fileOut = Files.newOutputStream(tmp);
                 GZIPOutputStream gzip = new GZIPOutputStream(fileOut, 8192)) {
                NbtWriter.writeRoot(gzip, ROOT_NAME, root);
            }
            try {
                Files.move(tmp, absolute, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | CportFormatException e) {
            // Best-effort cleanup of the leftover temp file; failures are attached
            // to the original exception rather than swallowed silently.
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    private static NbtCompound toNbt(CportContainer container) {
        CportHeader h = container.header();
        NbtCompound root = new NbtCompound();
        root.put("FormatVersion", new NbtInt(CportHeader.FORMAT_VERSION));
        root.put("SourceMC", new NbtString(h.sourceMC()));
        root.put("SourceLoader", new NbtString(h.sourceLoader()));
        root.put("ModFingerprint", new NbtString(h.modFingerprint()));
        root.put("Dim", new NbtString(h.dim()));
        root.put("RangeMode", new NbtString(h.rangeMode()));
        if (CportHeader.RANGE_MODE_RADIUS.equals(h.rangeMode())) {
            root.put("CenterX", new NbtInt(h.centerX()));
            root.put("CenterZ", new NbtInt(h.centerZ()));
            root.put("Radius", new NbtInt(h.radius()));
        } else {
            root.put("X1", new NbtInt(h.x1()));
            root.put("Z1", new NbtInt(h.z1()));
            root.put("X2", new NbtInt(h.x2()));
            root.put("Z2", new NbtInt(h.z2()));
        }
        root.put("CoordMode", new NbtString(h.coordMode()));

        NbtList chunks = new NbtList();
        for (ChunkEntry entry : container.chunks()) {
            NbtCompound chunkTag = new NbtCompound();
            chunkTag.put("X", new NbtInt(entry.x()));
            chunkTag.put("Z", new NbtInt(entry.z()));
            chunkTag.put("Data", entry.data());
            chunks.add(chunkTag);
        }
        root.put("Chunks", chunks);
        return root;
    }
}
