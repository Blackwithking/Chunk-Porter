package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.Subcommand;
import com.chunkporter.forge.ChunkPorter;
import java.util.EnumMap;
import java.util.Map;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side entry point for /chunkporter: routes parsed input to the
 * per-subcommand executors. The server never sees any of it.
 *
 * <p><b>Why {@code ClientChatEvent} and not
 * {@code RegisterClientCommandsEvent}:</b> Forge 37.1.1 (1.17.1) has no client
 * command dispatcher event at all — {@code RegisterClientCommandsEvent} only
 * exists in the 1.18+ bands (verified by listing the mapped 37.1.1 jar). In
 * 1.17.1 vanilla chat still routes <em>every</em> chat-screen line, including
 * slash-prefixed ones, through {@code Screen#sendMessage} →
 * {@code LocalPlayer#chat} (a plain {@code ServerboundChatPacket}; the server
 * parses the slash), and Forge patches {@code sendMessage} to run the input
 * through {@code ForgeEventFactory#onClientSendMessage} first — that is the
 * {@code ClientChatEvent}. Cancelling the event keeps the server completely
 * unaware; every other message travels untouched.</p>
 *
 * <p>{@code CommandParser} owns the real grammar, validation and usage errors;
 * no tab completion is provided in v1.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT)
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
     * Intercepts {@code /chunkporter ...} chat lines (1.17.1): Forge 37.1.1 has
     * no {@code RegisterClientCommandsEvent} (the client dispatcher event only
     * exists from 1.18 on), so the only client-local hook is
     * {@code ClientChatEvent}, which fires inside {@code Screen#sendMessage}
     * before the packet is built. Cancelling the event keeps the server
     * completely unaware; every other message travels to the server untouched.
     */
    @SubscribeEvent
    public static void onClientChat(ClientChatEvent event) {
        String message = event.getMessage();
        if (message == null || !message.startsWith("/" + CommandParser.COMMAND_NAME)) {
            return;
        }
        event.setCanceled(true);
        String rest = message.substring(1 + CommandParser.COMMAND_NAME.length());
        dispatch(rest.trim());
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
