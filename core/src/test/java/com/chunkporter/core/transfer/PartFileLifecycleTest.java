package com.chunkporter.core.transfer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartFileLifecycleTest {

    @Test
    void partFilesLiveInTheTmpDirectoryWithATransferId(@TempDir Path dir) {
        Path exports = dir.resolve("exports");
        Path part = PartFileLifecycle.partFile(exports, "sample.cport", 0xABCDEFL);

        assertEquals(exports.resolve("tmp"), part.getParent());
        assertEquals("sample.cport." + Long.toUnsignedString(0xABCDEFL) + ".part", part.getFileName().toString());
        assertEquals(exports.resolve("sample.cport"),
                PartFileLifecycle.targetFile(exports, "sample.cport"));
    }

    @Test
    void unsafeNamesAreRejectedByTheLifecycleToo(@TempDir Path dir) {
        assertThrows(IllegalArgumentException.class,
                () -> PartFileLifecycle.partFile(dir, "../escape.cport", 1L));
        assertThrows(IllegalArgumentException.class,
                () -> PartFileLifecycle.targetFile(dir, "C:\\escape.cport"));
        assertThrows(IllegalArgumentException.class,
                () -> PartFileLifecycle.targetFile(dir, "not-a-cport.txt"));
    }

    @Test
    void staleCleanupDeletesOnlyOldPartFiles(@TempDir Path dir) throws Exception {
        Path tmp = dir.resolve("tmp");
        Files.createDirectories(tmp);
        Path oldPart = Files.write(tmp.resolve("old.cport.1.part"),
                "old".getBytes(StandardCharsets.US_ASCII));
        Path newPart = Files.write(tmp.resolve("new.cport.2.part"),
                "new".getBytes(StandardCharsets.US_ASCII));
        Path oldOther = Files.write(tmp.resolve("notes.txt"),
                "keep".getBytes(StandardCharsets.US_ASCII));

        long now = System.currentTimeMillis();
        Files.setLastModifiedTime(oldPart, FileTime.fromMillis(now - 8L * 60L * 60L * 1000L));
        Files.setLastModifiedTime(oldOther, FileTime.fromMillis(now - 8L * 60L * 60L * 1000L));

        int deleted = PartFileLifecycle.cleanupStaleParts(tmp, PartFileLifecycle.DEFAULT_STALE_MILLIS);

        assertEquals(1, deleted);
        assertFalse(Files.exists(oldPart), "old part file is removed");
        assertTrue(Files.exists(newPart), "fresh part file is kept");
        assertTrue(Files.exists(oldOther), "non-part files are never touched");
    }

    @Test
    void cleanupWithZeroThresholdRemovesEveryPartFile(@TempDir Path dir) throws Exception {
        Path tmp = dir.resolve("tmp");
        Files.createDirectories(tmp);
        Path fresh = Files.write(tmp.resolve("fresh.cport.1.part"),
                "x".getBytes(StandardCharsets.US_ASCII));

        assertEquals(1, PartFileLifecycle.cleanupStaleParts(tmp, 0L));
        assertFalse(Files.exists(fresh));
        assertEquals(0, PartFileLifecycle.cleanupStaleParts(tmp, 0L),
                "cleanup is idempotent");
    }

    @Test
    void cleanupOnAMissingDirectoryIsANoOp(@TempDir Path dir) throws Exception {
        assertEquals(0, PartFileLifecycle.cleanupStaleParts(dir.resolve("never"), 0L));
    }

    @Test
    void cleanupRejectsANegativeThreshold(@TempDir Path dir) {
        assertThrows(IllegalArgumentException.class,
                () -> PartFileLifecycle.cleanupStaleParts(dir, -1L));
    }

    @Test
    void commitReplacesAnExistingFileAndRemovesThePart(@TempDir Path dir) throws Exception {
        Path exports = dir.resolve("exports");
        Files.createDirectories(exports);
        Path target = Files.write(exports.resolve("sample.cport"),
                "old".getBytes(StandardCharsets.US_ASCII));
        Path part = Files.write(dir.resolve("sample.cport.9.part"),
                "new".getBytes(StandardCharsets.US_ASCII));

        Path committed = PartFileLifecycle.commit(part, target);

        assertEquals(target, committed);
        assertArrayEquals("new".getBytes(StandardCharsets.US_ASCII), Files.readAllBytes(target));
        assertFalse(Files.exists(part), "the part file moved away");
    }

    @Test
    void commitCreatesTheExportsDirectory(@TempDir Path dir) throws Exception {
        Path part = Files.write(dir.resolve("new.cport.1.part"),
                "data".getBytes(StandardCharsets.US_ASCII));
        Path target = dir.resolve("nested").resolve("exports").resolve("new.cport");

        PartFileLifecycle.commit(part, target);

        assertTrue(Files.isRegularFile(target));
    }

    @Test
    void verifiedTransferCommitsToTheExportsDirectory(@TempDir Path dir) throws Exception {
        byte[] payload = "committed through the lifecycle".getBytes(StandardCharsets.US_ASCII);
        Path exports = dir.resolve("exports");
        Path part = PartFileLifecycle.partFile(exports, "commit.cport", 42L);
        Path target = PartFileLifecycle.targetFile(exports, "commit.cport");

        TransferAssembler assembler = new TransferAssembler(part);
        try {
            List<TransferFrame> frames = TransferFixtures.frames("commit.cport", payload);
            for (TransferFrame frame : frames) {
                assembler.accept(frame);
            }
            assembler.complete();
            PartFileLifecycle.commit(assembler.partFile(), target);
        } finally {
            assembler.close();
        }

        assertTrue(Files.isRegularFile(target));
        assertFalse(Files.exists(part));
        assertArrayEquals(payload, Files.readAllBytes(target));
    }

}
