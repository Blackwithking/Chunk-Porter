package com.chunkporter.fabric.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until container capture (T6) and the export pipeline (T10) land. */
final class PreflightExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        if (!ChatFeedback.requireWorld()) {
            return;
        }
        ChatFeedback.line("[Chunk Porter] preflight is not available yet"
                + " - implemented in T6/T10.");
    }
}
