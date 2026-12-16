package com.chunkporter.core.cache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A point-in-time summary of the cache, for {@code /chunkporter cache info}: bucket
 * count, entry count, total bytes on disk, and one line per bucket.
 */
public final class CacheInfo {

    private final List<BucketSummary> buckets;
    private final int entryCount;
    private final long totalBytes;

    private CacheInfo(List<BucketSummary> buckets, int entryCount, long totalBytes) {
        this.buckets = buckets;
        this.entryCount = entryCount;
        this.totalBytes = totalBytes;
    }

    public static CacheInfo of(List<BucketSummary> buckets) {
        int entries = 0;
        long bytes = 0L;
        for (BucketSummary bucket : buckets) {
            entries += bucket.entryCount();
            bytes += bucket.bytes();
        }
        return new CacheInfo(buckets, entries, bytes);
    }

    public static CacheInfo empty() {
        return of(Collections.<BucketSummary>emptyList());
    }

    public int bucketCount() {
        return buckets.size();
    }

    public int entryCount() {
        return entryCount;
    }

    public long totalBytes() {
        return totalBytes;
    }

    /** Unmodifiable bucket summaries, in the order the repository produced them. */
    public List<BucketSummary> buckets() {
        return buckets;
    }

    /** One bucket's contribution to the cache. Value object. */
    public static final class BucketSummary {

        private final String encodedName;
        private final String sourceId;
        private final String dimensionId;
        private final int entryCount;
        private final long bytes;
        private final long lastWriteMillis;

        public BucketSummary(String encodedName, String sourceId, String dimensionId,
                             int entryCount, long bytes, long lastWriteMillis) {
            this.encodedName = encodedName;
            this.sourceId = sourceId;
            this.dimensionId = dimensionId;
            this.entryCount = entryCount;
            this.bytes = bytes;
            this.lastWriteMillis = lastWriteMillis;
        }

        public String encodedName() {
            return encodedName;
        }

        public String sourceId() {
            return sourceId;
        }

        public String dimensionId() {
            return dimensionId;
        }

        public int entryCount() {
            return entryCount;
        }

        public long bytes() {
            return bytes;
        }

        public long lastWriteMillis() {
            return lastWriteMillis;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BucketSummary)) {
                return false;
            }
            BucketSummary other = (BucketSummary) o;
            return entryCount == other.entryCount && bytes == other.bytes
                    && lastWriteMillis == other.lastWriteMillis
                    && encodedName.equals(other.encodedName)
                    && sourceId.equals(other.sourceId)
                    && dimensionId.equals(other.dimensionId);
        }

        @Override
        public int hashCode() {
            int result = encodedName.hashCode();
            result = 31 * result + sourceId.hashCode();
            result = 31 * result + dimensionId.hashCode();
            result = 31 * result + entryCount;
            result = 31 * result + (int) (bytes ^ (bytes >>> 32));
            result = 31 * result + (int) (lastWriteMillis ^ (lastWriteMillis >>> 32));
            return result;
        }

        @Override
        public String toString() {
            return "BucketSummary(" + encodedName + ", entries=" + entryCount
                    + ", bytes=" + bytes + ", lastWrite=" + lastWriteMillis + ")";
        }
    }
}
