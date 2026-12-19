package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;

/** Lists unsynced containers in the range; the scan itself lands with T6/T10. */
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
