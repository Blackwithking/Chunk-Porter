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
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.slf4j.Logger;

/**
 * NeoForge 1.21.1 payload channel for server-to-client {@code .cport} streaming
 * (T16, migrated from the Forge 1.20.1 {@code SimpleChannel}).
 *
 * <p>Five {@link net.minecraft.network.protocol.common.custom.CustomPacketPayload}
 * types replace the five SimpleChannel messages: {@link TransferHeaderMessage},
 * {@link TransferDataMessage} and {@link TransferEndMessage} travel to the client,
 * {@link TransferAckMessage} travels back and {@link TransferAbortMessage} tells the
 * client to drop a dead transfer. Every message carries a core {@link TransferFrame}
 * in its encoded form, so the frame layout (and its 32 KiB payload ceiling) lives in
 * exactly one place.</p>
 *
 * <p><b>Flow control:</b> the server keeps at most
 * {@code chunkporter-server.toml}'s {@code streamWindowFrames} (default 8) data
 * frames in flight. The client acks each frame after writing it to the part
 * file; every ack lets the server dispatch the next frame. The transfer
 * therefore runs at the client's disk/network pace and a slow client never
 * makes the server buffer a whole export.</p>
 *
 * <p><b>Abort:</b> a player logout removes and closes the session immediately
 * (the channel is gone, so nothing is sent). A session with no ack for
 * {@value #ACK_TIMEOUT_MILLIS} ms is dropped and the client is told to remove
 * its part file; the client's startup cleanup is the last-resort backstop.</p>
 *
 * <p><b>No resume in v1:</b> a broken transfer restarts from frame 0 on the next
 * command; there is no partial-range request.</p>
 */
@EventBusSubscriber(modid = ChunkPorter.MOD_ID)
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
     * main thread, matching the old SimpleChannel {@code consumerMainThread}
     * behaviour the client/server receivers rely on.
     */
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION)
                .executesOn(HandlerThread.MAIN);
        registrar.playToClient(TransferHeaderMessage.TYPE, TransferHeaderMessage.STREAM_CODEC,
                ChunkPorterChannel::handleHeader);
        registrar.playToClient(TransferDataMessage.TYPE, TransferDataMessage.STREAM_CODEC,
                ChunkPorterChannel::handleData);
        registrar.playToClient(TransferEndMessage.TYPE, TransferEndMessage.STREAM_CODEC,
                ChunkPorterChannel::handleEnd);
        registrar.playToServer(TransferAckMessage.TYPE, TransferAckMessage.STREAM_CODEC,
                ChunkPorterChannel::handleAck);
        registrar.playToClient(TransferAbortMessage.TYPE, TransferAbortMessage.STREAM_CODEC,
                ChunkPorterChannel::handleAbort);
    }

    // ------------------------------------------------------------------ server

    /**
     * Streams {@code file} to the player that requested the export. A client
     * without the channel (vanilla, or another loader) is skipped with a log
     * line; the file stays on the server either way.
     */
    public static void sendExport(ServerPlayer player, Path file) {
        if (!player.connection.hasChannel(TransferHeaderMessage.TYPE)) {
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
            PacketDistributor.sendToPlayer(player, new TransferHeaderMessage(session.headerFrame()));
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
            PacketDistributor.sendToPlayer(player, new TransferDataMessage(frame));
            session.advance();
        }
        if (!session.ended() && session.nextIndex() == session.totalFrames()) {
            PacketDistributor.sendToPlayer(player, new TransferEndMessage(session.endFrame()));
            session.markEndSent();
            if (session.totalFrames() == 0) {
                finish(player, session);
            }
        }
    }

    private static void handleAck(TransferAckMessage message, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer)) {
            return;
        }
        ServerPlayer player = (ServerPlayer) context.player();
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
            PacketDistributor.sendToPlayer(player, new TransferAbortMessage(shortReason(cause)));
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

    private static void handleHeader(TransferHeaderMessage message, IPayloadContext context) {
        ClientTransferReceiver.get().onHeader(message.frame());
    }

    private static void handleData(TransferDataMessage message, IPayloadContext context) {
        ClientTransferReceiver.get().onData(message.frame());
    }

    private static void handleEnd(TransferEndMessage message, IPayloadContext context) {
        ClientTransferReceiver.get().onEnd(message.frame());
    }

    private static void handleAbort(TransferAbortMessage message, IPayloadContext context) {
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
    public static void onServerTick(ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) {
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
