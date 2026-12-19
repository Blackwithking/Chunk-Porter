package com.chunkporter.forge.command;

import com.chunkporter.core.command.UsageText;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Chat HUD output for the client-local command. Each usage line is added
 * as its own message because the chat renderer does not split embedded
 * newlines.
 */
final class ChatFeedback {

    private ChatFeedback() {
    }

    static void line(String text) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.literal(text));
    }

    /** One yellow chat line; used for non-blocking warnings (never refusals). */
    static void warning(String text) {
        Minecraft.getInstance().gui.getChat().addMessage(
                Component.literal(text).withStyle(ChatFormatting.YELLOW));
    }

    /**
     * Guards executors that need a live level/player: outside a world it prints
     * the standard refusal line and returns {@code false}, so the caller returns
     * without throwing. {@code info} and {@code cache} stay usable outside a
     * world and must not call this.
     */
    static boolean requireWorld() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            line("[Chunk Porter] you must be inside a world to run this command");
            return false;
        }
        return true;
    }

    /** One-line error message followed by the full usage block. */
    static void printError(String messageKey, String detail) {
        line(UsageText.message(messageKey, detail));
        for (String usageLine : UsageText.usageLines()) {
            line(usageLine);
        }
    }
}
