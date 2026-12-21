package com.chunkporter.fabric.command;

import java.util.List;
import java.util.Locale;

import com.chunkporter.core.cache.CacheInfo;
import com.chunkporter.core.command.CommandLine;
import com.chunkporter.fabric.capture.CaptureManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * {@code /chunkporter cache info | cache clear}: inspects or empties the persistent
 * recording cache (T5). Every line is echoed to the log as well, so the command's
 * effect is verifiable from {@code logs/latest.log}.
 */
final class CacheExecutor implements SubcommandExecutor {

    private static final Logger LOGGER = LogManager.getLogger();

    /** Chat lines per command: a summary, at most this many buckets, and a cutoff note. */
    private static final int MAX_BUCKET_LINES = 8;

    @Override
    public void execute(CommandLine command) {
        List<String> args = command.args();
        if (args.isEmpty()) {
            usage();
            return;
        }
        String action = args.get(0);
        if ("info".equals(action) && args.size() == 1) {
            info();
        } else if ("clear".equals(action) && args.size() == 1) {
            clear();
        } else {
            usage();
        }
    }

    private void info() {
        CacheInfo info = CaptureManager.get().cacheInfo();
        if (info == null) {
            feedback("[Chunk Porter] cache is disabled (debug capture mode is on:"
                    + " -Dchunkporter.capture.debug=true)");
            return;
        }
        if (info.bucketCount() == 0) {
            feedback("[Chunk Porter] cache is empty");
            return;
        }
        feedback("[Chunk Porter] cache: " + info.bucketCount() + " bucket"
                + (info.bucketCount() == 1 ? "" : "s") + ", " + info.entryCount()
                + " chunk" + (info.entryCount() == 1 ? "" : "s") + ", "
                + humanBytes(info.totalBytes()));
        List<CacheInfo.BucketSummary> buckets = info.buckets();
        int shown = 0;
        for (CacheInfo.BucketSummary bucket : buckets) {
            if (shown == MAX_BUCKET_LINES) {
                feedback("[Chunk Porter]   ... and " + (buckets.size() - shown) + " more buckets");
                break;
            }
            feedback("[Chunk Porter]   " + bucket.sourceId() + " / " + bucket.dimensionId()
                    + " - " + bucket.entryCount() + " chunk"
                    + (bucket.entryCount() == 1 ? "" : "s") + ", "
                    + humanBytes(bucket.bytes()));
            shown++;
        }
    }

    private void clear() {
        CacheInfo before = CaptureManager.get().cacheInfo();
        if (before == null) {
            feedback("[Chunk Porter] cache is disabled (debug capture mode is on:"
                    + " -Dchunkporter.capture.debug=true)");
            return;
        }
        CaptureManager.get().clearCache();
        feedback("[Chunk Porter] cache cleared (was: " + before.bucketCount() + " bucket"
                + (before.bucketCount() == 1 ? "" : "s") + ", " + before.entryCount()
                + " chunk" + (before.entryCount() == 1 ? "" : "s") + ", "
                + humanBytes(before.totalBytes()) + ")");
    }

    private void usage() {
        feedback("[Chunk Porter] usage: /chunkporter cache info | /chunkporter cache clear");
    }

    /** One chat line, echoed to the log so the command leaves evidence there too. */
    private void feedback(String line) {
        ChatFeedback.line(line);
        LOGGER.info(line);
    }

    private static String humanBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", value);
        }
        value /= 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f MB", value);
        }
        return String.format(Locale.ROOT, "%.1f GB", value / 1024.0);
    }
}
