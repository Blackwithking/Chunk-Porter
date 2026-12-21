package com.chunkporter.forge.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import com.chunkporter.core.transfer.PartFileLifecycle;
import com.chunkporter.core.transfer.TransferAssembler;
import com.chunkporter.core.transfer.TransferFrame;
import com.chunkporter.core.transfer.TransferResult;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.Logger;

/**
 * Client half of the channel: turns HEADER/DATA/END frames into a verified
 * {@code .cport} in {@code <gameDir>/chunkporter/exports/}.
 *
 * <p>Frames are written into {@code exports/tmp/<name>.<id>.part}, one ack per
 * written frame. On END the assembler re-reads the part file, checks the
 * announced SHA-256 and only then is the file moved onto its final name with
 * {@link PartFileLifecycle#commit}. Any failure deletes the part file and
 * reports the reason in chat; the final exports directory never sees a partial
 * file.</p>
 *
 * <p>All handlers run on the client main thread, so the receiver needs no
 * synchronization.</p>
 */
public final class ClientTransferReceiver {

    private static final String EXPORTS_DIR = "chunkporter/exports";

    private static final Logger LOGGER = LogManager.getLogger();

    private static final ClientTransferReceiver INSTANCE = new ClientTransferReceiver();

    private static final AtomicLong TRANSFER_IDS =
            new AtomicLong(System.currentTimeMillis());

    private TransferAssembler assembler;
    private String pendingName;

    private ClientTransferReceiver() {
    }

    public static ClientTransferReceiver get() {
        return INSTANCE;
    }

    /** {@code <gameDir>/chunkporter/exports}; also used by the startup cleanup. */
    static Path exportsDirectory() {
        return FMLPaths.GAMEDIR.get().resolve(EXPORTS_DIR);
    }

    public void onHeader(TransferFrame frame) {
        discardCurrent("a new transfer started");
        try {
            Path partFile = PartFileLifecycle.partFile(exportsDirectory(),
                    frame.fileName(), TRANSFER_IDS.incrementAndGet());
            assembler = new TransferAssembler(partFile);
            pendingName = frame.fileName();
            LOGGER.info("Chunk Porter: receiving {} ({} frame(s), {} bytes)",
                    frame.fileName(), frame.totalFrames(), frame.totalBytes());
        } catch (IOException | RuntimeException e) {
            assembler = null;
            pendingName = null;
            fail(frame.fileName(), e);
        }
    }

    public void onData(TransferFrame frame) {
        TransferAssembler current = assembler;
        if (current == null) {
            LOGGER.warn("Chunk Porter: ignoring data frame {} without a header",
                    frame.index());
            return;
        }
        try {
            current.accept(frame);
        } catch (Exception e) {
            String name = pendingName;
            assembler = null;
            pendingName = null;
            current.abort();
            fail(name, e);
            return;
        }
        ChunkPorterChannel.CHANNEL.sendToServer(new TransferAckMessage(frame.index()));
    }

    public void onEnd(TransferFrame frame) {
        TransferAssembler current = assembler;
        if (current == null) {
            LOGGER.warn("Chunk Porter: ignoring an end frame without a header");
            return;
        }
        String name = pendingName;
        assembler = null;
        pendingName = null;
        try {
            current.accept(frame);
            TransferResult result = current.complete();
            Path target = PartFileLifecycle.commit(current.partFile(),
                    PartFileLifecycle.targetFile(exportsDirectory(), result.fileName()));
            ITextComponent line = new TranslationTextComponent("commands.chunkporter.transfer.received",
                    target.getFileName(), humanBytes(result.byteSize()));
            chat(line);
            LOGGER.info("[Chunk Porter] server export received: {} ({} bytes, SHA-256 verified)",
                    target.getFileName(), result.byteSize());
            ITextComponent hint = new TranslationTextComponent("commands.chunkporter.transfer.import_hint",
                    target.getFileName());
            chat(hint);
        } catch (Exception e) {
            current.abort();
            fail(name, e);
        }
    }

    public void onAbort(String reason) {
        boolean hadTransfer = assembler != null;
        discardCurrent("the server aborted the transfer");
        if (hadTransfer) {
            chat(new TranslationTextComponent("commands.chunkporter.transfer.aborted", reason));
        }
        LOGGER.warn("Chunk Porter: server transfer aborted: {}", reason);
    }

    private void discardCurrent(String why) {
        if (assembler == null) {
            return;
        }
        LOGGER.info("Chunk Porter: dropping transfer {} because {}", pendingName, why);
        assembler.abort();
        assembler = null;
        pendingName = null;
    }

    private void fail(String context, Exception cause) {
        String detail = cause.getMessage() == null
                ? cause.getClass().getSimpleName() : cause.getMessage();
        ITextComponent line = context == null
                ? new TranslationTextComponent("commands.chunkporter.transfer.failed", detail)
                : new TranslationTextComponent("commands.chunkporter.transfer.failed_context",
                        context, detail);
        chat(line);
        LOGGER.warn("[Chunk Porter] server transfer failed"
                + (context == null ? "" : " (" + context + ")") + ": " + detail, cause);
    }

    private static void chat(ITextComponent line) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui != null) {
            minecraft.gui.getChat().addMessage(line);
        }
    }

    private static String humanBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", value);
        }
        value /= 1024.0;
        if (value < 1024.0) {
            return String.format(Locale.ROOT, "%.1f MB", value);
        }
        return String.format(Locale.ROOT, "%.1f GB", value / 1024.0);
    }
}
