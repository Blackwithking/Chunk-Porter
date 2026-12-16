package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until the import engine (T13) and into-current flow (T14) land. */
final class ImportExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        ChatFeedback.line("[Chunk Porter] import is not available yet"
                + " - implemented in T13/T14.");
    }
}
