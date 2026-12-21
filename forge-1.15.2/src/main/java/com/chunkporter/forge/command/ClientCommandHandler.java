package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.Subcommand;
import com.chunkporter.forge.ChunkPorter;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.command.Commands;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side entry point for /chunkporter: registers the command into
 * Forge's client dispatcher and routes parsed input to the per-subcommand
 * executors. The server never sees any of it.
 *
 * <p><b>Why {@link RegisterClientCommandsEvent} and not
 * {@code ClientChatEvent}:</b> on Forge 1.20.1 (47.3.0) the chat screen
 * splits input before any event fires - {@code ChatScreen#handleChatInput}
 * sends slash-prefixed lines to {@code ClientPlayNetHandler#sendCommand}
 * and everything else to {@code ClientPlayNetHandler#sendChat}. Only
 * {@code sendChat} posts {@code ClientChatEvent} (via
 * {@code ForgeHooksClient#onClientSendMessage}), so a
 * {@code ClientChatEvent} subscriber never observes {@code /chunkporter}
 * lines at all. {@code sendCommand} instead calls Forge's own
 * {@code net.minecraftforge.client.ClientCommandHandler#runCommand},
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
     * Intercepts {@code /chunkporter ...} chat lines (1.15.2): Forge's
     * {@code RegisterClientCommandsEvent} does not exist yet (client commands
     * arrive in Forge 1.15.2), so the only client-local hook is
     * {@code ClientChatEvent.SENT}, which fires inside
     * {@code ClientPlayNetHandler#sendChatMessage} before the packet is built.
     * Cancelling the event keeps the server completely unaware; every other
     * message travels to the server untouched.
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
