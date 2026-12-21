package com.chunkporter.forge.server;

import java.io.IOException;
import java.nio.file.Path;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.cport.CportHeader;
import com.chunkporter.core.geometry.ExportCap;
import com.chunkporter.core.geometry.RangeSpec;
import com.chunkporter.core.geometry.RangeSpecs;
import com.chunkporter.forge.ChunkPorter;
import com.chunkporter.forge.config.ServerExportConfig;
import com.chunkporter.forge.network.ChunkPorterChannel;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import org.apache.logging.log4j.LogManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.Logger;

/**
 * OP-only server command that exports a chunk range straight from the save:
 *
 * <pre>
 * /chunkporter export radius &lt;r&gt;
 * /chunkporter export rect &lt;x1&gt; &lt;z1&gt; &lt;x2&gt; &lt;z2&gt;   (chunk coordinates)
 * </pre>
 *
 * <p>The command runs on the server (unlike the client-local {@code /chunkporter}
 * commands), is registered on Forge's command dispatcher, and requires permission
 * level 2. {@code radius} is centered on the executing player's chunk, so it needs a
 * player source; {@code rect} works from the console too.</p>
 *
 * <p>The range is checked against the server config ceiling ({@link ServerExportConfig})
 * before any chunk is touched. The error names the actual chunk count, the current
 * limit and the {@code maxExportChunks} config key.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID)
public final class ServerExportCommand {

    /** Operators and the console. */
    private static final int EXPORT_PERMISSION_LEVEL = 2;

    private static final Logger LOGGER = LogManager.getLogger();

    private ServerExportCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("chunkporter")
                .then(Commands.literal("export")
                        .executes(context -> {
                            context.getSource().sendFailure(
                                    new TranslatableComponent("commands.chunkporter.server.usage"));
                            return 0;
                        })
                        .then(Commands.literal("radius")
                                .requires(source -> source.hasPermission(EXPORT_PERMISSION_LEVEL))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(0))
                                        .executes(ServerExportCommand::exportRadius)))
                        .then(Commands.literal("rect")
                                .requires(source -> source.hasPermission(EXPORT_PERMISSION_LEVEL))
                                .then(Commands.argument("x1", IntegerArgumentType.integer())
                                        .then(Commands.argument("z1", IntegerArgumentType.integer())
                                                .then(Commands.argument("x2", IntegerArgumentType.integer())
                                                        .then(Commands.argument("z2", IntegerArgumentType.integer())
                                                                .executes(ServerExportCommand::exportRect))))))));
    }

    private static int exportRadius(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        Entity entity = source.getEntity();
        if (entity == null) {
            source.sendFailure(new TranslatableComponent(
                    "commands.chunkporter.server.radius_needs_player"));
            return 0;
        }

        int radius = IntegerArgumentType.getInteger(context, "radius");
        ChunkPos center = entity.chunkPosition();
        String description = "radius " + radius + " around chunk " + center.x + "," + center.z;
        if (!checkCap(source, ExportCap.radiusChunkCount(radius), description)) {
            return 0;
        }

        ServerLevel level = source.getLevel();
        try {
            CportHeader header = CportHeader.radius(
                    ServerExporter.sourceMC(), ServerExporter.sourceLoader(),
                    ServerExporter.modFingerprint(), dimensionId(level),
                    center.x, center.z, radius, CportHeader.COORD_MODE_ORIGINAL);
            RangeSpec range = RangeSpecs.radius(center.x, center.z, radius);
            return run(source, level, range, header, description,
                    "r" + radius + "_" + center.x + "_" + center.z);
        } catch (CportFormatException e) {
            return fail(source, description, e);
        }
    }

    private static int exportRect(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int x1 = IntegerArgumentType.getInteger(context, "x1");
        int z1 = IntegerArgumentType.getInteger(context, "z1");
        int x2 = IntegerArgumentType.getInteger(context, "x2");
        int z2 = IntegerArgumentType.getInteger(context, "z2");

        String description = "rect " + x1 + "," + z1 + " to " + x2 + "," + z2;
        if (!checkCap(source, ExportCap.rectChunkCount(x1, z1, x2, z2), description)) {
            return 0;
        }

        ServerLevel level = source.getLevel();
        try {
            CportHeader header = CportHeader.rect(
                    ServerExporter.sourceMC(), ServerExporter.sourceLoader(),
                    ServerExporter.modFingerprint(), dimensionId(level),
                    x1, z1, x2, z2, CportHeader.COORD_MODE_ORIGINAL);
            RangeSpec range = RangeSpecs.fromChunkBounds(x1, z1, x2, z2);
            return run(source, level, range, header, description,
                    "rect_" + x1 + "_" + z1 + "_" + x2 + "_" + z2);
        } catch (CportFormatException e) {
            return fail(source, description, e);
        }
    }

    private static int run(CommandSourceStack source, ServerLevel level, RangeSpec range,
                           CportHeader header, String description, String rangeTag) {
        String dimension = dimensionId(level);
        Path file = ServerExporter.exportDirectory(level)
                .resolve("server-" + sanitize(dimension) + "-" + rangeTag + "-"
                        + System.currentTimeMillis() + ".cport");
        try {
            ServerExporter.Result result = ServerExporter.export(level, range, header, file);
            Component message = new TranslatableComponent("commands.chunkporter.server.exported",
                    result.chunkCount(), result.entityCount(), dimension,
                    result.file().toAbsolutePath(), result.elapsedMillis());
            source.sendSuccess(message, false);
            LOGGER.info("Chunk Porter: exported {} chunk(s), {} entity(ies) from {} to {} ({} ms)",
                    result.chunkCount(), result.entityCount(), dimension,
                    result.file().toAbsolutePath(), result.elapsedMillis());
            // The file also streams back to the requesting player (T16). A console
            // export has no player; a modless client is skipped inside the channel.
            ServerPlayer player = source.getEntity() instanceof ServerPlayer
                    ? (ServerPlayer) source.getEntity() : null;
            if (player != null) {
                ChunkPorterChannel.sendExport(player, result.file());
            }
            return result.chunkCount();
        } catch (IOException | CportFormatException e) {
            return fail(source, description, e);
        }
    }

    private static boolean checkCap(CommandSourceStack source, long chunkCount, String description) {
        ExportCap cap = ServerExportConfig.cap();
        if (cap.allows(chunkCount)) {
            return true;
        }
        // Rebuilt here (not via ExportCap.violation's English text) so the message can
        // be translated; the wording and the config-key name match the core contract.
        source.sendFailure(new TranslatableComponent("commands.chunkporter.server.cap_exceeded",
                description, chunkCount, cap.maxChunks(), ExportCap.CONFIG_KEY));
        return false;
    }

    private static int fail(CommandSourceStack source, String description, Exception failure) {
        LOGGER.error("Chunk Porter: export of {} failed", description, failure);
        source.sendFailure(new TranslatableComponent("commands.chunkporter.server.export_failed",
                description, failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage()));
        return 0;
    }

    private static String dimensionId(ServerLevel level) {
        return level.dimension().location().toString();
    }

    /** Filename-safe form of a dimension id: {@code minecraft:overworld} -> {@code minecraft_overworld}. */
    private static String sanitize(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            out.append(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_' ? c : '_');
        }
        return out.toString();
    }
}
