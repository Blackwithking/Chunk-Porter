package com.chunkporter.legacy12.capture;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.legacyid.LegacyCaptureReplay;
import com.chunkporter.core.legacyid.LegacyNumericCodec;
import com.chunkporter.core.legacyid.LegacyWireCodec;
import com.chunkporter.core.nbt.NbtCompound;

import com.chunkporter.legacy12.NbtBridge;
import com.chunkporter.legacy12.RegistrySnapshotAdapter;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;

/**
 * Capture callbacks invoked by the ASM transformer at the head of the 1.12.2
 * client packet handlers ({@code handleChunkData} / {@code handleUpdateTileEntity};
 * see {@code docs/porting-notes.md} §10). The transformer passes the packet as
 * {@code Object}, so the injected bytecode never references a vanilla member name
 * and works in both the MCP-named dev runtime and the SRG-named production runtime.
 *
 * <p>The hook converts the packet into a capture record immediately (the wire
 * buffer and NBT tags are parsed/converted while the data is hot) and hands it to
 * {@link LegacyCaptureStore}. Vanilla processing is never blocked or changed: the
 * callback only reads the packet.</p>
 */
public final class CaptureHook {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(0);
    /** Set by the mod entry point once the registries are frozen; capture before that is dropped. */
    private static volatile boolean enabled;

    private CaptureHook() {
    }

    /** Enables recording (called from the mod init once registries are usable). */
    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Hook target: {@code NetHandlerPlayClient.handleChunkData} at HEAD. */
    public static void onChunkData(Object packetObject) {
        if (!enabled || !(packetObject instanceof SPacketChunkData)) {
            return;
        }
        try {
            SPacketChunkData packet = (SPacketChunkData) packetObject;
            byte[] buffer = copyReadBuffer(packet);
            List<NbtCompound> tileEntities = new ArrayList<NbtCompound>();
            for (NBTTagCompound tag : packet.getTileEntityTags()) {
                tileEntities.add(NbtBridge.toCore(tag));
            }
            NbtCompound root = LegacyWireCodec.toLegacyRoot(packet.getChunkX(),
                    packet.getChunkZ(), packet.isFullChunk(), packet.getExtractedSize(),
                    buffer, hasSkyLight(), LegacyNumericCodec.LAST_DATA_VERSION_1_12,
                    RegistrySnapshotAdapter.GLOBAL_MAPPER, tileEntities);
            int kind = packet.isFullChunk() ? LegacyCaptureReplay.KIND_BASELINE
                    : LegacyCaptureReplay.KIND_CHUNK_DELTA;
            LegacyCaptureStore.record(kind, packet.getChunkX(), packet.getChunkZ(),
                    -1, root, SEQUENCE.getAndIncrement());
        } catch (CportFormatException e) {
            // a malformed packet must never break the game; keep playing and log
            System.err.println("[ChunkPorter] dropped malformed chunk packet: " + e.getMessage());
        } catch (RuntimeException e) {
            System.err.println("[ChunkPorter] chunk capture failed: " + e);
        }
    }

    /** Hook target: {@code NetHandlerPlayClient.handleUpdateTileEntity} at HEAD. */
    public static void onUpdateTileEntity(Object packetObject) {
        if (!enabled || !(packetObject instanceof SPacketUpdateTileEntity)) {
            return;
        }
        try {
            SPacketUpdateTileEntity packet = (SPacketUpdateTileEntity) packetObject;
            NbtCompound be = NbtBridge.toCore(packet.getNbtCompound());
            LegacyCaptureStore.record(LegacyCaptureReplay.KIND_TILE_ENTITY,
                    packet.getPos().getX(), packet.getPos().getY(), packet.getPos().getZ(),
                    be, SEQUENCE.getAndIncrement());
        } catch (RuntimeException e) {
            System.err.println("[ChunkPorter] tile entity capture failed: " + e);
        }
    }

    private static byte[] copyReadBuffer(SPacketChunkData packet) {
        // getReadBuffer hands out a fresh wrapper each call, so reading the bytes
        // here never disturbs the vanilla handler's own reader
        net.minecraft.network.PacketBuffer buffer = packet.getReadBuffer();
        byte[] copy = new byte[buffer.readableBytes()];
        buffer.readBytes(copy);
        return copy;
    }

    private static boolean hasSkyLight() {
        WorldClient world = Minecraft.getMinecraft().world;
        return world != null && world.provider != null && world.provider.hasSkyLight();
    }
}
