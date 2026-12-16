package com.chunkporter.core.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class WorldNamingTest {

    private static final LocalDateTime STAMP = LocalDateTime.of(2026, 12, 16, 9, 5);

    @Test
    void generatedNameFollowsTheD21Shape() {
        assertEquals("chunk_porter My Server 120,-340 20261216-0905",
                WorldNaming.name("My Server", 120, -340, STAMP));
    }

    @Test
    void cjkSourceIsPreserved() {
        assertEquals("chunk_porter 生存服 0,0 20261216-0905",
                WorldNaming.name("生存服", 0, 0, STAMP));
    }

    @Test
    void windowsIllegalCharsBecomeUnderscores() {
        assertEquals("chunk_porter a_b_c_d_e_f_g_h_i 0,0 20261216-0905",
                WorldNaming.name("a:b?c*d\"e<f>g|h\\i", 0, 0, STAMP));
    }

    @Test
    void controlCharsBecomeUnderscores() {
        assertEquals("chunk_porter a_b 0,0 20261216-0905",
                WorldNaming.name("a\tb", 0, 0, STAMP));
        assertEquals("chunk_porter a_b 0,0 20261216-0905",
                WorldNaming.name("a\u0001b", 0, 0, STAMP));
    }

    @Test
    void blankSourceFallsBackToUnknown() {
        assertEquals("chunk_porter unknown 0,0 20261216-0905",
                WorldNaming.name(null, 0, 0, STAMP));
        assertEquals("chunk_porter unknown 0,0 20261216-0905",
                WorldNaming.name("   ", 0, 0, STAMP));
        assertEquals("chunk_porter unknown 0,0 20261216-0905",
                WorldNaming.name("...", 0, 0, STAMP));
    }

    @Test
    void longSourceIsCappedSoTheWholeNameStaysSafe() {
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            source.append('x');
        }
        String name = WorldNaming.name(source.toString(), 0, 0, STAMP);
        assertTrue(name.length() <= WorldNaming.MAX_NAME_CHARS, name);
        assertTrue(name.startsWith("chunk_porter " + repeat('x', WorldNaming.MAX_SOURCE_CHARS) + " 0,0 "),
                name);
    }

    @Test
    void sourceSegmentIsSanitised() {
        assertEquals("My_Server", WorldNaming.sourceSegment(" My:Server "));
        assertEquals("unknown", WorldNaming.sourceSegment(""));
    }

    @Test
    void freeNameIsReturnedUnchanged() {
        assertEquals("chunk_porter A 0,0 20261216-0905",
                WorldNaming.resolveClash(Collections.<String>emptyList(),
                        "chunk_porter A 0,0 20261216-0905"));
        assertEquals("chunk_porter A 0,0 20261216-0905",
                WorldNaming.resolveClash(Arrays.asList("other"), "chunk_porter A 0,0 20261216-0905"));
    }

    @Test
    void clashAppendsMinusTwo() {
        assertEquals("world-2", WorldNaming.resolveClash(Collections.singletonList("world"), "world"));
    }

    @Test
    void clashChainSkipsTakenSuffixes() {
        List<String> existing = Arrays.asList("world", "world-2", "world-4");
        assertEquals("world-3", WorldNaming.resolveClash(existing, "world"));
    }

    @Test
    void clashComparisonIsCaseInsensitive() {
        assertEquals("MyWorld-2",
                WorldNaming.resolveClash(Collections.singletonList("myworld"), "MyWorld"));
    }

    @Test
    void overrideKeepsTextButSanitisesAndTrims() {
        assertEquals("my_world", WorldNaming.override("  my:world. "));
        assertEquals("my_world", WorldNaming.override("my/world"));
    }

    @Test
    void overrideRejectsBlankValues() {
        assertThrows(IllegalArgumentException.class, () -> WorldNaming.override(null));
        assertThrows(IllegalArgumentException.class, () -> WorldNaming.override(""));
        assertThrows(IllegalArgumentException.class, () -> WorldNaming.override("   "));
        assertThrows(IllegalArgumentException.class, () -> WorldNaming.override("..."));
    }

    @Test
    void overrideIsCappedAtTheNameLimit() {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            value.append('a');
        }
        assertEquals(WorldNaming.MAX_NAME_CHARS, WorldNaming.override(value.toString()).length());
    }

    private static String repeat(char c, int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(c);
        }
        return out.toString();
    }
}
