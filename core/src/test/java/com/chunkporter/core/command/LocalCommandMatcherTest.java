package com.chunkporter.core.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The matcher gates what the client may cancel: it must claim exactly the
 * {@code /chunkporter ...} lines (and nothing else), because everything it
 * claims is kept from reaching the server.
 */
class LocalCommandMatcherTest {

    @Test
    void matchesBareCommand() {
        assertTrue(LocalCommandMatcher.isChunkporterCommand("/chunkporter"));
    }

    @Test
    void matchesWithArgsAndFlags() {
        assertTrue(LocalCommandMatcher.isChunkporterCommand(
                "/chunkporter cache info"));
        assertTrue(LocalCommandMatcher.isChunkporterCommand(
                "/chunkporter export --radius 4 --strict"));
    }

    @Test
    void matchesSurroundingWhitespace() {
        assertTrue(LocalCommandMatcher.isChunkporterCommand(
                "   /chunkporter cache info   "));
    }

    @Test
    void rejectsChunkporterx() {
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "/chunkporterx"));
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "/chunkporterx cache info"));
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "/chunkporter2"));
    }

    @Test
    void rejectsOtherCommands() {
        assertFalse(LocalCommandMatcher.isChunkporterCommand("/help"));
        assertFalse(LocalCommandMatcher.isChunkporterCommand("/tp 1 2 3"));
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "/Chunkporter cache info"));
    }

    @Test
    void rejectsSlashlessMentions() {
        // Plain chat mentioning the name must never be cancelled.
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "chunkporter cache info"));
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "I love chunkporter"));
    }

    @Test
    void rejectsSpaceAfterSlash() {
        // "/ chunkporter" is not our command form; it passes through.
        assertFalse(LocalCommandMatcher.isChunkporterCommand(
                "/ chunkporter cache info"));
    }

    @Test
    void rejectsEmptyAndNull() {
        assertFalse(LocalCommandMatcher.isChunkporterCommand(""));
        assertFalse(LocalCommandMatcher.isChunkporterCommand("   "));
        assertFalse(LocalCommandMatcher.isChunkporterCommand(null));
        assertFalse(LocalCommandMatcher.isChunkporterCommand("/"));
    }
}
