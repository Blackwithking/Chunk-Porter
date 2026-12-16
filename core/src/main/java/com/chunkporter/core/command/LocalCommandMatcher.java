package com.chunkporter.core.command;

/**
 * Decides whether a chat line is a Chunk Porter command. Conservative by
 * design: the line must start with {@code /chunkporter} as a whole word
 * (after optional surrounding whitespace), so {@code /chunkporterx} and a
 * plain mention of "chunkporter" in chat are never claimed.
 *
 * <p>The matcher gates cancellation: only lines accepted here may be kept
 * from reaching the server.</p>
 */
public final class LocalCommandMatcher {

    private LocalCommandMatcher() {
    }

    public static boolean isChunkporterCommand(String message) {
        if (message == null) {
            return false;
        }
        String trimmed = message.trim();
        if (!trimmed.startsWith("/")) {
            return false;
        }
        String rest = trimmed.substring(1);
        String name = CommandParser.COMMAND_NAME;
        if (!rest.startsWith(name)) {
            return false;
        }
        return rest.length() == name.length()
                || Character.isWhitespace(rest.charAt(name.length()));
    }
}
