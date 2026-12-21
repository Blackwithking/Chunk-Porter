package com.chunkporter.forge.command;

import net.minecraft.util.text.TextFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;

/**
 * Chat HUD output for the client-local command. Each line is added as its own
 * message because the chat renderer does not split embedded newlines.
 *
 * <p>Every user-facing line is a translatable key from
 * {@code assets/chunkporter/lang/{en_us,zh_cn}.json} (documented in
 * {@code docs/i18n-keys.md}); command syntax is language-neutral and shared
 * through the {@code chunkporter.syntax.*} keys.</p>
 */
final class ChatFeedback {

    /** The usage block, one chat-safe line per entry (mirrors core's UsageText). */
    private static final String[] USAGE_KEYS = {
            "commands.chunkporter.usage.header",
            "commands.chunkporter.usage.export",
            "commands.chunkporter.usage.cache",
            "commands.chunkporter.usage.info",
            "commands.chunkporter.usage.import",
            "commands.chunkporter.usage.preflight",
            "commands.chunkporter.usage.note",
    };

    private ChatFeedback() {
    }

    static void line(String key, Object... args) {
        Minecraft.getInstance().gui.getChat().addMessage(new TranslationTextComponent(key, args));
    }

    /** One yellow chat line; used for non-blocking warnings (never refusals). */
    static void warning(String key, Object... args) {
        Minecraft.getInstance().gui.getChat().addMessage(
                new TranslationTextComponent(key, args).withStyle(TextFormatting.YELLOW));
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
            line("commands.chunkporter.error.requires_world");
            return false;
        }
        return true;
    }

    /** One-line error message followed by the full usage block. */
    static void printError(String messageKey, String detail) {
        line(errorKey(messageKey), detail == null ? "" : detail);
        printUsageBlock();
    }

    /** The seven usage lines, as their own chat messages. */
    static void printUsageBlock() {
        for (String usageKey : USAGE_KEYS) {
            line(usageKey);
        }
    }

    /**
     * Maps a core parser message key ({@code error.*}) to its lang key
     * ({@code commands.chunkporter.error.*}). Unknown keys fall back to the key
     * itself so a new parser error surfaces instead of vanishing.
     */
    private static String errorKey(String messageKey) {
        if (messageKey == null) {
            return "commands.chunkporter.error.empty";
        }
        if (messageKey.startsWith("error.")) {
            return "commands.chunkporter." + messageKey;
        }
        return messageKey;
    }
}
