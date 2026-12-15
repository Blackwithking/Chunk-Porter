package com.chunkporter.core.cport;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CportAtomicWriteTest {

    @Test
    void overwritingAnExistingFileLeavesAReadableFileAndNoTmpLeftover(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("container.cport");
        CportContainer first = CportTestFixtures.sampleContainer();
        CportWriter.write(first, file);

        CportContainer second = new CportContainer(CportTestFixtures.radiusHeader());
        second.add(new ChunkEntry(10, -5, CportTestFixtures.canonicalChunk(10, -5)));
        CportWriter.write(second, file);

        CportContainer readBack = CportReader.read(file);
        assertEquals(second.header(), readBack.header());
        assertEquals(1, readBack.chunkCount());
        assertEquals(second.chunks(), readBack.chunks());
        assertFalse(hasTmpLeftover(dir), "no .tmp leftover may remain after a successful write");
    }

    @Test
    void sameContainerWrittenTwiceIsByteIdentical(@TempDir Path dir) throws Exception {
        Path a = dir.resolve("a.cport");
        Path b = dir.resolve("b.cport");
        CportContainer container = CportTestFixtures.sampleContainer();

        CportWriter.write(container, a);
        CportWriter.write(container, b);

        assertArrayEquals(Files.readAllBytes(a), Files.readAllBytes(b),
                "writing the same container twice must produce byte-identical files");
    }

    @Test
    void writeCreatesMissingParentDirectories(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("nested").resolve("deeper").resolve("container.cport");
        CportWriter.write(CportTestFixtures.sampleContainer(), file);
        assertEquals(3, CportReader.read(file).chunkCount());
    }

    private static boolean hasTmpLeftover(Path dir) throws Exception {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                if (entry.getFileName().toString().endsWith(".tmp")) {
                    return true;
                }
            }
        }
        return false;
    }
}
