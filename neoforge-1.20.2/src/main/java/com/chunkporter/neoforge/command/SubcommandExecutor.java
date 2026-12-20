package com.chunkporter.neoforge.command;

import com.chunkporter.core.command.CommandLine;

/**
 * Runs one /chunkporter subcommand on the client. Implementations print
 * their result (or an honest stub line while the feature todo is still
 * pending) to the chat HUD; they never touch the network.
 */
public interface SubcommandExecutor {

    void execute(CommandLine command);
}
