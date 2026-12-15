package com.chunkporter.core.cport;

/**
 * Raised whenever a {@code .cport} container — or the NBT stream it is built on —
 * violates the format specification (see {@code docs/cport-format.md}). Checked by
 * design: corruption of interchange files is an expected operational condition and
 * callers must handle it, while ordinary filesystem failures surface as
 * {@link java.io.IOException}.
 *
 * <p>The message always names the violation (e.g. {@code "unsupported FormatVersion
 * 2"}). Readers never return partial data, so catching this exception means the whole
 * file was refused.</p>
 */
public class CportFormatException extends Exception {

    private static final long serialVersionUID = 1L;

    public CportFormatException(String message) {
        super(message);
    }

    public CportFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
