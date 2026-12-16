package com.chunkporter.core.command;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One parsed /chunkporter invocation. Immutable; produced only by a
 * successful {@link CommandParser#parse(String)}.
 *
 * <p>Flag keys are stored without the leading {@code --}. Boolean flags map
 * to an empty value list; value flags map to their exact token list (for
 * example {@code radius -> ["4"]}, {@code rect -> ["0","0","15","15"]}).</p>
 */
public final class CommandLine {

    private final String raw;
    private final String name;
    private final Subcommand subcommand;
    private final List<String> args;
    private final Map<String, List<String>> flags;

    CommandLine(String raw, String name, Subcommand subcommand,
                List<String> args, Map<String, List<String>> flags) {
        this.raw = raw;
        this.name = name;
        this.subcommand = subcommand;
        this.args = Collections.unmodifiableList(args);
        Map<String, List<String>> copy = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> entry : flags.entrySet()) {
            copy.put(entry.getKey(),
                    Collections.unmodifiableList(entry.getValue()));
        }
        this.flags = Collections.unmodifiableMap(copy);
    }

    /** The input exactly as handed to the parser. */
    public String raw() {
        return raw;
    }

    /** Always {@code "chunkporter"} on a successful parse. */
    public String name() {
        return name;
    }

    public Subcommand subcommand() {
        return subcommand;
    }

    /** Positional tokens after the subcommand, in order. */
    public List<String> args() {
        return args;
    }

    public Map<String, List<String>> flags() {
        return flags;
    }

    public boolean hasFlag(String flag) {
        return flags.containsKey(flag);
    }

    /** @return the flag's values, or an empty list when absent */
    public List<String> flagValues(String flag) {
        List<String> values = flags.get(flag);
        return values == null ? Collections.<String>emptyList() : values;
    }

    @Override
    public String toString() {
        return "CommandLine{raw=" + raw + ", name=" + name
                + ", subcommand=" + subcommand + ", args=" + args
                + ", flags=" + flags + "}";
    }
}
