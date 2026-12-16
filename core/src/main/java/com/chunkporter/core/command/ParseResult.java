package com.chunkporter.core.command;

/**
 * Outcome of {@link CommandParser#parse(String)}: either a
 * {@link Success} carrying the parsed {@link CommandLine}, or an
 * {@link Error} carrying a stable message key (see {@link UsageText})
 * plus an optional detail string that names the offending token.
 *
 * <p>Parsing never throws on user input; every malformed line becomes an
 * {@link Error}.</p>
 */
public abstract class ParseResult {

    ParseResult() {
    }

    public static Success success(CommandLine command) {
        return new Success(command);
    }

    public static Error error(String messageKey, String detail) {
        return new Error(messageKey, detail);
    }

    public static final class Success extends ParseResult {

        private final CommandLine command;

        private Success(CommandLine command) {
            this.command = command;
        }

        public CommandLine command() {
            return command;
        }
    }

    public static final class Error extends ParseResult {

        private final String messageKey;
        private final String detail;

        private Error(String messageKey, String detail) {
            this.messageKey = messageKey;
            this.detail = detail;
        }

        /** Stable key from {@link UsageText}; never null. */
        public String messageKey() {
            return messageKey;
        }

        /** Offending token or pre-rendered explanation; may be null. */
        public String detail() {
            return detail;
        }
    }
}
