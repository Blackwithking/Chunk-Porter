package com.chunkporter.forge.config;

import com.chunkporter.core.geometry.ExportCap;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.transfer.TransferFrame;
import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.logging.log4j.Logger;

/**
 * Server config ({@code config/chunkporter-server.toml}, copied into
 * {@code <world>/serverconfig/} on integrated servers) for the OP-only
 * {@code /chunkporter export} command and its file streaming.
 *
 * <p>Keys:</p>
 * <ul>
 *   <li>{@code maxExportChunks} - how many chunk columns one command may cover
 *       (default {@value ExportCap#DEFAULT_MAX_CHUNKS} = a 64x64 area). The command's
 *       error text names this key so the fix is discoverable.</li>
 *   <li>{@code streamWindowFrames} - data frames the server keeps unacknowledged
 *       while streaming a {@code .cport} to the requesting client (default 8).</li>
 *   <li>{@code frameSizeKiB} - raw payload per streamed data frame (default 32 KiB,
 *       the core {@link TransferFrame#MAX_DATA_BYTES} ceiling).</li>
 * </ul>
 *
 * <p><b>Invalid values never crash the server:</b> every accessor sanitises the
 * stored value through a package-visible policy method that falls back to the
 * documented default and logs one warning. The policy methods are pure functions
 * so {@code ConfigValidationTest} can prove the fallback without a running server.</p>
 */
public final class ServerExportConfig {

    private static final Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger();

    public static final ForgeConfigSpec SPEC;

    /** Maximum chunk columns per export; see {@link ExportCap}. */
    public static final ForgeConfigSpec.IntValue MAX_EXPORT_CHUNKS;

    /** Data frames kept unacknowledged while streaming. */
    public static final ForgeConfigSpec.IntValue STREAM_WINDOW_FRAMES;

    /** Raw payload size of one streamed data frame, in KiB. */
    public static final ForgeConfigSpec.IntValue FRAME_SIZE_KIB;

    /** Default streaming window: {@value #DEFAULT_STREAM_WINDOW_FRAMES} frames. */
    static final int DEFAULT_STREAM_WINDOW_FRAMES = 8;

    /** Default frame payload: 32 KiB (the core {@link TransferFrame} ceiling). */
    static final int DEFAULT_FRAME_SIZE_KIB = 32;

    /** Upper sanity bound for the frame size: 4 MiB. */
    private static final int MAX_FRAME_SIZE_KIB = 4096;

    /** Upper sanity bound for the window: 64 frames. */
    private static final int MAX_STREAM_WINDOW = 64;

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
        STREAM_WINDOW_FRAMES = builder
                .comment("Data frames the server keeps unacknowledged while streaming an",
                        "export to the requesting client. Default 8; higher values stream",
                        "faster but use more memory on both sides.")
                .defineInRange("streamWindowFrames", DEFAULT_STREAM_WINDOW_FRAMES, 1, MAX_STREAM_WINDOW);
        FRAME_SIZE_KIB = builder
                .comment("Raw payload size of one streamed data frame, in KiB. Default 32",
                        "(the transfer format ceiling); smaller values use less memory per frame.")
                .defineInRange("frameSizeKiB", DEFAULT_FRAME_SIZE_KIB, 1, MAX_FRAME_SIZE_KIB);
        SPEC = builder.build();
    }

    private ServerExportConfig() {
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

    /**
     * The streaming window, or the default while the config is not loaded yet
     * (the server config is always loaded before a transfer can start, but the
     * accessor stays total for tests and early clients).
     */
    public static int streamWindowFrames() {
        try {
            return sanitizeWindow(STREAM_WINDOW_FRAMES.get(), LOGGER::warn);
        } catch (IllegalStateException configNotLoaded) {
            return DEFAULT_STREAM_WINDOW_FRAMES;
        }
    }

    /**
     * The data-frame payload in bytes, or the default while the config is not
     * loaded yet. Never exceeds the core {@link TransferFrame#MAX_DATA_BYTES}
     * ceiling: a larger TOML value is clamped with one warning, because a bigger
     * frame would break the wire contract.
     */
    public static int frameSizeBytes() {
        try {
            return sanitizeFrameBytes(FRAME_SIZE_KIB.get(), LOGGER::warn);
        } catch (IllegalStateException configNotLoaded) {
            return TransferFrame.MAX_DATA_BYTES;
        }
    }

    // ---------------------------------------------------------------- policy
    // Pure, package-visible policy methods: ConfigValidationTest drives them with
    // invalid input and proves the default + warning without a running server.

    static int sanitizeWindow(Integer raw, ClientConfig.WarningSink warnings) {
        if (raw == null || raw < 1 || raw > MAX_STREAM_WINDOW) {
            warnings.warn("Chunk Porter: invalid server config value streamWindowFrames=" + raw
                    + "; falling back to " + DEFAULT_STREAM_WINDOW_FRAMES);
            return DEFAULT_STREAM_WINDOW_FRAMES;
        }
        return raw;
    }

    static int sanitizeFrameBytes(Integer rawKiB, ClientConfig.WarningSink warnings) {
        if (rawKiB == null || rawKiB < 1) {
            warnings.warn("Chunk Porter: invalid server config value frameSizeKiB=" + rawKiB
                    + "; falling back to " + DEFAULT_FRAME_SIZE_KIB);
            return DEFAULT_FRAME_SIZE_KIB * 1024;
        }
        if (rawKiB * 1024 > TransferFrame.MAX_DATA_BYTES) {
            warnings.warn("Chunk Porter: server config value frameSizeKiB=" + rawKiB
                    + " exceeds the transfer format ceiling (" + (TransferFrame.MAX_DATA_BYTES / 1024)
                    + " KiB); clamping to it");
            return TransferFrame.MAX_DATA_BYTES;
        }
        return rawKiB * 1024;
    }
}
