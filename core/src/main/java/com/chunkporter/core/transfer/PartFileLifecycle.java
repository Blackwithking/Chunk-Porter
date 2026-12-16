package com.chunkporter.core.transfer;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/**
 * Names and manages the {@code .part} files of an incoming transfer.
 *
 * <p>Layout: {@code <exports>/tmp/<name>.<transferId>.part}. The final file is
 * {@code <exports>/<name>}. A part file only becomes visible as a real
 * {@code .cport} through {@link #commit(Path, Path)}, which moves it with
 * {@code ATOMIC_MOVE} (falling back to {@code REPLACE_EXISTING} where the
 * filesystem cannot move atomically), so a killed client never leaves a
 * half-written {@code .cport}.</p>
 *
 * <p>{@link #cleanupStaleParts(Path, long)} runs at client startup and removes
 * part files untouched for longer than {@link #DEFAULT_STALE_MILLIS}; the
 * threshold is documented in {@code docs/transfer.md}.</p>
 */
public final class PartFileLifecycle {

    /** Subdirectory of the exports directory that holds in-flight transfers. */
    public static final String TMP_DIR_NAME = "tmp";

    /** Suffix of every in-flight file. */
    public static final String PART_SUFFIX = ".part";

    /**
     * A part file untouched for this long is considered abandoned. Six hours is
     * longer than any realistic transfer and short enough that a crashed
     * client's leftovers do not survive a play session.
     */
    public static final long DEFAULT_STALE_MILLIS = 6L * 60L * 60L * 1000L;

    private PartFileLifecycle() {
    }

    /** {@code <exports>/tmp}; not created here. */
    public static Path tmpDirectory(Path exportsDir) {
        Objects.requireNonNull(exportsDir, "exportsDir");
        return exportsDir.resolve(TMP_DIR_NAME);
    }

    /**
     * {@code <exports>/tmp/<name>.<transferId>.part}.
     *
     * @throws IllegalArgumentException when {@code fileName} is not a safe
     *         plain {@code .cport} name
     */
    public static Path partFile(Path exportsDir, String fileName, long transferId) {
        requireSafeName(fileName);
        return tmpDirectory(exportsDir)
                .resolve(fileName + "." + Long.toUnsignedString(transferId) + PART_SUFFIX);
    }

    /**
     * {@code <exports>/<name>}.
     *
     * @throws IllegalArgumentException when {@code fileName} is not a safe
     *         plain {@code .cport} name
     */
    public static Path targetFile(Path exportsDir, String fileName) {
        requireSafeName(fileName);
        return exportsDir.resolve(fileName);
    }

    /**
     * Deletes every {@code *.part} file in {@code tmpDir} whose last-modified
     * time is at least {@code olderThanMillis} in the past. Other files are
     * never touched, and a missing directory (nothing was ever transferred) is
     * not an error.
     *
     * @param olderThanMillis non-negative age threshold; {@code 0} deletes every
     *        part file
     * @return the number of files deleted
     * @throws IOException when the directory cannot be listed or a delete fails
     */
    public static int cleanupStaleParts(Path tmpDir, long olderThanMillis) throws IOException {
        Objects.requireNonNull(tmpDir, "tmpDir");
        if (olderThanMillis < 0L) {
            throw new IllegalArgumentException("olderThanMillis must be >= 0, found "
                    + olderThanMillis);
        }
        if (!Files.isDirectory(tmpDir)) {
            return 0;
        }
        long cutoff = System.currentTimeMillis() - olderThanMillis;
        int deleted = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(tmpDir)) {
            for (Path entry : entries) {
                if (!Files.isRegularFile(entry)
                        || !entry.getFileName().toString().endsWith(PART_SUFFIX)) {
                    continue;
                }
                FileTime modified = Files.getLastModifiedTime(entry);
                if (modified.toMillis() > cutoff) {
                    continue;
                }
                if (Files.deleteIfExists(entry)) {
                    deleted++;
                }
            }
        }
        return deleted;
    }

    /**
     * Moves a completed part file onto its final name, creating the exports
     * directory when needed.
     *
     * <p>{@code ATOMIC_MOVE} is tried first. Where the filesystem does not
     * support it, or refuses to replace an existing target atomically, the move
     * is retried with {@code REPLACE_EXISTING}; the target is still replaced as
     * one operation from the caller's point of view.</p>
     *
     * @return {@code targetFile}
     * @throws IOException when the move fails; the part file is left in place
     */
    public static Path commit(Path partFile, Path targetFile) throws IOException {
        Objects.requireNonNull(partFile, "partFile");
        Objects.requireNonNull(targetFile, "targetFile");
        Path parent = targetFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try {
            Files.move(partFile, targetFile, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException e) {
            Files.move(partFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        }
        return targetFile;
    }

    private static void requireSafeName(String fileName) {
        if (!TransferFrame.isSafeFileName(fileName)) {
            throw new IllegalArgumentException("unsafe transfer file name '" + fileName + "'");
        }
    }
}
