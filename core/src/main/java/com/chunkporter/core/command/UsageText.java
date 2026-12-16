package com.chunkporter.core.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stable message keys and the English fallback text for every parse error,
 * plus the usage block. Keys are the contract for later i18n (T19 swaps the
 * English fallback for zh_cn/en_us lang entries without touching the
 * parser); the strings here are the v1 English fallback.
 */
public final class UsageText {

    public static final String KEY_EMPTY = "error.empty";
    public static final String KEY_NOT_CHUNKPORTER = "error.not_chunkporter";
    public static final String KEY_MISSING_SUBCOMMAND = "error.missing_subcommand";
    public static final String KEY_UNKNOWN_SUBCOMMAND = "error.unknown_subcommand";
    public static final String KEY_UNKNOWN_FLAG = "error.unknown_flag";
    public static final String KEY_FLAG_ARITY = "error.flag_arity";
    public static final String KEY_NOT_INTEGER = "error.not_integer";
    public static final String KEY_FLAG_CONFLICT = "error.flag_conflict";

    private UsageText() {
    }

    /**
     * English fallback for a message key. Single line; callers print
     * {@link #usageLines()} after errors.
     *
     * @param detail token or pre-rendered explanation, may be null
     */
    public static String message(String messageKey, String detail) {
        if (KEY_EMPTY.equals(messageKey)) {
            return "Nothing to parse - type /chunkporter <subcommand>.";
        }
        if (KEY_NOT_CHUNKPORTER.equals(messageKey)) {
            return "Not a Chunk Porter command: " + detail;
        }
        if (KEY_MISSING_SUBCOMMAND.equals(messageKey)) {
            return "Missing subcommand.";
        }
        if (KEY_UNKNOWN_SUBCOMMAND.equals(messageKey)) {
            return "Unknown subcommand '" + detail + "'.";
        }
        if (KEY_UNKNOWN_FLAG.equals(messageKey)) {
            return "Unknown flag '" + detail + "'.";
        }
        if (KEY_FLAG_CONFLICT.equals(messageKey)) {
            return detail;
        }
        if (KEY_FLAG_ARITY.equals(messageKey) || KEY_NOT_INTEGER.equals(messageKey)) {
            return detail;
        }
        return detail == null ? messageKey : messageKey + ": " + detail;
    }

    /**
     * The usage block, one chat-safe line per entry (no embedded newlines).
     */
    public static List<String> usageLines() {
        List<String> lines = new ArrayList<String>();
        lines.add("Usage: /chunkporter <subcommand> [args] [flags]"
                + "  (client-local; never sent to the server)");
        lines.add("  export --radius <r> | --rect <x1> <z1> <x2> <z2>"
                + " [--name <name>] [--strict]");
        lines.add("  cache info | cache clear");
        lines.add("  info <file>");
        lines.add("  import <file> [--into-current] [--at <x> <z> | --to-origin]"
                + " [--name <name>]");
        lines.add("  preflight --radius <r> | --rect <x1> <z1> <x2> <z2> [--strict]");
        lines.add("Note: no tab completion in v1; see docs/commands.md.");
        return Collections.unmodifiableList(lines);
    }
}
