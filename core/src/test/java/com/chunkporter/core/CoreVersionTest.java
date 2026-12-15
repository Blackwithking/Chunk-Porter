package com.chunkporter.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CoreVersionTest {

    @Test
    void versionMatchesModVersion() {
        assertEquals("1.0.0-alpha.1", CoreVersion.VERSION);
    }

    @Test
    void nameIsNotEmpty() {
        assertFalse(CoreVersion.NAME.isEmpty());
    }
}
