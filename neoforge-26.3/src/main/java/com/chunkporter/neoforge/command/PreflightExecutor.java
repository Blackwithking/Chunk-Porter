package com.chunkporter.neoforge.command;

import com.chunkporter.core.command.CommandLine;

/** Lists unsynced containers in the range; the scan itself lands with T6/T10. */
final class PreflightExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        if (!ChatFeedback.requireWorld()) {
            return;
        }
        ChatFeedback.line("commands.chunkporter.preflight.unavailable");
    }
}
