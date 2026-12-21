package com.chunkporter.legacy7.capture;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.legacyid.Legacy7WireCodec;
import com.chunkporter.core.legacyid.LegacyCaptureReplay;
import com.chunkporter.core.nbt.NbtCompound;

import com.chunkporter.legacy7.NbtBridge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;

/**
 * Capture callbacks invoked by the ASM transformer at the head of the 1.7.10
 * client packet handlers ({@code handleChunkData} / {@code func_147263_a} for
 * {@code S21PacketChunkData}, {@code handleUpdateTileEntity} /
 * {@code func_147273_a} for {@code S35PacketUpdateTileEntity}; see
 * {@code docs/porting-notes.md} §14). The transformer passes the packet as
 * {@code Object}, so the injected bytecode never references a vanilla member
 * name and works in both the MCP-named dev runtime and the SRG-named production
 * runtime.
 *
 * <p>Layout facts (verified by javap -c against the real 1.7.10 client jar,
 * {@code docs/era-1.7.10.md} §7): the S21 accessors carry the header fields —
 * {@code func_149273_e}/{@code func_149271_f} = chunk x/z,
 * {@code func_149276_g}/{@code func_149270_h} = primary/add bitmaps,
 * {@code func_149274_i} = load-existing flag, and {@code func_149272_d} returns
 * the <b>inflated</b> payload ({@code Chunk.fillChunk} consumes it directly).
 * The S21 payload carries no tile entities: they ride the
 * {@code S35PacketUpdateTileEntity} records merged by
 * {@link LegacyCaptureReplay}.</p>
 *
 * <p>The hook converts the packet into a capture record immediately (while the
 * data is hot) and hands it to {@link LegacyCaptureStore}. Vanilla processing is
 * never blocked or changed: the callback only reads the packet.</p>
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
        if (!enabled || !(packetObject instanceof S21PacketChunkData)) {
            return;
        }
        try {
            S21PacketChunkData packet = (S21PacketChunkData) packetObject;
            int chunkX = packet.func_149273_e();
            int chunkZ = packet.func_149271_f();
            byte[] payload = packet.func_149272_d();
            if (payload == null) {
                return;
            }
            NbtCompound root = Legacy7WireCodec.toLegacyRoot(chunkX, chunkZ,
                    packet.func_149274_i(), packet.func_149276_g(), packet.func_149270_h(),
                    payload, hasSkyLight());
            int kind = packet.func_149274_i() ? LegacyCaptureReplay.KIND_BASELINE
                    : LegacyCaptureReplay.KIND_CHUNK_DELTA;
            LegacyCaptureStore.record(kind, chunkX, chunkZ, -1, root,
                    SEQUENCE.getAndIncrement());
        } catch (CportFormatException e) {
            // a malformed packet must never break the game; keep playing and log
            System.err.println("[ChunkPorter] dropped malformed chunk packet: " + e.getMessage());
        } catch (RuntimeException e) {
            System.err.println("[ChunkPorter] chunk capture failed: " + e);
        }
    }

    /** Hook target: {@code NetHandlerPlayClient.handleUpdateTileEntity} at HEAD. */
    public static void onUpdateTileEntity(Object packetObject) {
        if (!enabled || !(packetObject instanceof S35PacketUpdateTileEntity)) {
            return;
        }
        try {
            S35PacketUpdateTileEntity packet = (S35PacketUpdateTileEntity) packetObject;
            NBTTagCompound tag = packet.getNbtCompound();
            if (tag == null) {
                return;
            }
            NbtCompound be = NbtBridge.toCore(tag);
            LegacyCaptureStore.record(LegacyCaptureReplay.KIND_TILE_ENTITY,
                    packet.getX(), packet.getY(), packet.getZ(),
                    be, SEQUENCE.getAndIncrement());
        } catch (RuntimeException e) {
            System.err.println("[ChunkPorter] tile entity capture failed: " + e);
        }
    }

    /**
     * Whether the skylight arrays follow each section. Matches the reading
     * client's own condition ({@code Chunk.fillChunk} reads skylight when
     * {@code world.provider.hasNoSky} is false); captures are overworld-only in
     * T36, where the flag is always true.
     */
    private static boolean hasSkyLight() {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        return world == null || world.provider == null || !world.provider.hasNoSky;
    }
}
