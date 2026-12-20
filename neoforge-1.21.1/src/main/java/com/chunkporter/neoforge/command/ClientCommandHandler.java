package com.chunkporter.neoforge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.Subcommand;
import com.chunkporter.neoforge.ChunkPorter;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;

/**
 * Client-side entry point for /chunkporter: registers the command into
 * Forge's client dispatcher and routes parsed input to the per-subcommand
 * executors. The server never sees any of it.
 *
 * <p><b>Why {@link RegisterClientCommandsEvent} and not
 * {@code ClientChatEvent}:</b> on Forge 1.20.1 (47.3.0) and NeoForge 1.21.1 the chat screen
 * splits input before any event fires - {@code ChatScreen#handleChatInput}
 * sends slash-prefixed lines to {@code ClientPacketListener#sendCommand}
 * and everything else to {@code ClientPacketListener#sendChat}. Only
 * {@code sendChat} posts {@code ClientChatEvent} (via
 * {@code ForgeHooksClient#onClientSendMessage}), so a
 * {@code ClientChatEvent} subscriber never observes {@code /chunkporter}
 * lines at all. {@code sendCommand} instead calls Forge's own
 * NeoForge's {@code net.neoforged.neoforge.client.ClientCommandHandler#runCommand},
 * which executes against the client dispatcher populated from
 * {@link RegisterClientCommandsEvent}: a match returns {@code true} and
 * {@code sendCommand} returns before {@code ServerboundChatCommandPacket}
 * is ever built - that early return, not event cancellation, is what keeps
 * the server unaware. An unmatched line returns {@code false} and travels
 * to the server untouched, so every other command behaves vanilla.</p>
 *
 * <p>Brigadier is used only as the catch-all hook: a greedy string argument
 * hands the raw tail to {@link CommandParser}, which owns the real grammar,
 * validation and usage errors. No tab completion is provided in v1 (the
 * greedy argument suggests nothing).</p>
 */
@EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT)
public final class ClientCommandHandler {

    private static final Map<Subcommand, SubcommandExecutor> EXECUTORS =
            new EnumMap<Subcommand, SubcommandExecutor>(Subcommand.class);

    static {
        EXECUTORS.put(Subcommand.EXPORT, new ExportExecutor());
        EXECUTORS.put(Subcommand.CACHE, new CacheExecutor());
        EXECUTORS.put(Subcommand.INFO, new InfoExecutor());
        EXECUTORS.put(Subcommand.IMPORT, new ImportExecutor());
        EXECUTORS.put(Subcommand.PREFLIGHT, new PreflightExecutor());
    }

    private ClientCommandHandler() {
    }

    /**
     * Registers {@code /chunkporter} (bare, plus a greedy tail for
     * everything after it) into the client command dispatcher. Fired on
     * login and on every server command-tree merge; re-registration is
     * idempotent because Brigadier replaces same-named children.
     */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal(CommandParser.COMMAND_NAME)
                        .executes(ctx -> dispatch(""))
                        .then(Commands.argument("rest", StringArgumentType.greedyString())
                                .executes(ctx -> dispatch(
                                        StringArgumentType.getString(ctx, "rest")))));
    }

    /**
     * Parses the full command line and hands it to the matching executor.
     * Parse errors print the stable-key message plus usage, locally.
     *
     * @param rest everything after {@code /chunkporter}, or "" for the bare
     *             command
     * @return 0 on all paths (the result int is never surfaced anywhere)
     */
    private static int dispatch(String rest) {
        String line = rest.isEmpty()
                ? "/" + CommandParser.COMMAND_NAME
                : "/" + CommandParser.COMMAND_NAME + " " + rest;
        ParseResult result = CommandParser.parse(line);
        if (result instanceof ParseResult.Error error) {
            ChatFeedback.printError(error.messageKey(), error.detail());
        } else {
            CommandLine command = ((ParseResult.Success) result).command();
            EXECUTORS.get(command.subcommand()).execute(command);
        }
        return 0;
    }
}
