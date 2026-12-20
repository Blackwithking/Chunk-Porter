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

    /** One-line error message followed by the full usage block. */
    static void printError(String messageKey, String detail) {
        line(UsageText.message(messageKey, detail));
        for (String usageLine : UsageText.usageLines()) {
            line(usageLine);
        }
    }
}
