package com.chunkporter.forge.command;

import java.util.List;
import java.util.Locale;

import com.chunkporter.core.cache.CacheInfo;
import com.chunkporter.core.command.CommandLine;
import com.chunkporter.forge.capture.CaptureManager;
import org.apache.logging.log4j.LogManager;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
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
            feedback("commands.chunkporter.cache.disabled");
            return;
        }
        if (info.bucketCount() == 0) {
            feedback("commands.chunkporter.cache.empty");
            return;
        }
        feedback("commands.chunkporter.cache.info",
                info.bucketCount(), info.entryCount(), humanBytes(info.totalBytes()));
        List<CacheInfo.BucketSummary> buckets = info.buckets();
        int shown = 0;
        for (CacheInfo.BucketSummary bucket : buckets) {
            if (shown == MAX_BUCKET_LINES) {
                feedback("commands.chunkporter.cache.more_buckets",
                        buckets.size() - shown);
                break;
            }
            feedback("commands.chunkporter.cache.bucket",
                    bucket.sourceId(), bucket.dimensionId(),
                    bucket.entryCount(), humanBytes(bucket.bytes()));
            shown++;
        }
    }

    private void clear() {
        CacheInfo before = CaptureManager.get().cacheInfo();
        if (before == null) {
            feedback("commands.chunkporter.cache.disabled");
            return;
        }
        CaptureManager.get().clearCache();
        feedback("commands.chunkporter.cache.cleared",
                before.bucketCount(), before.entryCount(), humanBytes(before.totalBytes()));
    }

    private void usage() {
        feedback("commands.chunkporter.cache.usage");
    }

    /** One chat line, echoed to the log so the command leaves evidence there too. */
    private void feedback(String key, Object... args) {
        ChatFeedback.line(key, args);
        LOGGER.info(new TranslationTextComponent(key, args).getString());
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
