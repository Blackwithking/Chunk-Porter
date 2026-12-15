package com.chunkporter.core.cport;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every corruption case must be rejected with a {@link CportFormatException}
 * naming the violation — never a silent partial read. Each case prints the
 * rejection message, which is captured as QA evidence.
 */
class CportCorruptionTest {

    @TempDir
    Path dir;

    @Test
    void truncatedGzipFileIsRejected() throws Exception {
        Path valid = dir.resolve("valid.cport");
        CportWriter.write(CportTestFixtures.sampleContainer(), valid);
        byte[] all = Files.readAllBytes(valid);
        int keep = (int) Math.ceil(all.length * 0.6);

        Path truncated = dir.resolve("truncated.cport");
        Files.write(truncated, Arrays.copyOf(all, keep));

        assertRejected(truncated, "truncated", "corrupt compressed");
    }

    @Test
    void nonGzipBytesAreRejected() throws Exception {
        Path file = dir.resolve("plain.cport");
        Files.write(file, "this is definitely not a gzip stream, no sir".getBytes(StandardCharsets.UTF_8));
        assertRejected(file, "gzip");
    }

    @Test
    void wrongRootNameIsRejected() throws Exception {
        Path file = dir.resolve("wrong-root.cport");
        CportTestFixtures.writeRaw(file, "NotCPort", CportTestFixtures.validRoot());
        assertRejected(file, "CPort");
    }

    @Test
    void wrongFormatVersionIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.put("FormatVersion", new NbtInt(2));
        Path file = dir.resolve("version2.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "FormatVersion 2");
    }

    @Test
    void missingChunksListIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.remove("Chunks");
        Path file = dir.resolve("no-chunks.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "Chunks");
    }

    @Test
    void chunkEntryMissingDataIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        NbtList chunks = new NbtList();
        NbtCompound entry = new NbtCompound();
        entry.put("X", new NbtInt(1));
        entry.put("Z", new NbtInt(2));
        chunks.add(entry);
        root.put("Chunks", chunks);

        Path file = dir.resolve("no-data.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "Data");
    }

    @Test
    void unknownRangeModeIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.put("RangeMode", new NbtString("circle"));
        Path file = dir.resolve("bad-range.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "RangeMode");
    }

    @Test
    void unknownCoordModeIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.put("CoordMode", new NbtString("relative"));
        Path file = dir.resolve("bad-coord.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "CoordMode");
    }

    @Test
    void missingRangeFieldIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.remove("Radius");
        Path file = dir.resolve("no-radius.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "Radius");
    }

    @Test
    void emptyRequiredHeaderStringIsRejected() throws Exception {
        NbtCompound root = CportTestFixtures.validRoot();
        root.put("SourceMC", new NbtString(""));
        Path file = dir.resolve("empty-mc.cport");
        CportTestFixtures.writeRaw(file, "CPort", root);
        assertRejected(file, "SourceMC");
    }

    /** Asserts the file is refused, printing the message (QA evidence); the
     * message must contain at least one of the expected fragments. */
    private static void assertRejected(Path file, String... expectedFragments) {
        CportFormatException e = assertThrows(CportFormatException.class, () -> CportReader.read(file));
        String message = e.getMessage();
        System.out.println("[corrupt] " + file.getFileName() + " -> " + message);

        boolean anyMatch = false;
        for (String fragment : expectedFragments) {
            if (message.toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT))) {
                anyMatch = true;
            }
        }
        assertTrue(anyMatch, "message should mention one of " + Arrays.toString(expectedFragments)
                + " but was: " + message);
    }
}
