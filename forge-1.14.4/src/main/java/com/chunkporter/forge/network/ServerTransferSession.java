package com.chunkporter.forge.network;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

import com.chunkporter.core.transfer.TransferException;
import com.chunkporter.core.transfer.TransferFrame;
import com.chunkporter.core.transfer.TransferHash;
import net.minecraft.entity.player.ServerPlayerEntity;

/**
 * One outbound file transfer to one player: the immutable header/end frames,
 * the read offset of the next data frame and the ack bookkeeping of the
 * streaming window ({@code chunkporter-server.toml}, default 8 frames).
 *
 * <p>All methods run on the server thread. The file is read on demand
 * ({@code frameSizeKiB} bytes per data frame, default 32 KiB) instead of being
 * buffered, so a 100 MB export costs a window of 8 * 32 KiB in memory.</p>
 */
final class ServerTransferSession implements AutoCloseable {

    private final ServerPlayerEntity player;
    private final String fileName;
    private final long byteSize;
    private final int frameBytes;
    private final String sha256Hex;
    private final int totalFrames;
    private final TransferFrame headerFrame;
    private final TransferFrame endFrame;
    private final RandomAccessFile input;

    private int nextIndex;
    private int ackedIndex = -1;
    private boolean endSent;
    private long lastActivityMillis = System.currentTimeMillis();

    ServerTransferSession(ServerPlayerEntity player, Path file, int frameBytes)
            throws IOException, TransferException {
        if (frameBytes < 1 || frameBytes > TransferFrame.MAX_DATA_BYTES) {
            throw new IOException("frame size must be 1.." + TransferFrame.MAX_DATA_BYTES
                    + " bytes, found " + frameBytes);
        }
        this.player = player;
        this.fileName = file.getFileName().toString();
        this.byteSize = Files.size(file);
        this.frameBytes = frameBytes;
        long frameCount = byteSize / frameBytes
                + (byteSize % frameBytes == 0 ? 0L : 1L);
        if (frameCount > Integer.MAX_VALUE) {
            throw new IOException("file is too large to stream in " + frameBytes
                    + "-byte frames: " + byteSize + " bytes");
        }
        this.totalFrames = (int) frameCount;
        this.sha256Hex = TransferHash.hex(file);
        this.headerFrame = TransferFrame.header(fileName, totalFrames, byteSize, sha256Hex);
        this.endFrame = TransferFrame.end(totalFrames, sha256Hex);
        this.input = new RandomAccessFile(file.toFile(), "r");
    }

    ServerPlayerEntity player() {
        return player;
    }

    String fileName() {
        return fileName;
    }

    long byteSize() {
        return byteSize;
    }

    int totalFrames() {
        return totalFrames;
    }

    TransferFrame headerFrame() {
        return headerFrame;
    }

    TransferFrame endFrame() {
        return endFrame;
    }

    int nextIndex() {
        return nextIndex;
    }

    /** Frames dispatched but not acked yet. */
    int outstanding() {
        return nextIndex - (ackedIndex + 1);
    }

    boolean ended() {
        return endSent;
    }

    long lastActivityMillis() {
        return lastActivityMillis;
    }

    /** Reads and returns the next data frame; does not advance the index. */
    TransferFrame nextDataFrame() throws IOException, TransferException {
        long offset = (long) nextIndex * frameBytes;
        int length = (int) Math.min(frameBytes, byteSize - offset);
        byte[] payload = new byte[length];
        input.seek(offset);
        input.readFully(payload);
        return TransferFrame.data(nextIndex, payload);
    }

    void advance() {
        nextIndex++;
        lastActivityMillis = System.currentTimeMillis();
    }

    /**
     * Records an ack. Ignores duplicates/out-of-order acks and indexes past the
     * stream.
     *
     * @return true when the ack advanced the window
     */
    boolean ack(int index) {
        if (index < 0 || index >= totalFrames || index <= ackedIndex) {
            return false;
        }
        ackedIndex = index;
        lastActivityMillis = System.currentTimeMillis();
        return true;
    }

    void markEndSent() {
        endSent = true;
        lastActivityMillis = System.currentTimeMillis();
    }

    @Override
    public void close() {
        try {
            input.close();
        } catch (IOException ignored) {
            // Closing a read handle is best effort.
        }
    }
}
