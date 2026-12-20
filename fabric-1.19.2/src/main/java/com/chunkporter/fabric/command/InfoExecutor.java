package com.chunkporter.fabric.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until the info subcommand (T11) lands. */
final class InfoExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        ChatFeedback.line("[Chunk Porter] info is not available yet"
                + " - implemented in T11.");
    }
}
