package com.chunkporter.forge.config;

import com.chunkporter.core.geometry.ExportCap;
import com.chunkporter.core.geometry.RangeSpec;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Server config for the OP-only {@code /chunkporter export} command.
 *
 * <p>{@code maxExportChunks} caps how many chunk columns one command may cover. The
 * default ({@value ExportCap#DEFAULT_MAX_CHUNKS}, a 64x64 area) keeps a single export
 * bounded; admins raise it when they need a larger region. The command's error text
 * names this key so the fix is discoverable.</p>
 *
 * <p>Like every Forge server config this file lives in {@code chunkporter-server.toml}
 * (copied to {@code <world>/serverconfig/} for integrated servers) and is read when the
 * command runs, so a value change applies without restarting.</p>
 */
public final class ServerExportConfig {

    public static final ForgeConfigSpec SPEC;

    /** Maximum chunk columns per export; see {@link ExportCap}. */
    public static final ForgeConfigSpec.IntValue MAX_EXPORT_CHUNKS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        MAX_EXPORT_CHUNKS = builder
                .comment("Maximum number of chunk columns one /chunkporter export may cover.",
                        "A radius r export covers (2r+1)^2 chunks; a rect covers width*height.",
                        "Default 4096 = a 64x64 chunk area.")
                // Upper bound stays inside RangeSpec's enumerable ceiling so a legal
                // config value can never reach enumChunks() and throw.
                .defineInRange(ExportCap.CONFIG_KEY, ExportCap.DEFAULT_MAX_CHUNKS,
                        1, RangeSpec.MAX_ENUMERABLE_CHUNKS);
        SPEC = builder.build();
    }

    /**
     * The ceiling currently configured, falling back to the default while the config
     * is not loaded yet (which cannot happen for a command on a running server, but
     * keeps the accessor total).
     */
    public static ExportCap cap() {
        try {
            return new ExportCap(MAX_EXPORT_CHUNKS.get());
        } catch (IllegalStateException configNotLoaded) {
            return new ExportCap(ExportCap.DEFAULT_MAX_CHUNKS);
        }
    }

    private ServerExportConfig() {
    }
}
