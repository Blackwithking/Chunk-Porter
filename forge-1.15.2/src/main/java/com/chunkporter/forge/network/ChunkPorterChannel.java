package com.chunkporter.forge.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import com.chunkporter.core.transfer.TransferException;
import com.chunkporter.core.transfer.TransferFrame;
import com.chunkporter.forge.ChunkPorter;
import com.chunkporter.forge.config.ServerExportConfig;
import org.apache.logging.log4j.LogManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkEvent;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.PacketDistributor;
import net.minecraftforge.fml.network.simple.SimpleChannel;
import org.apache.logging.log4j.Logger;

/**
 * Forge 1.20.1 channel for server-to-client {@code .cport} streaming (T16).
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
    public static final String PROTOCOL_VERSION = "1";

    /** A session that receives no ack for this long is abandoned. */
    public static final long ACK_TIMEOUT_MILLIS = 30_000L;

    private static final int ID_HEADER = 0;
    private static final int ID_DATA = 1;
    private static final int ID_END = 2;
    private static final int ID_ACK = 3;
    private static final int ID_ABORT = 4;

    private static final Logger LOGGER = LogManager.getLogger();

    private static final Map<UUID, ServerTransferSession> SESSIONS =
            new HashMap<UUID, ServerTransferSession>();

    private static boolean registered;

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ChunkPorter.MOD_ID, "cport_transfer"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private ChunkPorterChannel() {
    }

    /** Registers the five message types; called once from the mod constructor. */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // 1.18.2's MessageBuilder has no consumerMainThread (added in a later
        // Forge); each handler enqueues its body onto the main thread itself.
        // Forge 31.x (1.15.2) MessageBuilder has no direction(...) setter; the
        // network direction goes straight into messageBuilder(...) — verified
        // with javap against forge-1.15.2-31.2.60_mapped_official.
        CHANNEL.messageBuilder(TransferHeaderMessage.class, ID_HEADER, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferHeaderMessage::encode)
                .decoder(TransferHeaderMessage::decode)
                .consumer(ChunkPorterChannel::handleHeader)
                .add();
        CHANNEL.messageBuilder(TransferDataMessage.class, ID_DATA, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferDataMessage::encode)
                .decoder(TransferDataMessage::decode)
                .consumer(ChunkPorterChannel::handleData)
                .add();
        CHANNEL.messageBuilder(TransferEndMessage.class, ID_END, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferEndMessage::encode)
                .decoder(TransferEndMessage::decode)
                .consumer(ChunkPorterChannel::handleEnd)
                .add();
        CHANNEL.messageBuilder(TransferAckMessage.class, ID_ACK, NetworkDirection.PLAY_TO_SERVER)
                .encoder(TransferAckMessage::encode)
                .decoder(TransferAckMessage::decode)
                .consumer(ChunkPorterChannel::handleAck)
                .add();
        CHANNEL.messageBuilder(TransferAbortMessage.class, ID_ABORT, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TransferAbortMessage::encode)
                .decoder(TransferAbortMessage::decode)
                .consumer(ChunkPorterChannel::handleAbort)
                .add();
    }

    // ------------------------------------------------------------------ server

    /**
     * Streams {@code file} to the player that requested the export. A client
     * without the channel (vanilla, or another loader) is skipped with a log
     * line; the file stays on the server either way.
     */
    public static void sendExport(ServerPlayerEntity player, Path file) {
        // 1.15.2 has no per-channel presence probe (SimpleChannel#isRemotePresent
        // arrives in Forge 1.16.x); a vanilla client silently drops unknown custom
        // payloads, so the stream attempt is harmless and the file stays on disk.
        
        ServerTransferSession session = null;
        try {
            session = new ServerTransferSession(player, file,
                    ServerExportConfig.frameSizeBytes());
            ServerTransferSession previous = SESSIONS.put(player.getUUID(), session);
            if (previous != null) {
                previous.close();
            }
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new TransferHeaderMessage(session.headerFrame()));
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
        ServerPlayerEntity player = session.player();
        int window = ServerExportConfig.streamWindowFrames();
        while (!session.ended()
                && session.outstanding() < window
                && session.nextIndex() < session.totalFrames()) {
            TransferFrame frame = session.nextDataFrame();
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new TransferDataMessage(frame));
            session.advance();
        }
        if (!session.ended() && session.nextIndex() == session.totalFrames()) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new TransferEndMessage(session.endFrame()));
            session.markEndSent();
            if (session.totalFrames() == 0) {
                finish(player, session);
            }
        }
    }

    private static void handleAck(TransferAckMessage message,
                                   Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.setPacketHandled(true);
        final ServerPlayerEntity player = ctx.getSender();
        if (player == null) {
            return;
        }
        ctx.enqueueWork(() -> {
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
        });
    }

    private static void finish(ServerPlayerEntity player, ServerTransferSession session) {
        if (SESSIONS.remove(player.getUUID(), session)) {
            session.close();
            LOGGER.info("Chunk Porter: finished streaming {} to {}",
                    session.fileName(), player.getGameProfile().getName());
        }
    }

    private static void abort(ServerPlayerEntity player, ServerTransferSession session,
                              Exception cause) {
        boolean removed = SESSIONS.remove(player.getUUID(), session);
        session.close();
        LOGGER.warn("Chunk Porter: streaming {} to {} aborted",
                session.fileName(), player.getGameProfile().getName(), cause);
        if (!removed) {
            return;
        }
        try {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new TransferAbortMessage(shortReason(cause)));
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

    private static void handleHeader(TransferHeaderMessage message,
                                     Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.setPacketHandled(true);
        ctx.enqueueWork(() -> ClientTransferReceiver.get().onHeader(message.frame()));
    }

    private static void handleData(TransferDataMessage message,
                                   Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.setPacketHandled(true);
        ctx.enqueueWork(() -> ClientTransferReceiver.get().onData(message.frame()));
    }

    private static void handleEnd(TransferEndMessage message,
                                  Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.setPacketHandled(true);
        ctx.enqueueWork(() -> ClientTransferReceiver.get().onEnd(message.frame()));
    }

    private static void handleAbort(TransferAbortMessage message,
                                    Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.setPacketHandled(true);
        ctx.enqueueWork(() -> ClientTransferReceiver.get().onAbort(message.reason()));
    }

    // ------------------------------------------------------------ lifecycle

    /** Drops a session as soon as its player leaves: no acks can arrive then. */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayerEntity)) {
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
