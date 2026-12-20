package com.chunkporter.forge.command;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.UsageText;
import com.chunkporter.core.export.ExportRequest;
import com.chunkporter.core.export.ExportResult;
import com.chunkporter.core.geometry.ChunkPos;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RangeSpecs;
import com.chunkporter.core.container.PreflightRules;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.forge.export.ExportPipeline;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.ArgumentSignatures;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import org.slf4j.Logger;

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

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Coordinate pairs shown in the missing-chunk warning before it is cut off. */
    private static final int MAX_MISSING_SHOWN = 20;

    private static final int MAX_UNSYNCED_SHOWN = 40;

    @Override
    public void execute(CommandLine command) {
        if (!command.args().isEmpty()) {
            String serverCommand = serverExportCommand(command);
            if (serverCommand != null) {
                LocalPlayer player = Minecraft.getInstance().player;
                if (player == null || player.connection == null) {
                    feedback("[Chunk Porter] join a world before requesting a server export.");
                    return;
                }
                player.connection.send(new ServerboundChatCommandPacket(serverCommand,
                        Instant.now(), 0L, ArgumentSignatures.EMPTY, false,
                        player.connection.generateMessageAcknowledgements()));
                return;
            }
            usage("export takes no positional arguments.");
            return;
        }
        boolean hasRadius = command.hasFlag("radius");
        boolean hasRect = command.hasFlag("rect");
        if (hasRadius == hasRect) {
            usage("export needs exactly one of --radius or --rect.");
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (minecraft.level == null || player == null) {
            feedback("[Chunk Porter] join a world before exporting.");
            return;
        }

        RangeSpec range;
        try {
            if (hasRadius) {
                int radius = Integer.parseInt(command.flagValues("radius").get(0));
                range = RangeSpecs.radius(player.chunkPosition().x, player.chunkPosition().z, radius);
            } else {
                List<String> corners = command.flagValues("rect");
                range = RangeSpecs.rect(
                        Integer.parseInt(corners.get(0)), Integer.parseInt(corners.get(1)),
                        Integer.parseInt(corners.get(2)), Integer.parseInt(corners.get(3)));
            }
        } catch (IllegalArgumentException e) {
            usage(e.getMessage());
            return;
        }

        String name = command.hasFlag("name")
                ? command.flagValues("name").get(0) : null;
        ExportRequest request = new ExportRequest(range,
                minecraft.level.dimension().location().toString(), name,
                command.hasFlag("strict"));

        try {
            report(ExportPipeline.run(request));
        } catch (IllegalStateException e) {
            feedback("[Chunk Porter] export failed: " + e.getMessage());
        } catch (IOException | CportFormatException e) {
            LOGGER.error("[chunkporter] export failed", e);
            feedback("[Chunk Porter] export failed: " + e.getMessage());
        } catch (RuntimeException e) {
            LOGGER.error("[chunkporter] export failed", e);
            feedback("[Chunk Porter] export failed: " + e.getMessage());
        }
    }

    /** Turns a run into preflight lines, the strict refusal or the summary. */
    private void report(ExportResult result) {
        List<PreflightRules.PreflightEntry> unsynced = result.unsyncedContainers();
        int shown = 0;
        for (PreflightRules.PreflightEntry entry : unsynced) {
            if (shown++ == MAX_UNSYNCED_SHOWN) {
                feedback("[Chunk Porter]   ... and " + (unsynced.size() - shown + 1)
                        + " more unsynced container(s)");
                break;
            }
            feedback("[Chunk Porter] unsynced " + describe(entry));
        }
        if (!unsynced.isEmpty()) {
            feedback("[Chunk Porter] export preflight: " + unsynced.size()
                    + " unsynced/unknown container(s) in range.");
        }

        if (!result.written()) {
            if (!unsynced.isEmpty()) {
                feedback("[Chunk Porter] export refused (strict): " + unsynced.size()
                        + " unsynced container(s) in range; no file written. Search for"
                        + " 'export refused (strict)'.");
            } else {
                feedback("[Chunk Porter] export: nothing written - no recorded chunks"
                        + " in this range.");
            }
            for (String warning : result.warnings()) {
                if (!warning.startsWith("strict mode refused")) {
                    feedback("[Chunk Porter] warning: " + warning);
                }
            }
            return;
        }

        feedback("[Chunk Porter] exported " + result.chunkCount() + " chunk"
                + (result.chunkCount() == 1 ? "" : "s")
                + (result.missingChunks().isEmpty() ? "" : ", " + result.missingChunks().size()
                        + " missing")
                + " to " + result.writtenPath() + " (" + humanBytes(result.byteSize()) + ")");
        if (!result.missingChunks().isEmpty()) {
            feedback("[Chunk Porter] warning: " + result.missingChunks().size()
                    + " chunk(s) in range had no recorded data: "
                    + describeMissing(result.missingChunks()));
        }
        for (String warning : result.warnings()) {
            feedback("[Chunk Porter] warning: " + warning);
        }
        if (result.historical()) {
            feedback("[Chunk Porter] warning: this range includes chunk(s) recorded earlier"
                    + " that are not loaded right now; entities in those chunks are not"
                    + " in the export.");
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

    private void usage(String message) {
        feedback("[Chunk Porter] " + message);
        for (String line : UsageText.usageLines()) {
            feedback(line);
        }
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
    private void feedback(String line) {
        ChatFeedback.line(line);
        LOGGER.info(line);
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
