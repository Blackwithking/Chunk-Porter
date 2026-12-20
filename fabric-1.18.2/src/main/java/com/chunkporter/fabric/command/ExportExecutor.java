package com.chunkporter.fabric.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until the export pipeline (T10) lands. */
final class ExportExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        if (!ChatFeedback.requireWorld()) {
            return;
        }
        ChatFeedback.line("[Chunk Porter] export is not available yet"
                + " - implemented in T10.");
    }
}
