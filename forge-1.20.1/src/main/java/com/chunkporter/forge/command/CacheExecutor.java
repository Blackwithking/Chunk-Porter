package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until the recording cache (T5) lands. */
final class CacheExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        ChatFeedback.line("[Chunk Porter] cache is not available yet"
                + " - implemented in T5.");
    }
}
