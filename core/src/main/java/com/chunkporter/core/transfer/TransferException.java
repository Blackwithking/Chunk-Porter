package com.chunkporter.core.transfer;

/**
 * A framed transfer that cannot be completed as announced. The {@link Reason}
 * is the machine-readable classification the client uses to explain the
 * failure and to drop the partial file.
 */
public final class TransferException extends Exception {

    /** Why a transfer was rejected; stable names for logging and tests. */
    public enum Reason {
        /** The header itself is malformed or internally inconsistent. */
        INVALID_HEADER,
        /** A frame is malformed (bad kind, bad hash text, unsafe name, ...). */
        INVALID_FRAME,
        /** A frame arrived before its prerequisite or after the stream ended. */
        UNEXPECTED_FRAME,
        /** A data frame skipped ahead of the next expected index. */
        OUT_OF_ORDER,
        /** A data frame/header repeated an index or frame already consumed. */
        DUPLICATE,
        /** The announced frame/byte count was not reached, or the file is short. */
        TRUNCATED,
        /** A data frame would push the transfer past its announced size. */
        OVERSIZE,
        /** The SHA-256 of the assembled file differs from the announced hash. */
        HASH_MISMATCH
    }

    private final Reason reason;

    public TransferException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public TransferException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    @Override
    public String toString() {
        return "TransferException[" + reason + "]: " + getMessage();
    }
}
