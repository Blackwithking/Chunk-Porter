package com.chunkporter.core.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Manifest persistence: atomic writes, strict parsing, and corrupt-file behaviour.
 */
class CacheManifestTest {

    // "\u6211\u7684\u4e16\u754c\u5b58\u6863" is a CJK save name.
    private static final String CJK_SAVE = "\u6211\u7684\u4e16\u754c\u5b58\u6863";

    @TempDir
    Path dir;

    @Test
    void recordSaveLoadRoundTripsIncludingHostPortAndCjkNames() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        String hostPortKey = new CacheBucket("127.0.0.1:25565", "minecraft:overworld").encodedName();
        String cjkKey = new CacheBucket(CJK_SAVE, "minecraft:overworld").encodedName();
        manifest.record(hostPortKey, "127.0.0.1:25565", "minecraft:overworld", 1000L);
        manifest.record(cjkKey, CJK_SAVE, "minecraft:overworld", 2000L);
        manifest.save();

        CacheManifest reloaded = new CacheManifest(dir);
        reloaded.load();
        Map<String, CacheManifest.Entry> entries = reloaded.entries();

        assertEquals(2, entries.size());
        assertEquals(new CacheManifest.Entry("127.0.0.1:25565", "minecraft:overworld", 1000L),
                entries.get(hostPortKey));
        assertEquals(new CacheManifest.Entry(CJK_SAVE, "minecraft:overworld", 2000L),
                entries.get(cjkKey));
    }

    @Test
    void quotesAndBackslashesInSourceIdsSurviveTheRoundTrip() throws IOException {
        String tricky = "wor\"ld\\name";
        CacheManifest manifest = new CacheManifest(dir);
        manifest.record("encoded", tricky, "minecraft:overworld", 5L);
        manifest.save();

        CacheManifest reloaded = new CacheManifest(dir);
        reloaded.load();

        assertEquals(tricky, reloaded.entries().get("encoded").sourceId());
    }

    @Test
    void reRecordingUpdatesLastWriteMillisInPlace() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        manifest.record("encoded", "src", "minecraft:overworld", 1000L);
        manifest.record("encoded", "src", "minecraft:overworld", 3000L);
        manifest.save();
        manifest.load();

        assertEquals(1, manifest.entries().size());
        assertEquals(3000L, manifest.entries().get("encoded").lastWriteMillis());
    }

    @Test
    void removeAndClearDropEntries() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        manifest.record("a", "src", "minecraft:overworld", 1L);
        manifest.record("b", "src", "minecraft:overworld", 2L);
        manifest.remove("a");
        assertEquals(1, manifest.entries().size());
        manifest.clear();
        assertEquals(0, manifest.entries().size());
    }

    @Test
    void missingFileIsNotAnError() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        manifest.load();
        assertEquals(0, manifest.entries().size());
    }

    @Test
    void corruptManifestIsRefusedAsIOExceptionAndLeavesEntriesEmpty() throws IOException {
        Files.write(dir.resolve("manifest.json"),
                "{not json at all".getBytes(StandardCharsets.UTF_8));
        CacheManifest manifest = new CacheManifest(dir);

        assertThrows(IOException.class, manifest::load);
        assertEquals(0, manifest.entries().size());
    }

    @Test
    void truncatedManifestIsRefused() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        manifest.record("encoded", "127.0.0.1:25565", "minecraft:overworld", 1L);
        manifest.save();
        Path file = dir.resolve("manifest.json");
        byte[] full = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(full, full.length / 2));

        assertThrows(IOException.class, manifest::load);
        assertEquals(0, manifest.entries().size());
    }

    @Test
    void saveIsAtomicAndLeavesNoTmpLeftover() throws IOException {
        CacheManifest manifest = new CacheManifest(dir);
        manifest.record("encoded", "src", "minecraft:overworld", 1L);
        manifest.save();
        manifest.record("encoded2", "src", "minecraft:overworld", 2L);
        manifest.save();

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                assertFalse(entry.getFileName().toString().endsWith(".tmp"),
                        "no .tmp leftover after save: " + entry);
            }
        }
        assertTrue(Files.isRegularFile(dir.resolve("manifest.json")));
    }
}
