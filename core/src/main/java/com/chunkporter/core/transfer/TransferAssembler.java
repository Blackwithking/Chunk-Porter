package com.chunkporter.core.transfer;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Consumes HEADER/DATA/END frames in strict order and writes the payload into a
 * {@code .part} file. Nothing is reported as complete until the END frame agrees
 * with the header and the SHA-256 of the assembled file matches the announced
 * value.
 *
 * <p>Ordering is part of the contract (the transfer is used over an ordered
 * channel): a data frame with index lower than the next expected index is a
 * {@link TransferException.Reason#DUPLICATE}, a higher one is an
 * {@link TransferException.Reason#OUT_OF_ORDER} gap, more payload than the
 * header announced is {@link TransferException.Reason#OVERSIZE}, and a short
 * stream is {@link TransferException.Reason#TRUNCATED}. On any failure the
 * caller decides whether to {@link #abort()} (delete the part file) - the
 * assembler never removes a file it did not finish, so a crash mid-transfer can
 * be diagnosed from the leftover.</p>
 *
 * <p>This class is not thread-safe; feed one transfer from one thread.</p>
 */
public final class TransferAssembler implements Closeable {

    private static final int BUFFER_BYTES = 64 * 1024;

    private final Path partFile;
    private final OutputStream out;

    private String fileName;
    private int totalFrames;
    private long totalBytes;
    private String expectedHash;

    private int receivedFrames;
    private long receivedBytes;
    private boolean endReceived;
    private boolean complete;
    private boolean aborted;
    private boolean streamClosed;

    /**
     * Opens {@code partFile} for writing, creating its parent directories.
     *
     * @throws IOException when the file cannot be created/opened
     */
    public TransferAssembler(Path partFile) throws IOException {
        Objects.requireNonNull(partFile, "partFile");
        this.partFile = partFile.toAbsolutePath();
        Path parent = this.partFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        this.out = new BufferedOutputStream(Files.newOutputStream(this.partFile), BUFFER_BYTES);
    }

    /**
     * Consumes the next frame.
     *
     * @throws TransferException when the frame violates the protocol or the final
     *         hash/size check fails
     * @throws IOException when writing the part file fails
     */
    public void accept(TransferFrame frame) throws TransferException, IOException {
        Objects.requireNonNull(frame, "frame");
        if (aborted) {
            throw new TransferException(TransferException.Reason.UNEXPECTED_FRAME,
                    "transfer was aborted");
        }
        if (complete) {
            throw new TransferException(TransferException.Reason.UNEXPECTED_FRAME,
                    "transfer is already complete");
        }
        if (frame.kind() == TransferFrame.Kind.HEADER) {
            acceptHeader(frame);
            return;
        }
        if (frame.kind() == TransferFrame.Kind.DATA) {
            acceptData(frame);
            return;
        }
        acceptEnd(frame);
    }

    private void acceptHeader(TransferFrame frame) throws TransferException {
        if (fileName != null) {
            throw new TransferException(TransferException.Reason.DUPLICATE,
                    "a header was already received for this transfer");
        }
        fileName = frame.fileName();
        totalFrames = frame.totalFrames();
        totalBytes = frame.totalBytes();
        expectedHash = frame.sha256Hex();
    }

    private void acceptData(TransferFrame frame) throws TransferException, IOException {
        if (fileName == null) {
            throw new TransferException(TransferException.Reason.UNEXPECTED_FRAME,
                    "data frame " + frame.index() + " arrived before the header");
        }
        if (endReceived) {
            throw new TransferException(TransferException.Reason.UNEXPECTED_FRAME,
                    "data frame " + frame.index() + " arrived after the end frame");
        }
        if (frame.index() < receivedFrames) {
            throw new TransferException(TransferException.Reason.DUPLICATE,
                    "data frame " + frame.index() + " was already received (next is "
                            + receivedFrames + ")");
        }
        if (frame.index() > receivedFrames) {
            throw new TransferException(TransferException.Reason.OUT_OF_ORDER,
                    "data frame " + frame.index() + " skipped frame " + receivedFrames);
        }
        if (receivedFrames >= totalFrames) {
            throw new TransferException(TransferException.Reason.OVERSIZE,
                    "received more data frames than the announced " + totalFrames);
        }
        byte[] payload = frame.payload();
        if (receivedBytes + payload.length > totalBytes) {
            throw new TransferException(TransferException.Reason.OVERSIZE,
                    "payload would exceed the announced " + totalBytes + " bytes");
        }
        out.write(payload);
        receivedFrames++;
        receivedBytes += payload.length;
    }

    private void acceptEnd(TransferFrame frame) throws TransferException, IOException {
        if (fileName == null) {
            throw new TransferException(TransferException.Reason.UNEXPECTED_FRAME,
                    "end frame arrived before the header");
        }
        if (endReceived) {
            throw new TransferException(TransferException.Reason.DUPLICATE,
                    "a second end frame arrived");
        }
        endReceived = true;
        if (frame.frameCount() != totalFrames) {
            throw new TransferException(TransferException.Reason.TRUNCATED,
                    "end frame reports " + frame.frameCount() + " data frame(s), the header"
                            + " announced " + totalFrames);
        }
        if (receivedFrames != totalFrames) {
            throw new TransferException(TransferException.Reason.TRUNCATED,
                    "received " + receivedFrames + " of " + totalFrames
                            + " announced data frame(s)");
        }
        if (receivedBytes != totalBytes) {
            throw new TransferException(TransferException.Reason.TRUNCATED,
                    "received " + receivedBytes + " of " + totalBytes + " announced byte(s)");
        }
        if (!frame.sha256Hex().equals(expectedHash)) {
            throw new TransferException(TransferException.Reason.HASH_MISMATCH,
                    "end frame hash " + frame.sha256Hex()
                            + " differs from the header hash " + expectedHash);
        }

        flushAndClose();
        long actualSize = Files.size(partFile);
        if (actualSize != totalBytes) {
            throw new TransferException(TransferException.Reason.TRUNCATED,
                    "part file is " + actualSize + " bytes, expected " + totalBytes);
        }
        String actualHash = TransferHash.hex(partFile);
        if (!actualHash.equals(expectedHash)) {
            throw new TransferException(TransferException.Reason.HASH_MISMATCH,
                    "part file SHA-256 " + actualHash + " does not match " + expectedHash);
        }
        complete = true;
    }

    /** Whether the stream and the on-disk hash have both been verified. */
    public boolean isComplete() {
        return complete;
    }

    /** HEADER-provided file name, or {@code null} before the header arrived. */
    public String fileName() {
        return fileName;
    }

    /** The part file this assembler writes; it exists until {@link #commit} or {@link #abort}. */
    public Path partFile() {
        return partFile;
    }

    public int receivedFrames() {
        return receivedFrames;
    }

    public long receivedBytes() {
        return receivedBytes;
    }

    /**
     * The verified result, available only after a successful END frame.
     *
     * @throws TransferException when the stream is incomplete
     */
    public TransferResult complete() throws TransferException {
        if (!complete) {
            throw new TransferException(TransferException.Reason.TRUNCATED,
                    "transfer is not complete yet (received " + receivedFrames + " of "
                            + (fileName == null ? "?" : Integer.toString(totalFrames))
                            + " frame(s), " + receivedBytes + " byte(s))");
        }
        return new TransferResult(fileName, totalBytes, expectedHash);
    }

    /**
     * Closes the part file without deleting it. A file that was not completed is
     * a leftover from an interrupted transfer; startup cleanup removes it. This
     * method is idempotent and never throws.
     */
    @Override
    public void close() {
        flushAndCloseQuietly();
    }

    /**
     * Closes and deletes the part file. Safe to call repeatedly, including after
     * {@link #complete()} (a committed part no longer exists).
     */
    public void abort() {
        aborted = true;
        flushAndCloseQuietly();
        try {
            Files.deleteIfExists(partFile);
        } catch (IOException ignored) {
            // Best effort: a locked leftover is removed by startup cleanup.
        }
    }

    private void flushAndClose() throws IOException {
        if (streamClosed) {
            return;
        }
        streamClosed = true;
        out.flush();
        out.close();
    }

    private void flushAndCloseQuietly() {
        if (streamClosed) {
            return;
        }
        streamClosed = true;
        try {
            out.flush();
        } catch (IOException ignored) {
            // Nothing useful can be done with a flush failure during cleanup.
        }
        try {
            out.close();
        } catch (IOException ignored) {
            // Same as above: cleanup is best effort.
        }
    }
}
