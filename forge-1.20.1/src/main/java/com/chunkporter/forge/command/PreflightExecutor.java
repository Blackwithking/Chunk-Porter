package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;

/** Stub until container capture (T6) and the export pipeline (T10) land. */
final class PreflightExecutor implements SubcommandExecutor {

    @Override
    public void execute(CommandLine command) {
        ChatFeedback.line("commands.chunkporter.preflight.unavailable");
    }
}
