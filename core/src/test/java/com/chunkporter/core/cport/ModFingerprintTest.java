package com.chunkporter.core.cport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModFingerprintTest {

    @Test
    void fingerprintIsOrderIndependent() {
        List<String> mods = Arrays.asList("chunkporter@1.0.0-alpha.1", "jei@15.2.0.27", "ae2@12.9.4");
        List<String> shuffled = Arrays.asList("ae2@12.9.4", "chunkporter@1.0.0-alpha.1", "jei@15.2.0.27");
        assertEquals(ModFingerprint.of(mods), ModFingerprint.of(shuffled));
    }

    @Test
    void fingerprintChangesWhenAModVersionChanges() {
        assertNotEquals(ModFingerprint.of(Arrays.asList("jei@15.2.0.27")),
                ModFingerprint.of(Arrays.asList("jei@15.3.0.29")));
    }

    @Test
    void fingerprintChangesWhenAModIsAdded() {
        assertNotEquals(ModFingerprint.of(Arrays.asList("jei@15.2.0.27")),
                ModFingerprint.of(Arrays.asList("jei@15.2.0.27", "ae2@12.9.4")));
    }

    @Test
    void fingerprintIs64LowercaseHexChars() {
        String fingerprint = ModFingerprint.of(Arrays.asList("chunkporter@1.0.0-alpha.1"));
        assertTrue(fingerprint.matches("[0-9a-f]{64}"),
                "expected 64 lowercase hex chars, got: " + fingerprint);
    }

    @Test
    void duplicatesArePreservedAndChangeTheHash() {
        assertNotEquals(ModFingerprint.of(Arrays.asList("a@1", "a@1")),
                ModFingerprint.of(Arrays.asList("a@1")));
    }

    @Test
    void emptyModListHashesTheEmptyString() {
        // Documented behavior for a vanilla export: SHA-256 of the empty string.
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                ModFingerprint.of(new ArrayList<String>()));
    }

    @Test
    void emptyEntryIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ModFingerprint.of(Arrays.asList("")));
    }
}
