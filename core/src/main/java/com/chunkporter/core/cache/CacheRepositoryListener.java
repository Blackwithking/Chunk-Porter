package com.chunkporter.core.cache;

/**
 * Notification hooks for {@link DiskCaptureRepository} conditions the repository
 * itself must survive (it never throws through them). The Forge bridge logs each
 * one; tests record them to assert the behaviour. Every method defaults to a
 * no-op, and a {@code null} listener is legal (notifications are simply dropped).
 */
public interface CacheRepositoryListener {

    /**
     * The usable space at the cache root dropped below the low-disk threshold.
     * Reported at most once per repository instance, so this cannot spam.
     *
     * @param usableBytes the usable space that triggered the warning
     */
    default void onLowDisk(long usableBytes) {
    }

    /**
     * The cache root could not be created or written at construction time; the
     * repository degraded to in-memory-only and keeps accepting captures.
     *
     * @param reason what the probe write failed with
     */
    default void onDegraded(String reason) {
    }

    /**
     * One chunk document (or the manifest) could not be written. Reported once per
     * failing key so a full disk does not flood the log.
     *
     * @param description what was being written, for the log
     * @param error       the failure
     */
    default void onWriteFailed(String description, Exception error) {
    }

    /**
     * A cache entry file exists but cannot be decoded; it is skipped, not fatal.
     *
     * @param file   the entry file's path
     * @param reason the read failure's description
     */
    default void onCorruptEntrySkipped(String file, String reason) {
    }

    /**
     * The manifest exists but cannot be parsed. Bucket metadata is rebuilt from the
     * encoded directory names, so the cache stays usable.
     *
     * @param reason the parse failure's description
     */
    default void onManifestUnreadable(String reason) {
    }
}
