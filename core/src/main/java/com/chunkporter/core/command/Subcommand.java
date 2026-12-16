package com.chunkporter.core.command;

/**
 * The five /chunkporter subcommands. The token is what the user types;
 * lookup is exact and case-sensitive (Minecraft commands are lowercase).
 */
public enum Subcommand {

    EXPORT("export"),
    CACHE("cache"),
    INFO("info"),
    IMPORT("import"),
    PREFLIGHT("preflight");

    private final String token;

    Subcommand(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    /**
     * @return the subcommand for the given token, or {@code null} if unknown
     */
    public static Subcommand byToken(String token) {
        for (Subcommand subcommand : values()) {
            if (subcommand.token.equals(token)) {
                return subcommand;
            }
        }
        return null;
    }
}
