package com.chunkporter.core.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The bucket-name encoding is the cache's storage contract: it must be a legal
 * Windows path segment, reversible, and unambiguous about the field separator.
 */
class CacheBucketTest {

    private static final String HOST_PORT = "127.0.0.1:25565";
    // "\u6211\u7684\u4e16\u754c\u5b58\u6863" is a CJK save name ("my world save").
    private static final String CJK_SAVE = "\u6211\u7684\u4e16\u754c\u5b58\u6863";
    private static final String DIM = "minecraft:overworld";

    @Test
    void hostPortEncodesTheColonAndRoundTrips() {
        String encoded = CacheBucket.encodeName(HOST_PORT);

        assertTrue(encoded.contains("%3A"), "the colon must be %3A: " + encoded);
        assertEquals(-1, encoded.indexOf(':'));
        assertEquals(HOST_PORT, CacheBucket.decodeName(encoded));
    }

    @Test
    void cjkSaveNameStaysLiteralAndRoundTrips() {
        String encoded = CacheBucket.encodeName(CJK_SAVE);

        assertEquals(CJK_SAVE, encoded);
        assertEquals(CJK_SAVE, CacheBucket.decodeName(encoded));
    }

    @Test
    void everyForbiddenAndControlCharacterIsEscaped() {
        String raw = "\\/:*?\"<>|%\u0001\u007f\u009f";
        String encoded = CacheBucket.encodeName(raw);

        // '%' is the escape marker by design, so it appears only as %XX triples;
        // every other forbidden character must be absent entirely.
        for (char forbidden : "\\/:*?\"<>|".toCharArray()) {
            assertFalse(encoded.indexOf(forbidden) >= 0,
                    "'" + forbidden + "' must not appear literally: " + encoded);
        }
        assertEquals(raw, CacheBucket.decodeName(encoded));
    }

    @Test
    void trailingDotAndSpaceAreEscapedBecauseWindowsStripsThem() {
        String encoded = CacheBucket.encodeName("World .");

        assertFalse(encoded.endsWith(".") || encoded.endsWith(" "));
        assertEquals("World %2E", encoded);
        assertEquals("World .", CacheBucket.decodeName(encoded));
    }

    @Test
    void emptyEscapeNeverProducesDotDotDirectory() {
        String encoded = CacheBucket.encodeName(".");
        assertEquals("%2E", encoded);
        assertEquals(".", CacheBucket.decodeName(encoded));
    }

    @Test
    void separatorInsideAFieldCannotConfuseTheBucketName() {
        CacheBucket bucket = new CacheBucket("a|b", DIM);
        String encoded = bucket.encodedName();

        // The %% separator can never appear inside a field, because every '%' in
        // a field starts a %XX triple ("a%7Cb%%minecraft%3Aoverworld").
        assertEquals("a%7Cb%%minecraft%3Aoverworld", encoded);
        assertEquals(bucket, CacheBucket.fromEncodedName(encoded));
    }

    @Test
    void bucketNameRoundTripsForHostPortCjkAndDotSaveNames() {
        assertBucketRoundTrips(new CacheBucket(HOST_PORT, DIM));
        assertBucketRoundTrips(new CacheBucket(CJK_SAVE, DIM));
        assertBucketRoundTrips(new CacheBucket("New World .", "minecraft:the_nether"));
    }

    @Test
    void bucketsDifferWhenAnyFieldDiffers() {
        assertNotEquals(new CacheBucket(HOST_PORT, DIM),
                new CacheBucket("127.0.0.1:25566", DIM));
        assertNotEquals(new CacheBucket(HOST_PORT, DIM),
                new CacheBucket(HOST_PORT, "minecraft:the_nether"));
    }

    @Test
    void decodeRejectsMalformedEscapes() {
        assertThrows(IllegalArgumentException.class, () -> CacheBucket.decodeName("%zz"));
        assertThrows(IllegalArgumentException.class, () -> CacheBucket.decodeName("abc%"));
        assertThrows(IllegalArgumentException.class, () -> CacheBucket.decodeName("abc%2"));
    }

    @Test
    void fromEncodedNameRejectsASeparatorlessName() {
        assertThrows(IllegalArgumentException.class,
                () -> CacheBucket.fromEncodedName("no-separator-here"));
    }

    private static void assertBucketRoundTrips(CacheBucket bucket) {
        CacheBucket decoded = CacheBucket.fromEncodedName(bucket.encodedName());
        assertEquals(bucket, decoded);
        assertEquals(bucket.sourceId(), decoded.sourceId());
        assertEquals(bucket.dimensionId(), decoded.dimensionId());
    }
}
