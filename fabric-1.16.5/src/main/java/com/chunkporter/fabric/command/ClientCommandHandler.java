package com.chunkporter.fabric.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.Subcommand;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.EnumMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.command.v1.ClientCommandManager;

/**
 * Client-side entry point for /chunkporter: registers the command into the client
 * command dispatcher and routes parsed input to the per-subcommand executors. The
 * server never sees any of it.
 *
 * <p><b>Why the v1 API:</b> Fabric API 0.77.x for 1.18.2 only ships the v1 client
 * command API ({@link ClientCommandManager#DISPATCHER}); the
 * {@code client.command.v2} package with {@code ClientCommandRegistrationCallback}
 * arrives in 1.19. Registering on the v1 {@code DISPATCHER} in the client
 * entrypoint is the supported 1.18.2 way. The dispatcher only routes into the
 * client-local dispatcher: a matched line never becomes a
 * {@code ServerboundChatPacket}.</p>
 *
 * <p>Brigadier is used only as the catch-all hook: a greedy string argument hands
 * the raw tail to {@link CommandParser}, which owns the real grammar, validation
 * and usage errors. No tab completion is provided in v1 (the greedy argument
 * suggests nothing).</p>
 */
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
     * Registers {@code /chunkporter} (bare, plus a greedy tail for everything after
     * it) on the client command dispatcher once. Registration is idempotent because
     * Brigadier replaces same-named children.
     */
    @SuppressWarnings("unchecked")
    public static void register() {
        ClientCommandManager.DISPATCHER.register(
                ClientCommandManager.literal(CommandParser.COMMAND_NAME)
                        .executes(ctx -> dispatch(""))
                        .then(ClientCommandManager.argument("rest",
                                        StringArgumentType.greedyString())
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
        if (result instanceof ParseResult.Error) {
            ParseResult.Error error = (ParseResult.Error) result;
            ChatFeedback.printError(error.messageKey(), error.detail());
        } else {
            CommandLine command = ((ParseResult.Success) result).command();
            EXECUTORS.get(command.subcommand()).execute(command);
        }
        return 0;
    }
}
