package com.chunkporter.core.transfer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferAssemblerTest {

    private static final String FILE = "sample.cport";

    @Test
    void assemblyWritesTheAnnouncedFileAndVerifiesItsHash(@TempDir Path dir) throws Exception {
        byte[] payload = "chunkporter streaming payload".getBytes(StandardCharsets.US_ASCII);
        Path part = dir.resolve("tmp").resolve(FILE + ".1.part");

        TransferAssembler assembler = new TransferAssembler(part);
        try {
            List<TransferFrame> frames = TransferFixtures.frames(FILE, payload);
            assertFalse(assembler.isComplete(), "not complete before the end frame");
            for (TransferFrame frame : frames) {
                assembler.accept(frame);
            }
            assertTrue(assembler.isComplete());
            TransferResult result = assembler.complete();

            assertEquals(FILE, result.fileName());
            assertEquals(payload.length, result.byteSize());
            assertEquals(TransferHash.hex(payload), result.sha256Hex());
            assertArrayEquals(payload, Files.readAllBytes(part));
        } finally {
            assembler.close();
        }
    }

    @Test
    void outOfOrderFrameIsRejected(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[TransferFrame.MAX_DATA_BYTES * 2];
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 2, payload.length,
                    TransferHash.hex(payload)));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.data(1,
                            new byte[TransferFrame.MAX_DATA_BYTES])));
            assertEquals(TransferException.Reason.OUT_OF_ORDER, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void duplicateFrameIsRejected(@TempDir Path dir) throws Exception {
        byte[] payload = "duplicate".getBytes(StandardCharsets.US_ASCII);
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 1, payload.length,
                    TransferHash.hex(payload)));
            assembler.accept(TransferFrame.data(0, payload));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.data(0, payload)));
            assertEquals(TransferException.Reason.DUPLICATE, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void truncatedStreamNeverCompletes(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[TransferFrame.MAX_DATA_BYTES + 10];
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 2, payload.length,
                    TransferHash.hex(payload)));
            byte[] first = new byte[TransferFrame.MAX_DATA_BYTES];
            System.arraycopy(payload, 0, first, 0, first.length);
            assembler.accept(TransferFrame.data(0, first));

            assertFalse(assembler.isComplete());
            TransferException failure = assertThrows(TransferException.class,
                    assembler::complete);
            assertEquals(TransferException.Reason.TRUNCATED, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void endFrameWithAShortCountIsRejected(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[10];
        String hash = TransferHash.hex(payload);
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 2, payload.length, hash));
            assembler.accept(TransferFrame.data(0, new byte[5]));
            assembler.accept(TransferFrame.data(1, new byte[5]));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.end(1, hash)));
            assertEquals(TransferException.Reason.TRUNCATED, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void hashMismatchOnTheAssembledFileIsRejected(@TempDir Path dir) throws Exception {
        byte[] payload = "actual".getBytes(StandardCharsets.US_ASCII);
        String wrongHash = TransferHash.hex("expected".getBytes(StandardCharsets.US_ASCII));
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 1, payload.length, wrongHash));
            assembler.accept(TransferFrame.data(0, payload));

            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.end(1, wrongHash)));
            assertEquals(TransferException.Reason.HASH_MISMATCH, failure.reason());
            assertFalse(assembler.isComplete());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void endHashEchoThatDiffersFromTheHeaderIsRejected(@TempDir Path dir) throws Exception {
        byte[] payload = "echo".getBytes(StandardCharsets.US_ASCII);
        String hash = TransferHash.hex(payload);
        String other = TransferHash.hex("other".getBytes(StandardCharsets.US_ASCII));
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 1, payload.length, hash));
            assembler.accept(TransferFrame.data(0, payload));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.end(1, other)));
            assertEquals(TransferException.Reason.HASH_MISMATCH, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void payloadBeyondTheAnnouncedSizeIsRejected(@TempDir Path dir) throws Exception {
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 1, 4,
                    TransferHash.hex(new byte[] {1, 2, 3, 4})));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.data(0, new byte[5])));
            assertEquals(TransferException.Reason.OVERSIZE, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void extraDataFrameIsRejected(@TempDir Path dir) throws Exception {
        byte[] four = new byte[] {1, 2, 3, 4};
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            assembler.accept(TransferFrame.header(FILE, 1, four.length,
                    TransferHash.hex(four)));
            assembler.accept(TransferFrame.data(0, four));
            TransferException failure = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.data(1, new byte[] {5})));
            assertEquals(TransferException.Reason.OVERSIZE, failure.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void dataBeforeHeaderAndDuplicateHeaderAreRejected(@TempDir Path dir) throws Exception {
        TransferAssembler assembler = new TransferAssembler(dir.resolve("a.part"));
        try {
            TransferException beforeHeader = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.data(0, new byte[] {1})));
            assertEquals(TransferException.Reason.UNEXPECTED_FRAME, beforeHeader.reason());

            assembler.accept(TransferFrame.header(FILE, 1, 1,
                    TransferHash.hex(new byte[] {1})));
            TransferException duplicate = assertThrows(TransferException.class,
                    () -> assembler.accept(TransferFrame.header(FILE, 1, 1,
                            TransferHash.hex(new byte[] {1}))));
            assertEquals(TransferException.Reason.DUPLICATE, duplicate.reason());
        } finally {
            assembler.abort();
        }
    }

    @Test
    void abortDeletesThePartFile(@TempDir Path dir) throws Exception {
        Path part = dir.resolve("a.part");
        TransferAssembler assembler = new TransferAssembler(part);
        assembler.accept(TransferFrame.header(FILE, 1, 1,
                TransferHash.hex(new byte[] {1})));
        assertTrue(Files.exists(part));
        assembler.abort();
        assertFalse(Files.exists(part));
    }

    @Test
    void closeWithoutAbortKeepsThePartFileForCleanup(@TempDir Path dir) throws Exception {
        Path part = dir.resolve("a.part");
        TransferAssembler assembler = new TransferAssembler(part);
        try {
            assembler.accept(TransferFrame.header(FILE, 1, 1,
                    TransferHash.hex(new byte[] {1})));
        } finally {
            assembler.close();
        }
        assertTrue(Files.exists(part), "a crash simulation leaves the part for cleanup");
    }

}
