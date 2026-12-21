package com.chunkporter.legacy7;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

/**
 * Client command for the 1.7.10 target, registered through Forge's
 * {@code ClientCommandHandler} (1.7.10 has no client command event; the handler
 * seam is the era equivalent of 1.12.2's {@code ClientChatEvent} and never
 * reaches the server because client commands are processed before the chat send).
 *
 * <p>Grammar is the core parser's ({@code /chunkporter export --radius <r> |
 * --rect <x1> <z1> <x2> <z2> [--name <n>]} / {@code /chunkporter import <file>
 * [--name <n>]}), identical to 1.20.1.</p>
 */
public final class ChunkPorterCommand extends CommandBase {

    @Override
    public String getCommandName() {
        return "chunkporter";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <n>] "
                + "| /chunkporter import <file> [--name <n>]";
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        StringBuilder message = new StringBuilder("/chunkporter");
        for (String arg : args) {
            message.append(' ').append(arg);
        }
        try {
            ChunkPorterMod.handleCommand(message.toString());
        } catch (Exception e) {
            ChunkPorterMod.feedback(net.minecraft.util.EnumChatFormatting.RED
                    + "[Chunk Porter] command failed: " + e);
            ChunkPorterMod.LOG.error("command failed", e);
        }
    }
}
