package com.chunkporter.neoforge.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.chunkporter.core.transfer.TransferException;
import com.chunkporter.core.transfer.TransferFrame;
import com.chunkporter.neoforge.ChunkPorter;
import com.chunkporter.neoforge.config.ServerExportConfig;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.TickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlerEvent;
import net.neoforged.neoforge.network.registration.IPayloadRegistrar;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

/**
 * NeoForge 1.20.4 payload channel for server-to-client {@code .cport} streaming
 * (T16, migrated from the Forge 1.20.1 {@code SimpleChannel}).
 *
 * <p>NeoForge 20.4 uses the first-generation payload API: payloads implement
 * {@link net.minecraft.network.protocol.common.custom.CustomPacketPayload} with
 * a {@code FriendlyByteBuf} writer and a reader function, and handlers are
 * registered through {@link RegisterPayloadHandlerEvent}. Main-thread dispatch
 * goes through {@code PlayPayloadContext#workHandler()}.</p>
 *
 * <p>Five payload types replace the five SimpleChannel messages: {@link
 * TransferHeaderMessage}, {@link TransferDataMessage} and {@link
 * TransferEndMessage} travel to the client, {@link TransferAckMessage} travels
 * back and {@link TransferAbortMessage} tells the client to drop a dead
 * transfer. Every message carries a core {@link TransferFrame} in its encoded
 * form, so the frame layout (and its 32 KiB payload ceiling) lives in exactly
 * one place.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ChunkPorterChannel {

    /** Bumped when the frame/channel layout changes incompatibly. */
    public static final String PROTOCOL_VERSION = "1";

    /** A session that receives no ack for this long is abandoned. */
    public static final long ACK_TIMEOUT_MILLIS = 30_000L;

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<UUID, ServerTransferSession> SESSIONS =
            new HashMap<UUID, ServerTransferSession>();

    private ChunkPorterChannel() {
    }

    /**
     * Registers the five payload types on the mod event bus. Handlers run on the
     * main thread through {@code workHandler()}, matching the old SimpleChannel
     * {@code consumerMainThread} behaviour the client/server receivers rely on.
     */
    public static void registerPayloads(RegisterPayloadHandlerEvent event) {
        IPayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.play(TransferHeaderMessage.ID, TransferHeaderMessage::decode,
                builder -> builder.client((message, context) ->
                        context.workHandler().submitAsync(() -> handleHeader(message))));
        registrar.play(TransferDataMessage.ID, TransferDataMessage::decode,
                builder -> builder.client((message, context) ->
                        context.workHandler().submitAsync(() -> handleData(message))));
        registrar.play(TransferEndMessage.ID, TransferEndMessage::decode,
                builder -> builder.client((message, context) ->
                        context.workHandler().submitAsync(() -> handleEnd(message))));
        registrar.play(TransferAckMessage.ID, TransferAckMessage::decode,
                builder -> builder.server((message, context) ->
                        context.workHandler().submitAsync(() -> handleAck(message, context))));
        registrar.play(TransferAbortMessage.ID, TransferAbortMessage::decode,
                builder -> builder.client((message, context) ->
                        context.workHandler().submitAsync(() -> handleAbort(message))));
    }

    // ------------------------------------------------------------------ server

    /**
     * Streams {@code file} to the player that requested the export. A client
     * without the channel (vanilla, or another loader) is skipped with a log
     * line; the file stays on the server either way.
     */
    public static void sendExport(ServerPlayer player, Path file) {
        if (!NetworkRegistry.getInstance().isConnected(player.connection, TransferHeaderMessage.ID)) {
            LOGGER.info("Chunk Porter: {} is not running the mod; the export stays on disk at {}",
                    player.getGameProfile().getName(), file);
            return;
        }
        ServerTransferSession session = null;
        try {
            session = new ServerTransferSession(player, file,
                    ServerExportConfig.frameSizeBytes());
            ServerTransferSession previous = SESSIONS.put(player.getUUID(), session);
            if (previous != null) {
                previous.close();
            }
            PacketDistributor.PLAYER.with(player).send(new TransferHeaderMessage(session.headerFrame()));
            pump(session);
            LOGGER.info("Chunk Porter: streaming {} ({} data frame(s), {} bytes) to {}",
                    session.fileName(), session.totalFrames(), session.byteSize(),
                    player.getGameProfile().getName());
        } catch (Exception e) {
            if (session != null) {
                abort(player, session, e);
            } else {
                LOGGER.warn("Chunk Porter: could not stream {} to {}", file,
                        player.getGameProfile().getName(), e);
            }
        }
    }

    private static void pump(ServerTransferSession session)
            throws IOException, TransferException {
        ServerPlayer player = session.player();
        int window = ServerExportConfig.streamWindowFrames();
        while (!session.ended()
                && session.outstanding() < window
                && session.nextIndex() < session.totalFrames()) {
            TransferFrame frame = session.nextDataFrame();
            PacketDistributor.PLAYER.with(player).send(new TransferDataMessage(frame));
            session.advance();
        }
        if (!session.ended() && session.nextIndex() == session.totalFrames()) {
            PacketDistributor.PLAYER.with(player).send(new TransferEndMessage(session.endFrame()));
            session.markEndSent();
            if (session.totalFrames() == 0) {
                finish(player, session);
            }
        }
    }

    private static void handleAck(TransferAckMessage message,
                                  net.neoforged.neoforge.network.handling.PlayPayloadContext context) {
        if (!(context.player().orElse(null) instanceof ServerPlayer)) {
            return;
        }
        ServerPlayer player = (ServerPlayer) context.player().get();
        ServerTransferSession session = SESSIONS.get(player.getUUID());
        if (session == null || !session.ack(message.index())) {
            return;
        }
        try {
            pump(session);
            if (session.ended() && session.outstanding() == 0) {
                finish(player, session);
            }
        } catch (Exception e) {
            abort(player, session, e);
        }
    }

    private static void finish(ServerPlayer player, ServerTransferSession session) {
        if (SESSIONS.remove(player.getUUID(), session)) {
            session.close();
            LOGGER.info("Chunk Porter: finished streaming {} to {}",
                    session.fileName(), player.getGameProfile().getName());
        }
    }

    private static void abort(ServerPlayer player, ServerTransferSession session,
                              Exception cause) {
        boolean removed = SESSIONS.remove(player.getUUID(), session);
        session.close();
        LOGGER.warn("Chunk Porter: streaming {} to {} aborted",
                session.fileName(), player.getGameProfile().getName(), cause);
        if (!removed) {
            return;
        }
        try {
            PacketDistributor.PLAYER.with(player).send(new TransferAbortMessage(shortReason(cause)));
        } catch (RuntimeException sendFailure) {
            LOGGER.debug("Chunk Porter: could not notify {} about the abort",
                    player.getGameProfile().getName(), sendFailure);
        }
    }

    private static String shortReason(Exception cause) {
        String message = cause.getMessage();
        if (message == null || message.isEmpty()) {
            return cause.getClass().getSimpleName();
        }
        return message.length() > 200 ? message.substring(0, 200) : message;
    }

    // ------------------------------------------------------------ client hooks

    private static void handleHeader(TransferHeaderMessage message) {
        ClientTransferReceiver.get().onHeader(message.frame());
    }

    private static void handleData(TransferDataMessage message) {
        ClientTransferReceiver.get().onData(message.frame());
    }

    private static void handleEnd(TransferEndMessage message) {
        ClientTransferReceiver.get().onEnd(message.frame());
    }

    private static void handleAbort(TransferAbortMessage message) {
        ClientTransferReceiver.get().onAbort(message.reason());
    }

    // ------------------------------------------------------------ lifecycle

    /** Drops a session as soon as its player leaves: no acks can arrive then. */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) {
            return;
        }
        ServerTransferSession session = SESSIONS.remove(event.getEntity().getUUID());
        if (session != null) {
            session.close();
            LOGGER.info("Chunk Porter: player left during the transfer of {}; session closed",
                    session.fileName());
        }
    }

    /** Watchdog for a client that stopped acking without disconnecting. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        List<ServerTransferSession> expired = new ArrayList<ServerTransferSession>();
        Iterator<Map.Entry<UUID, ServerTransferSession>> entries = SESSIONS.entrySet().iterator();
        while (entries.hasNext()) {
            ServerTransferSession session = entries.next().getValue();
            if (now - session.lastActivityMillis() > ACK_TIMEOUT_MILLIS) {
                expired.add(session);
            }
        }
        for (ServerTransferSession session : expired) {
            abort(session.player(), session,
                    new IOException("no ack for " + ACK_TIMEOUT_MILLIS + " ms"));
        }
    }
}
