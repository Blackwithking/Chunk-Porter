package com.chunkporter.core.imports;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The small slice of file system access a {@link RegionBackupPlan} needs, as an
 * interface so the abort path can be exercised without a full disk.
 *
 * <p>The production implementation is {@link NioBackupIo}; tests wrap it and make
 * one operation fail to prove that a failed backup aborts before any region file is
 * touched.</p>
 */
public interface BackupIo {

    /** @return whether {@code path} exists (a file or a directory) */
    boolean exists(Path path);

    /** @return the size of {@code path} in bytes */
    long size(Path path) throws IOException;

    /** @return the lower-case hex SHA-256 of the whole file at {@code path} */
    String sha256(Path path) throws IOException;

    /** Copies {@code source} over {@code target}, replacing it when present. */
    void copy(Path source, Path target) throws IOException;

    /** Creates {@code directory} and every missing parent. */
    void createDirectories(Path directory) throws IOException;

    /** Deletes one file if it exists; no-op otherwise. */
    void deleteIfExists(Path path) throws IOException;

    /** Recursively deletes {@code directory} (and its contents) if it exists. */
    void deleteTree(Path directory) throws IOException;

    /** Reads a small text file as UTF-8. */
    String readString(Path path) throws IOException;

    /** Writes a small text file as UTF-8, creating parents and replacing it. */
    void writeString(Path path, String text) throws IOException;
}
