package com.chunkporter.fabric.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Module metadata contract (Fabric 26.3): the checked-in {@code fabric.mod.json}
 * and {@code chunkporter.mixins.json} must reference classes and versions that
 * actually exist in this module, so a rename cannot silently break the mod
 * before the build even reaches the game. Parsed with regexes instead of a JSON
 * library to keep the module's test dependencies at zero.
 */
class FabricModuleMetadataTest {

    private static Path moduleFile(String... parts) {
        return Paths.get(System.getProperty("user.dir"), parts);
    }

    private static String readUtf8(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String extractString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertTrue(m.find(), "key \"" + key + "\" must be present");
        return m.group(1);
    }

    private static List<String> extractArray(String json, String key) {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
        assertTrue(m.find(), "array \"" + key + "\" must be present");
        for (String item : m.group(1).split(",")) {
            String value = item.trim().replaceAll("^\"|\"$", "");
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    private static boolean classExists(String fqcn) {
        return Files.exists(moduleFile("src", "main", "java", fqcn.replace('.', '/') + ".java"));
    }

    private static Path resourceFile(String name) {
        // Prefer the processed resource (placeholders expanded by processResources);
        // fall back to the source tree when tests run against raw sources.
        Path processed = moduleFile("build", "resources", "main", name);
        return Files.exists(processed) ? processed : moduleFile("src", "main", "resources", name);
    }

    @Test
    void entrypointClassesExist() throws IOException {
        String json = readUtf8(resourceFile("fabric.mod.json"));
        assertEquals("chunkporter", extractString(json, "id"));
        assertEquals("com.chunkporter.fabric.ChunkPorter",
                extractArray(json, "main").get(0));
        assertEquals("com.chunkporter.fabric.ChunkPorterClient",
                extractArray(json, "client").get(0));
        assertTrue(classExists("com.chunkporter.fabric.ChunkPorter"));
        assertTrue(classExists("com.chunkporter.fabric.ChunkPorterClient"));
    }

    @Test
    void minecraftAndJavaDependenciesTrack263() throws IOException {
        String json = readUtf8(resourceFile("fabric.mod.json"));
        assertEquals("~26.3", extractString(json, "minecraft"), "minecraft dependency must track 26.3");
        assertEquals(">=25", extractString(json, "java"), "26.x requires Java 25");
        assertEquals(">=0.20.1", extractString(json, "fabricloader"),
                "fabric loader dependency must be at least 0.20.1");
    }

    @Test
    void mixinClassesExist() throws IOException {
        String json = readUtf8(resourceFile("chunkporter.mixins.json"));
        String pkg = extractString(json, "package").replace('.', '/');
        assertEquals("com/chunkporter/fabric/mixin", pkg, "mixin package must be the fabric one");
        assertEquals("JAVA_25", extractString(json, "compatibilityLevel"), "26.x mixins need JAVA_25");
        List<String> mixins = extractArray(json, "client");
        assertEquals(4, mixins.size(), "the four client mixins must be declared");
        for (String name : mixins) {
            assertTrue(Files.exists(moduleFile("src", "main", "java", pkg, name + ".java")),
                    "mixin class must exist: " + name);
        }
    }
}
