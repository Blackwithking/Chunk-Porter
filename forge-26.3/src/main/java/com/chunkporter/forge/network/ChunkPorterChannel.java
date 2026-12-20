package com.chunkporter.forge.network;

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
import com.chunkporter.forge.ChunkPorter;
import com.chunkporter.forge.config.ServerExportConfig;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.SimpleChannel;
import org.slf4j.Logger;

/**
 * Forge 1.21.1 {@link SimpleChannel} for server-to-client {@code .cport}
 * streaming (T16, ported from forge-1.20.1 onto Forge's 1.21
 * {@link ChannelBuilder} API).
 *
 * <p>Five message types ride one {@link SimpleChannel}: {@link
 * TransferHeaderMessage}, {@link TransferDataMessage} and {@link
 * TransferEndMessage} travel to the client, {@link TransferAckMessage} travels
 * back and {@link TransferAbortMessage} tells the client to drop a dead
 * transfer. Every message carries a core {@link TransferFrame} in its encoded
 * form, so the frame layout (and its 32 KiB payload ceiling) lives in exactly
 * one place.</p>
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
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID)
public final class ChunkPorterChannel {

    /** Bumped when the frame/channel layout changes incompatibly. */
    public static final int PROTOCOL_VERSION = 1;

    /** A session that receives no ack for this long is abandoned. */
    public static final long ACK_TIMEOUT_MILLIS = 30_000L;

    private static final int ID_HEADER = 0;
    private static final int ID_DATA = 1;
    private static final int ID_END = 2;
    private static final int ID_ACK = 3;
    private static final int ID_ABORT = 4;

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<UUID, ServerTransferSession> SESSIONS =
            new HashMap<UUID, ServerTransferSession>();

    private static boolean registered;

    /**
     * Channel is marked optional so a client running Chunk Porter can still join
     * vanilla servers (and a vanilla client can join a server that has the mod):
     * the transfer only ever starts after an explicit {@code /chunkporter export}
     * and {@link #sendExport} checks the remote channel first.
     */
    public static final SimpleChannel CHANNEL = ChannelBuilder
            .named(Identifier.fromNamespaceAndPath(ChunkPorter.MOD_ID, "cport_transfer"))
            .networkProtocolVersion(PROTOCOL_VERSION)
            .acceptedVersions(Channel.VersionTest.exact(PROTOCOL_VERSION))
            .optional()
            .simpleChannel();

    private ChunkPorterChannel() {
    }

    /** Registers the five message types; called once from the mod constructor. */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        CHANNEL.messageBuilder(TransferHeaderMessage.class, ID_HEADER, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferHeaderMessage::encode)
                .decoder(TransferHeaderMessage::decode)
                .consumerMainThread(ChunkPorterChannel::handleHeader)
                .add();
        CHANNEL.messageBuilder(TransferDataMessage.class, ID_DATA, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferDataMessage::encode)
                .decoder(TransferDataMessage::decode)
                .consumerMainThread(ChunkPorterChannel::handleData)
                .add();
        CHANNEL.messageBuilder(TransferEndMessage.class, ID_END, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferEndMessage::encode)
                .decoder(TransferEndMessage::decode)
                .consumerMainThread(ChunkPorterChannel::handleEnd)
                .add();
        CHANNEL.messageBuilder(TransferAckMessage.class, ID_ACK, NetworkDirection.PLAY_TO_SERVER)
                .encoder(TransferAckMessage::encode)
                .decoder(TransferAckMessage::decode)
                .consumerMainThread(ChunkPorterChannel::handleAck)
                .add();
        CHANNEL.messageBuilder(TransferAbortMessage.class, ID_ABORT, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferAbortMessage::encode)
                .decoder(TransferAbortMessage::decode)
                .consumerMainThread(ChunkPorterChannel::handleAbort)
                .add();
    }

    // ------------------------------------------------------------------ server

    /**
     * Streams {@code file} to the player that requested the export. A client
     * without the channel (vanilla, or another loader) is skipped with a log
     * line; the file stays on the server either way.
     */
    public static void sendExport(ServerPlayer player, Path file) {
        if (!CHANNEL.isRemotePresent(player.connection.getConnection())) {
            LOGGER.info("Chunk Porter: {} is not running the mod; the export stays on disk at {}",
                    player.getGameProfile().name(), file);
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
            CHANNEL.send(new TransferHeaderMessage(session.headerFrame()),
                    PacketDistributor.PLAYER.with(player));
            pump(session);
            LOGGER.info("Chunk Porter: streaming {} ({} data frame(s), {} bytes) to {}",
                    session.fileName(), session.totalFrames(), session.byteSize(),
                    player.getGameProfile().name());
        } catch (Exception e) {
            if (session != null) {
                abort(player, session, e);
            } else {
                LOGGER.warn("Chunk Porter: could not stream {} to {}", file,
                        player.getGameProfile().name(), e);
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
            CHANNEL.send(new TransferDataMessage(frame),
                    PacketDistributor.PLAYER.with(player));
            session.advance();
        }
        if (!session.ended() && session.nextIndex() == session.totalFrames()) {
            CHANNEL.send(new TransferEndMessage(session.endFrame()),
                    PacketDistributor.PLAYER.with(player));
            session.markEndSent();
            if (session.totalFrames() == 0) {
                finish(player, session);
            }
        }
    }

    private static void handleAck(TransferAckMessage message, CustomPayloadEvent.Context context) {
        context.setPacketHandled(true);
        ServerPlayer player = context.getSender();
        if (player == null) {
            return;
        }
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
                    session.fileName(), player.getGameProfile().name());
        }
    }

    private static void abort(ServerPlayer player, ServerTransferSession session,
                              Exception cause) {
        boolean removed = SESSIONS.remove(player.getUUID(), session);
        session.close();
        LOGGER.warn("Chunk Porter: streaming {} to {} aborted",
                session.fileName(), player.getGameProfile().name(), cause);
        if (!removed) {
            return;
        }
        try {
            CHANNEL.send(new TransferAbortMessage(shortReason(cause)),
                    PacketDistributor.PLAYER.with(player));
        } catch (RuntimeException sendFailure) {
            LOGGER.debug("Chunk Porter: could not notify {} about the abort",
                    player.getGameProfile().name(), sendFailure);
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

    private static void handleHeader(TransferHeaderMessage message,
                                     CustomPayloadEvent.Context context) {
        context.setPacketHandled(true);
        ClientTransferReceiver.get().onHeader(message.frame());
    }

    private static void handleData(TransferDataMessage message,
                                   CustomPayloadEvent.Context context) {
        context.setPacketHandled(true);
        ClientTransferReceiver.get().onData(message.frame());
    }

    private static void handleEnd(TransferEndMessage message,
                                  CustomPayloadEvent.Context context) {
        context.setPacketHandled(true);
        ClientTransferReceiver.get().onEnd(message.frame());
    }

    private static void handleAbort(TransferAbortMessage message,
                                    CustomPayloadEvent.Context context) {
        context.setPacketHandled(true);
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
    // 26.x TickEvent.ServerTickEvent is an abstract parent; the concrete
    // ServerTickEvent.Post record corresponds to the old END phase.
    public static void onServerTick(TickEvent.ServerTickEvent.Post event) {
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
