package com.chunkporter.core.transfer;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Offline proof that the framed protocol + assembler + part lifecycle carry a
 * real ~1 MiB file end to end, and that a killed transfer leaves no final file
 * and is removed by startup cleanup. Each test also writes its QA evidence into
 * {@code qa/T16/} of the workspace.
 */
class TransferOfflineProofTest {

    private static final String FILE_NAME = "offline-proof.cport";

    @Test
    void oneMegabyteStreamsAndTheSha256Matches(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[1024 * 1024 + 123];
        new Random(20260416L).nextBytes(payload);

        Path source = dir.resolve("source.cport");
        Files.write(source, payload);
        String sourceHash = TransferHash.hex(source);

        List<TransferFrame> frames = TransferFixtures.frames(FILE_NAME, payload);
        Path exports = dir.resolve("exports");
        Path part = PartFileLifecycle.partFile(exports, FILE_NAME, 1L);

        String assembledHash;
        long targetBytes;
        Path target;
        try (TransferAssembler assembler = new TransferAssembler(part)) {
            for (TransferFrame frame : frames) {
                assembler.accept(frame);
            }
            assertTrue(assembler.isComplete());
            TransferResult result = assembler.complete();
            assertEquals(sourceHash, result.sha256Hex());
            assertEquals(payload.length, result.byteSize());

            assembledHash = TransferHash.hex(assembler.partFile());
            assertEquals(sourceHash, assembledHash);
            assertArrayEquals(payload, Files.readAllBytes(assembler.partFile()));

            target = PartFileLifecycle.commit(assembler.partFile(),
                    PartFileLifecycle.targetFile(exports, result.fileName()));
            targetBytes = Files.size(target);
        }

        assertEquals(payload.length, targetBytes);
        assertEquals(sourceHash, TransferHash.hex(target));
        assertArrayEquals(payload, Files.readAllBytes(target));
        int partsLeft = countPartFiles(PartFileLifecycle.tmpDirectory(exports));
        assertEquals(0, partsLeft, "a committed transfer leaves no .part behind");

        String evidence = "T16 offline transfer proof (unit test)\n"
                + "=====================================\n"
                + "source file         : " + source + "\n"
                + "source SHA-256      : " + sourceHash + "\n"
                + "payload bytes       : " + payload.length + "\n"
                + "frames total        : " + frames.size() + "\n"
                + "  header frames     : 1\n"
                + "  data frames       : " + (frames.size() - 2) + "\n"
                + "  end frames        : 1\n"
                + "assembled SHA-256   : " + assembledHash + "\n"
                + "committed target    : " + target + "\n"
                + "target bytes        : " + targetBytes + "\n"
                + ".part files left    : " + partsLeft + "\n"
                + "SHA-256 equal       : true\n"
                + "RESULT: PASS\n";
        TransferFixtures.writeEvidence("T16", "hash-match.txt", evidence);
    }

    @Test
    void killedTransferLeavesNoFinalFileAndStartupCleanupRemovesThePart(@TempDir Path dir)
            throws Exception {
        Path source = dir.resolve("killed-source.cport");
        byte[] payload = new byte[300 * 1024];
        new Random(7L).nextBytes(payload);
        Files.write(source, payload);

        Path exports = dir.resolve("exports");
        Path part = PartFileLifecycle.partFile(exports, "killed.cport", 2L);
        Path target = PartFileLifecycle.targetFile(exports, "killed.cport");
        Path tmp = PartFileLifecycle.tmpDirectory(exports);

        List<TransferFrame> frames = TransferFixtures.frames("killed.cport", payload);
        TransferAssembler assembler = new TransferAssembler(part);
        try {
            // Header + only the first three data frames, then simulate a client
            // being killed: close the stream without the END frame.
            assembler.accept(frames.get(0));
            assembler.accept(frames.get(1));
            assembler.accept(frames.get(2));
            assembler.accept(frames.get(3));
        } finally {
            assembler.close();
        }

        assertTrue(Files.exists(part), "the interrupted transfer leaves its .part");
        assertFalse(Files.exists(target), "no final .cport exists before cleanup");
        int partsBefore = countPartFiles(tmp);
        assertEquals(1, partsBefore);

        int deleted = PartFileLifecycle.cleanupStaleParts(tmp, 0L);
        int partsAfter = countPartFiles(tmp);

        assertEquals(1, deleted);
        assertEquals(0, partsAfter);
        assertFalse(Files.exists(part), "startup cleanup removes the abandoned .part");
        assertFalse(Files.exists(target), "startup cleanup never fabricates a final file");

        String evidence = "T16 killed-transfer proof (unit test)\n"
                + "======================================\n"
                + "source file         : " + source + "\n"
                + "source SHA-256      : " + TransferHash.hex(source) + "\n"
                + "payload bytes       : " + payload.length + "\n"
                + "frames fed before kill: 4 (1 header + 3 data, no END)\n"
                + "part file (before)  : " + part + " (exists=" + true + ")\n"
                + "final target (before): " + target + " (exists=false)\n"
                + ".part files before  : " + partsBefore + "\n"
                + ".part files deleted : " + deleted + "\n"
                + ".part files after   : " + partsAfter + "\n"
                + "final target (after): exists=" + Files.exists(target) + "\n"
                + "RESULT: PASS - no partial .cport is exposed and no .part survives cleanup\n";
        TransferFixtures.writeEvidence("T16", "no-partial.txt", evidence);
    }

    private static int countPartFiles(Path tmpDir) throws Exception {
        if (!Files.isDirectory(tmpDir)) {
            return 0;
        }
        int count = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(tmpDir, "*.part")) {
            for (Path ignored : entries) {
                count++;
            }
        }
        return count;
    }
}
