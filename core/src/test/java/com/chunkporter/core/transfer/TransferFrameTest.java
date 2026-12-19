package com.chunkporter.core.transfer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TransferFrameTest {

    private static final String HASH =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    @Test
    void headerRoundtripsThroughTheWireForm() throws Exception {
        TransferFrame header = TransferFrame.header("a.cport", 3, 98_304L, HASH);

        TransferFrame decoded = TransferFrame.decode(header.encode());

        assertEquals(TransferFrame.Kind.HEADER, decoded.kind());
        assertEquals("a.cport", decoded.fileName());
        assertEquals(3, decoded.totalFrames());
        assertEquals(98_304L, decoded.totalBytes());
        assertEquals(HASH, decoded.sha256Hex());
        assertEquals(header, decoded);
    }

    @Test
    void dataRoundtripsThroughTheWireForm() throws Exception {
        byte[] payload = new byte[] {1, 2, 3, -4, 5};
        TransferFrame frame = TransferFrame.data(7, payload);

        TransferFrame decoded = TransferFrame.decode(frame.encode());

        assertEquals(TransferFrame.Kind.DATA, decoded.kind());
        assertEquals(7, decoded.index());
        assertArrayEquals(payload, decoded.payload());
        assertEquals(frame, decoded);
    }

    @Test
    void endRoundtripsThroughTheWireForm() throws Exception {
        TransferFrame frame = TransferFrame.end(12, HASH);

        TransferFrame decoded = TransferFrame.decode(frame.encode());

        assertEquals(TransferFrame.Kind.END, decoded.kind());
        assertEquals(12, decoded.frameCount());
        assertEquals(HASH, decoded.sha256Hex());
        assertEquals(frame, decoded);
    }

    @Test
    void wireOverheadIsExact() throws Exception {
        // HEADER: 1 kind + 4 nameLen + 4 frames + 8 bytes + 64 hash = 81, plus the name.
        assertEquals(81 + "a.cport".length(),
                TransferFrame.header("a.cport", 1, 1, HASH).encode().length);
        // DATA: 1 kind + 4 index + 4 payloadLen = 9, plus the payload.
        byte[] payload = new byte[100];
        assertEquals(9 + payload.length, TransferFrame.data(0, payload).encode().length);
        // END: 1 kind + 4 frameCount + 64 hash = 69.
        assertEquals(69, TransferFrame.end(1, HASH).encode().length);
    }

    @Test
    void dataFramesNeverExceedThirtyTwoKiB() throws Exception {
        byte[] maximum = new byte[TransferFrame.MAX_DATA_BYTES];
        assertEquals(TransferFrame.MAX_DATA_BYTES, TransferFrame.data(0, maximum).payload().length);

        TransferException oversize = assertThrows(TransferException.class,
                () -> TransferFrame.data(0, new byte[TransferFrame.MAX_DATA_BYTES + 1]));
        assertEquals(TransferException.Reason.OVERSIZE, oversize.reason());
    }

    @Test
    void emptyDataPayloadIsRejected() {
        TransferException failure = assertThrows(TransferException.class,
                () -> TransferFrame.data(0, new byte[0]));
        assertEquals(TransferException.Reason.INVALID_FRAME, failure.reason());
    }

    @Test
    void unsafeFileNamesAreRejected() {
        assertUnsafe("../evil.cport");
        assertUnsafe("a/b.cport");
        assertUnsafe("a\\b.cport");
        assertUnsafe(".hidden.cport");
        assertUnsafe("name.txt");
        assertUnsafe("");
    }

    @Test
    void hashMustBeSixtyFourHexCharacters() {
        assertThrows(TransferException.class,
                () -> TransferFrame.header("a.cport", 1, 1, "xyz"));
        assertThrows(TransferException.class,
                () -> TransferFrame.end(1, HASH.substring(1)));
    }

    @Test
    void impossibleFrameCountIsRejected() {
        // 70,000 bytes cannot fit in one 32 KiB data frame.
        TransferException failure = assertThrows(TransferException.class,
                () -> TransferFrame.header("a.cport", 1, 70_000L, HASH));
        assertEquals(TransferException.Reason.INVALID_HEADER, failure.reason());
    }

    @Test
    void forgedOversizeWireFrameIsRejected() {
        // A hand-built frame larger than the maximum encoded size never allocates.
        byte[] forged = new byte[TransferFrame.MAX_ENCODED_BYTES + 1];
        forged[0] = 1; // DATA

        TransferException failure = assertThrows(TransferException.class,
                () -> TransferFrame.decode(forged));
        assertEquals(TransferException.Reason.OVERSIZE, failure.reason());
    }

    @Test
    void unknownKindIsRejected() {
        TransferException failure = assertThrows(TransferException.class,
                () -> TransferFrame.decode(new byte[] {9, 0, 0, 0, 0}));
        assertEquals(TransferException.Reason.INVALID_FRAME, failure.reason());
    }

    @Test
    void wireSizeMatchesTheEncodedLength() throws Exception {
        TransferFrame header = TransferFrame.header("longer-name.cport", 2, 40_000L, HASH);
        assertEquals(header.encode().length, header.wireSize());
        assertEquals(81 + "longer-name.cport".length(), header.wireSize());
    }

    private static void assertUnsafe(String name) {
        TransferException failure = assertThrows(TransferException.class,
                () -> TransferFrame.header(name, 1, 1, HASH));
        assertEquals(TransferException.Reason.INVALID_HEADER, failure.reason());
    }
}
