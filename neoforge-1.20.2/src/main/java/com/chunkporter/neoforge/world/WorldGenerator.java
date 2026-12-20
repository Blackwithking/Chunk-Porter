package com.chunkporter.neoforge.world;

import java.util.Locale;

/**
 * Overworld generator selectable for an imported world (config key
 * {@code worldGenerator} in {@code chunkporter-client.toml}).
 *
 * <p>Every import is a creative superflat-style world by default: the imported
 * chunks are the content, so terrain generation must stay out of the way.
 * {@link #THE_VOID} goes one step further (no layers at all) and {@link #NORMAL}
 * keeps vanilla terrain for people who want the chunks in a regular world.</p>
 */
public enum WorldGenerator {

    /** {@code minecraft:flat} with the vanilla classic-flat layers. */
    FLAT("minecraft:flat", "superflat"),

    /** {@code minecraft:flat} with the vanilla "The Void" preset (air only). */
    THE_VOID("minecraft:the_void", "void"),

    /** The normal noise-based overworld preset. */
    NORMAL("minecraft:normal", "normal");

    private final String id;
    private final String label;

    WorldGenerator(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** Registry-style id written in the config comment. */
    public String id() {
        return id;
    }

    /** Short human-readable name used in command feedback. */
    public String label() {
        return label;
    }

    /**
     * Parses a config value. Accepts the bare name or the {@code minecraft:}
     * prefixed form, case-insensitively.
     *
     * @return the matching generator, or {@code null} for an unknown value
     */
    public static WorldGenerator parse(String raw) {
        if (raw == null) {
            return FLAT;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("minecraft:")) {
            value = value.substring("minecraft:".length());
        }
        if ("flat".equals(value)) {
            return FLAT;
        }
        if ("the_void".equals(value) || "thevoid".equals(value) || "void".equals(value)) {
            return THE_VOID;
        }
        if ("normal".equals(value)) {
            return NORMAL;
        }
        return null;
    }
}
