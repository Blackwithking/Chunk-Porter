package com.chunkporter.core.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hand-rolled parser for /chunkporter input. Never throws: every malformed
 * line becomes {@link ParseResult.Error} with a stable {@link UsageText}
 * message key.
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>optional single leading {@code /}; surrounding whitespace ignored</li>
 *   <li>first token must equal {@link #COMMAND_NAME} exactly</li>
 *   <li>missing subcommand - usage error; unknown subcommand - error naming
 *       the token; unknown flag - error naming the flag</li>
 *   <li>{@code --rect} consumes exactly 4 integers, {@code --at} 2,
 *       {@code --name}/{@code --radius} 1 value, boolean flags 0</li>
 *   <li>{@code --at} together with {@code --to-origin} is a conflict error
 *       (T14 relies on this exact behaviour)</li>
 * </ul>
 */
public final class CommandParser {

    public static final String COMMAND_NAME = "chunkporter";

    private CommandParser() {
    }

    public static ParseResult parse(String input) {
        if (input == null) {
            return ParseResult.error(UsageText.KEY_EMPTY, null);
        }
        String line = input.trim();
        if (line.startsWith("/")) {
            line = line.substring(1);
        }
        if (line.isEmpty()) {
            return ParseResult.error(UsageText.KEY_EMPTY, null);
        }
        String[] tokens = line.split("\\s+");
        if (!COMMAND_NAME.equals(tokens[0])) {
            return ParseResult.error(UsageText.KEY_NOT_CHUNKPORTER, tokens[0]);
        }
        if (tokens.length == 1) {
            return ParseResult.error(UsageText.KEY_MISSING_SUBCOMMAND, null);
        }
        Subcommand subcommand = Subcommand.byToken(tokens[1]);
        if (subcommand == null) {
            return ParseResult.error(UsageText.KEY_UNKNOWN_SUBCOMMAND, tokens[1]);
        }

        List<String> args = new ArrayList<String>();
        Map<String, List<String>> flags = new LinkedHashMap<String, List<String>>();
        int i = 2;
        while (i < tokens.length) {
            String token = tokens[i];
            if (!token.startsWith("--")) {
                args.add(token);
                i++;
                continue;
            }
            String flag = token.substring(2);
            if (flag.isEmpty() || !CommandSpec.allows(subcommand, flag)) {
                return ParseResult.error(UsageText.KEY_UNKNOWN_FLAG, token);
            }
            int arity = CommandSpec.arity(flag);
            if (arity == 0) {
                flags.put(flag, Collections.<String>emptyList());
                i++;
                continue;
            }
            List<String> values = new ArrayList<String>();
            int j = i + 1;
            while (values.size() < arity && j < tokens.length
                    && !tokens[j].startsWith("--")) {
                values.add(tokens[j]);
                j++;
            }
            if (values.size() < arity) {
                String unit;
                if (CommandSpec.takesIntegers(flag)) {
                    unit = arity == 1 ? " integer" : " integers";
                } else {
                    unit = arity == 1 ? " value" : " values";
                }
                return ParseResult.error(UsageText.KEY_FLAG_ARITY,
                        "--" + flag + " expects " + arity + unit
                                + ", got " + values.size());
            }
            if (CommandSpec.takesIntegers(flag)) {
                for (String value : values) {
                    if (!isInteger(value)) {
                        return ParseResult.error(UsageText.KEY_NOT_INTEGER,
                                "--" + flag + " value '" + value
                                        + "' is not an integer");
                    }
                }
            }
            flags.put(flag, values);
            i = j;
        }

        if (flags.containsKey("at") && flags.containsKey("to-origin")) {
            return ParseResult.error(UsageText.KEY_FLAG_CONFLICT,
                    "--at cannot be combined with --to-origin");
        }

        return ParseResult.success(
                new CommandLine(input, COMMAND_NAME, subcommand, args, flags));
    }

    private static boolean isInteger(String value) {
        try {
            Integer.parseInt(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
