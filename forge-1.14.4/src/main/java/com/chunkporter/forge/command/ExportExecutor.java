package com.chunkporter.forge.command;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.export.ExportRequest;
import com.chunkporter.core.export.ExportResult;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RangeSpecs;
import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.forge.config.ClientConfig;
import com.chunkporter.forge.export.ExportPipeline;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.ClientPlayerEntity;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import org.apache.logging.log4j.Logger;

/**
 * {@code /chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2>
 * [--name <n>] [--strict]}.
 *
 * <p>Flag grammar, arity and integer validation belong to the core parser; this
 * executor only enforces the export-specific rules (exactly one range flag, no
 * positional arguments) and turns the {@link ExportResult} into chat lines. Every
 * line is echoed to the log, so a run leaves searchable evidence there too.</p>
 */
final class ExportExecutor implements SubcommandExecutor {

    private static final Logger LOGGER = LogManager.getLogger();

    /** Coordinate pairs shown in the missing-chunk warning before it is cut off. */
    private static final int MAX_MISSING_SHOWN = 20;

    private static final int MAX_UNSYNCED_SHOWN = 40;

    @Override
    public void execute(CommandLine command) {
        if (!command.args().isEmpty()) {
            String serverCommand = serverExportCommand(command);
            if (serverCommand != null) {
                ClientPlayerEntity player = Minecraft.getInstance().player;
                if (player == null || player.connection == null) {
                    feedback("commands.chunkporter.export.join_first_server_export");
                    return;
                }
                // 1.18.2 has no ClientPlayNetHandler#sendCommand: a chat packet
                // whose text starts with '/' is dispatched as a command server-side.
                player.chat("/" + serverCommand);
                return;
            }
            usage("commands.chunkporter.export.error_positional");
            return;
        }
        boolean hasRadius = command.hasFlag("radius");
        boolean hasRect = command.hasFlag("rect");
        if (hasRadius == hasRect) {
            usage("commands.chunkporter.export.error_range_flag");
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (!ChatFeedback.requireWorld()) {
            return;
        }
        ClientPlayerEntity player = minecraft.player;

        RangeSpec range;
        try {
            if (hasRadius) {
                int radius = Integer.parseInt(command.flagValues("radius").get(0));
                range = RangeSpecs.radius(player.xChunk, player.zChunk, radius);
            } else {
                List<String> corners = command.flagValues("rect");
                range = RangeSpecs.rect(
                        Integer.parseInt(corners.get(0)), Integer.parseInt(corners.get(1)),
                        Integer.parseInt(corners.get(2)), Integer.parseInt(corners.get(3)));
            }
        } catch (IllegalArgumentException e) {
            feedback("commands.chunkporter.export.invalid_range", e.getMessage());
            ChatFeedback.printUsageBlock();
            return;
        }

        String name = command.hasFlag("name")
                ? command.flagValues("name").get(0) : null;
        ExportRequest request = new ExportRequest(range,
                dimId(minecraft.level), name,
                command.hasFlag("strict") || ClientConfig.preflightStrictDefault());

        try {
            report(ExportPipeline.run(request));
        } catch (IllegalStateException e) {
            failed(e.getMessage());
        } catch (IOException | CportFormatException e) {
            LOGGER.error("[chunkporter] export failed", e);
            failed(e.getMessage());
        } catch (RuntimeException e) {
            LOGGER.error("[chunkporter] export failed", e);
            failed(e.getMessage());
        }
    }

    /** Turns a run into preflight lines, the strict refusal or the summary. */
    /** 1.14 dimension id string of the client level (dimension type registry name). */
    private static String dimId(net.minecraft.client.world.ClientWorld level) {
        net.minecraft.util.ResourceLocation name =
                net.minecraft.world.dimension.DimensionType.getName(level.dimension.getType());
        return name == null ? "unknown" : name.toString();
    }

    private void report(ExportResult result) {
        List<PreflightRules.PreflightEntry> unsynced = result.unsyncedContainers();
        int shown = 0;
        for (PreflightRules.PreflightEntry entry : unsynced) {
            if (shown++ == MAX_UNSYNCED_SHOWN) {
                feedback("commands.chunkporter.export.more_unsynced",
                        unsynced.size() - shown + 1);
                break;
            }
            feedback("commands.chunkporter.export.unsynced", describe(entry));
        }
        if (!unsynced.isEmpty()) {
            feedback("commands.chunkporter.export.preflight_summary", unsynced.size());
        }

        if (!result.written()) {
            if (!unsynced.isEmpty()) {
                feedback("commands.chunkporter.export.refused_strict", unsynced.size());
            } else {
                feedback("commands.chunkporter.export.nothing_recorded");
            }
            for (String warning : result.warnings()) {
                if (!warning.startsWith("strict mode refused")) {
                    feedback("commands.chunkporter.warning_line", warning);
                }
            }
            return;
        }

        if (result.missingChunks().isEmpty()) {
            feedback("commands.chunkporter.export.summary",
                    result.chunkCount(), result.writtenPath(), humanBytes(result.byteSize()));
        } else {
            feedback("commands.chunkporter.export.summary_missing",
                    result.chunkCount(), result.missingChunks().size(),
                    result.writtenPath(), humanBytes(result.byteSize()));
            feedback("commands.chunkporter.export.missing_data",
                    result.missingChunks().size(), describeMissing(result.missingChunks()));
        }
        for (String warning : result.warnings()) {
            feedback("commands.chunkporter.warning_line", warning);
        }
        if (result.historical()) {
            feedback("commands.chunkporter.export.historical");
        }
    }

    private static String describe(PreflightRules.PreflightEntry entry) {
        String type = entry.blockEntityTypeId() == null ? "<unknown>"
                : entry.blockEntityTypeId();
        return entry.decision() + " " + type + " at " + entry.x() + ", "
                + entry.y() + ", " + entry.z();
    }

    private static String describeMissing(List<ChunkPos> missing) {
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (ChunkPos pos : missing) {
            if (shown == MAX_MISSING_SHOWN) {
                out.append(" ...");
                break;
            }
            if (shown > 0) {
                out.append("; ");
            }
            out.append(pos.chunkX()).append(',').append(pos.chunkZ());
            shown++;
        }
        return out.toString();
    }

    private void usage(String messageKey) {
        feedback(messageKey);
        ChatFeedback.printUsageBlock();
    }

    private void failed(String detail) {
        feedback("commands.chunkporter.export.failed", detail);
    }

    /**
     * Recognizes the server-owned forms {@code export radius <r>} and
     * {@code export rect <x1> <z1> <x2> <z2>} (no flags) and returns the
     * command to forward. The client dispatcher claims every
     * {@code /chunkporter} line, so without this forwarding the operator
     * command could never reach the server from a modded client.
     */
    private static String serverExportCommand(CommandLine command) {
        if (!command.flags().isEmpty()) {
            return null;
        }
        List<String> args = command.args();
        if (args.size() == 2 && "radius".equals(args.get(0)) && isInt(args.get(1))) {
            return "chunkporter export radius " + args.get(1);
        }
        if (args.size() == 5 && "rect".equals(args.get(0))
                && isInt(args.get(1)) && isInt(args.get(2))
                && isInt(args.get(3)) && isInt(args.get(4))) {
            return "chunkporter export rect " + args.get(1) + " " + args.get(2)
                    + " " + args.get(3) + " " + args.get(4);
        }
        return null;
    }

    private static boolean isInt(String token) {
        try {
            Integer.parseInt(token);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** One chat line, echoed to the log so the command leaves evidence there too. */
    private static void feedback(String key, Object... args) {
        ChatFeedback.line(key, args);
        LOGGER.info(new TranslationTextComponent(key, args).getString());
    }

    private static String humanBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", value);
        }
        value /= 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f MB", value);
        }
        return String.format(Locale.ROOT, "%.1f GB", value / 1024.0);
    }
}
