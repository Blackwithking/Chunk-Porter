package com.chunkporter.core.command;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Grammar facts the parser enforces: which flags each subcommand accepts and
 * how many values each flag consumes. Flag names are stored without the
 * leading {@code --}.
 */
public final class CommandSpec {

    /** Values a flag consumes: 0 = boolean switch, n = exactly n tokens. */
    private static final Map<String, Integer> ARITIES;

    /** Flags each subcommand accepts; everything else is an unknown-flag error. */
    private static final Map<Subcommand, Set<String>> ALLOWED;

    static {
        Map<String, Integer> arities = new LinkedHashMap<String, Integer>();
        arities.put("rect", 4);
        arities.put("at", 2);
        arities.put("name", 1);
        arities.put("radius", 1);
        arities.put("strict", 0);
        arities.put("to-origin", 0);
        arities.put("into-current", 0);
        ARITIES = Collections.unmodifiableMap(arities);

        Map<Subcommand, Set<String>> allowed = new EnumMap<Subcommand, Set<String>>(Subcommand.class);
        allowed.put(Subcommand.EXPORT, setOf("rect", "radius", "name", "strict"));
        allowed.put(Subcommand.CACHE, Collections.<String>emptySet());
        allowed.put(Subcommand.INFO, Collections.<String>emptySet());
        allowed.put(Subcommand.IMPORT, setOf("into-current", "at", "to-origin", "name"));
        allowed.put(Subcommand.PREFLIGHT, setOf("rect", "radius", "strict"));
        ALLOWED = Collections.unmodifiableMap(allowed);
    }

    private CommandSpec() {
    }

    public static boolean allows(Subcommand subcommand, String flag) {
        return ALLOWED.get(subcommand).contains(flag);
    }

    /**
     * @return how many values the flag consumes, or {@code -1} if the flag
     *         name is not part of the grammar at all
     */
    public static int arity(String flag) {
        Integer arity = ARITIES.get(flag);
        return arity == null ? -1 : arity.intValue();
    }

    /**
     * @return true if the flag's values must parse as integers
     *         ({@code --rect}, {@code --at}, {@code --radius})
     */
    public static boolean takesIntegers(String flag) {
        return "rect".equals(flag) || "at".equals(flag) || "radius".equals(flag);
    }

    public static Set<String> flagsOf(Subcommand subcommand) {
        return ALLOWED.get(subcommand);
    }

    private static Set<String> setOf(String... flags) {
        Set<String> set = new LinkedHashSet<String>();
        Collections.addAll(set, flags);
        return Collections.unmodifiableSet(set);
    }
}
