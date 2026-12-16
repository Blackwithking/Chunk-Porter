package com.chunkporter.core.transfer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One frame of a chunked {@code .cport} transfer (see {@code docs/transfer.md}).
 *
 * <p>A transfer is exactly one {@link Kind#HEADER}, {@code totalFrames}
 * {@link Kind#DATA} frames and one {@link Kind#END}. The frame is transport
 * agnostic: {@link #encode()} / {@link #decode(byte[])} define the wire form,
 * and the Forge channel simply carries the encoded frame bytes.</p>
 *
 * <p>Wire layout (all integers big-endian, hash as 64 lower-case ASCII hex
 * characters):</p>
 *
 * <pre>
 * HEADER: kind 0 | nameLen:int | name:nameLen UTF-8 | totalFrames:int |
 *         totalBytes:long | sha256:64
 * DATA  : kind 1 | index:int | payloadLen:int | payload:payloadLen
 * END   : kind 2 | frameCount:int | sha256:64
 * </pre>
 *
 * <p>Frame overhead therefore is {@code 81 + nameLen} bytes for the header
 * (minimum 82 for a 1-character name), exactly {@code 9} bytes per data frame
 * and exactly {@code 69} bytes for the end frame; raw data payload never
 * exceeds {@link #MAX_DATA_BYTES} (32 KiB).</p>
 */
public final class TransferFrame {

    /** The three frame kinds of the transfer protocol. */
    public enum Kind {
        HEADER,
        DATA,
        END
    }

    /** Maximum raw data bytes carried by one DATA frame. */
    public static final int MAX_DATA_BYTES = 32 * 1024;

    /** Maximum file-name length accepted in a HEADER frame. */
    public static final int MAX_FILE_NAME_LENGTH = 128;

    /** Wire overhead of a HEADER frame before the file name. */
    public static final int WIRE_HEADER_BASE_OVERHEAD = 1 + 4 + 4 + 8 + TransferHash.HEX_LENGTH;

    /** Exact wire overhead of a DATA frame. */
    public static final int WIRE_DATA_OVERHEAD = 1 + 4 + 4;

    /** Exact wire overhead of an END frame. */
    public static final int WIRE_END_OVERHEAD = 1 + 4 + TransferHash.HEX_LENGTH;

    /** Upper bound for any encoded frame; used as a defensive decode limit. */
    public static final int MAX_ENCODED_BYTES = WIRE_DATA_OVERHEAD + MAX_DATA_BYTES;

    private static final int KIND_HEADER = 0;
    private static final int KIND_DATA = 1;
    private static final int KIND_END = 2;

    /** A plain file name: no separators, no leading dot, ends in {@code .cport}. */
    private static final Pattern SAFE_FILE_NAME =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.cport");

    private final Kind kind;
    private final String fileName;
    private final int totalFrames;
    private final long totalBytes;
    private final String sha256Hex;
    private final int index;
    private final byte[] payload;
    private final int frameCount;

    private TransferFrame(Kind kind, String fileName, int totalFrames, long totalBytes,
                          String sha256Hex, int index, byte[] payload, int frameCount) {
        this.kind = kind;
        this.fileName = fileName;
        this.totalFrames = totalFrames;
        this.totalBytes = totalBytes;
        this.sha256Hex = sha256Hex;
        this.index = index;
        this.payload = payload;
        this.frameCount = frameCount;
    }

    /**
     * Creates the single HEADER frame announcing the file.
     *
     * @param fileName   plain name, e.g. {@code server-minecraft_overworld-r4_0_0-1.cport}
     * @param totalFrames number of DATA frames that follow
     * @param totalBytes  exact file size in bytes
     * @param sha256Hex   SHA-256 of the file, 64 hex characters
     */
    public static TransferFrame header(String fileName, int totalFrames, long totalBytes,
                                       String sha256Hex) throws TransferException {
        if (!isSafeFileName(fileName)) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "unsafe file name '" + fileName + "'");
        }
        if (totalFrames < 0) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "totalFrames must be >= 0, found " + totalFrames);
        }
        if (totalBytes < 0) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "totalBytes must be >= 0, found " + totalBytes);
        }
        if (totalBytes == 0 && totalFrames != 0) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "an empty file must announce 0 frames, found " + totalFrames);
        }
        if (totalBytes > 0 && totalFrames == 0) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "a non-empty file must announce at least one frame");
        }
        long minimumFrames = totalBytes / MAX_DATA_BYTES
                + (totalBytes % MAX_DATA_BYTES == 0 ? 0L : 1L);
        if (totalBytes > 0 && totalFrames < minimumFrames) {
            throw new TransferException(TransferException.Reason.INVALID_HEADER,
                    "announced " + totalFrames + " frame(s) cannot carry " + totalBytes
                            + " bytes; at least " + minimumFrames + " are needed");
        }
        return new TransferFrame(Kind.HEADER, fileName, totalFrames, totalBytes,
                requireHash(sha256Hex), 0, null, 0);
    }

    /** Creates one DATA frame; the payload must be 1..{@value #MAX_DATA_BYTES} bytes. */
    public static TransferFrame data(int index, byte[] payload) throws TransferException {
        if (index < 0) {
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "data index must be >= 0, found " + index);
        }
        if (payload == null || payload.length == 0) {
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "data frame " + index + " carries no payload");
        }
        if (payload.length > MAX_DATA_BYTES) {
            throw new TransferException(TransferException.Reason.OVERSIZE,
                    "data frame " + index + " is " + payload.length + " bytes,"
                            + " the maximum is " + MAX_DATA_BYTES);
        }
        return new TransferFrame(Kind.DATA, null, 0, 0L, null, index,
                payload.clone(), 0);
    }

    /** Creates the single END frame; {@code frameCount} is the number of DATA frames sent. */
    public static TransferFrame end(int frameCount, String sha256Hex) throws TransferException {
        if (frameCount < 0) {
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "end frameCount must be >= 0, found " + frameCount);
        }
        return new TransferFrame(Kind.END, null, 0, 0L, requireHash(sha256Hex), 0, null,
                frameCount);
    }

    /** Decodes a frame from its wire form. */
    public static TransferFrame decode(byte[] bytes) throws TransferException {
        if (bytes == null || bytes.length == 0) {
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "empty frame");
        }
        if (bytes.length > MAX_ENCODED_BYTES) {
            throw new TransferException(TransferException.Reason.OVERSIZE,
                    "encoded frame is " + bytes.length + " bytes, the maximum is "
                            + MAX_ENCODED_BYTES);
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
            int kind = in.readUnsignedByte();
            switch (kind) {
                case KIND_HEADER: {
                    int nameLength = in.readInt();
                    if (nameLength < 1 || nameLength > MAX_FILE_NAME_LENGTH) {
                        throw new TransferException(TransferException.Reason.INVALID_HEADER,
                                "header name length " + nameLength + " is out of range");
                    }
                    byte[] nameBytes = new byte[nameLength];
                    in.readFully(nameBytes);
                    String name = new String(nameBytes, StandardCharsets.UTF_8);
                    int frames = in.readInt();
                    long size = in.readLong();
                    String hash = readHash(in);
                    return header(name, frames, size, hash);
                }
                case KIND_DATA: {
                    int index = in.readInt();
                    int length = in.readInt();
                    if (length < 1 || length > MAX_DATA_BYTES) {
                        throw new TransferException(TransferException.Reason.OVERSIZE,
                                "data payload length " + length + " is out of range");
                    }
                    byte[] payload = new byte[length];
                    in.readFully(payload);
                    return data(index, payload);
                }
                case KIND_END: {
                    int frames = in.readInt();
                    String hash = readHash(in);
                    return end(frames, hash);
                }
                default:
                    throw new TransferException(TransferException.Reason.INVALID_FRAME,
                            "unknown frame kind " + kind);
            }
        } catch (IOException e) {
            // Reading from a byte array cannot fail for I/O, but a truncated array
            // surfaces as EOFException here and must be rejected explicitly.
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "truncated frame", e);
        }
    }

    /**
     * Whether {@code value} is a plain, safe {@code .cport} file name: letters,
     * digits, dot, dash and underscore, no path separator and no leading dot.
     */
    public static boolean isSafeFileName(String value) {
        return value != null
                && value.length() <= MAX_FILE_NAME_LENGTH
                && SAFE_FILE_NAME.matcher(value).matches()
                && !value.contains("..");
    }

    public Kind kind() {
        return kind;
    }

    /** HEADER only: the announced file name. */
    public String fileName() {
        return fileName;
    }

    /** HEADER only: number of DATA frames that follow. */
    public int totalFrames() {
        return totalFrames;
    }

    /** HEADER only: exact file size in bytes. */
    public long totalBytes() {
        return totalBytes;
    }

    /** HEADER and END: lower-case SHA-256 hex. */
    public String sha256Hex() {
        return sha256Hex;
    }

    /** DATA only: zero-based frame index. */
    public int index() {
        return index;
    }

    /** DATA only: defensive copy of the raw payload. */
    public byte[] payload() {
        return payload == null ? null : payload.clone();
    }

    /** END only: number of DATA frames the sender actually sent. */
    public int frameCount() {
        return frameCount;
    }

    /** The exact number of bytes {@link #encode()} produces. */
    public int wireSize() {
        switch (kind) {
            case HEADER:
                return WIRE_HEADER_BASE_OVERHEAD
                        + fileName.getBytes(StandardCharsets.UTF_8).length;
            case DATA:
                return WIRE_DATA_OVERHEAD + payload.length;
            default:
                return WIRE_END_OVERHEAD;
        }
    }

    /** Encodes this frame to its transport-independent wire form. */
    public byte[] encode() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(wireSize());
            DataOutputStream out = new DataOutputStream(bytes);
            switch (kind) {
                case HEADER:
                    out.writeByte(KIND_HEADER);
                    byte[] name = fileName.getBytes(StandardCharsets.UTF_8);
                    out.writeInt(name.length);
                    out.write(name);
                    out.writeInt(totalFrames);
                    out.writeLong(totalBytes);
                    out.write(sha256Hex.getBytes(StandardCharsets.US_ASCII));
                    break;
                case DATA:
                    out.writeByte(KIND_DATA);
                    out.writeInt(index);
                    out.writeInt(payload.length);
                    out.write(payload);
                    break;
                default:
                    out.writeByte(KIND_END);
                    out.writeInt(frameCount);
                    out.write(sha256Hex.getBytes(StandardCharsets.US_ASCII));
                    break;
            }
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            // A ByteArrayOutputStream never throws.
            throw new IllegalStateException("in-memory frame encoding failed", e);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TransferFrame)) {
            return false;
        }
        TransferFrame other = (TransferFrame) o;
        return kind == other.kind
                && totalFrames == other.totalFrames
                && totalBytes == other.totalBytes
                && index == other.index
                && frameCount == other.frameCount
                && (fileName == null ? other.fileName == null : fileName.equals(other.fileName))
                && (sha256Hex == null ? other.sha256Hex == null
                        : sha256Hex.equals(other.sha256Hex))
                && Arrays.equals(payload, other.payload);
    }

    @Override
    public int hashCode() {
        int result = kind.hashCode();
        result = 31 * result + (fileName == null ? 0 : fileName.hashCode());
        result = 31 * result + totalFrames;
        result = 31 * result + (int) (totalBytes ^ (totalBytes >>> 32));
        result = 31 * result + (sha256Hex == null ? 0 : sha256Hex.hashCode());
        result = 31 * result + index;
        result = 31 * result + Arrays.hashCode(payload);
        result = 31 * result + frameCount;
        return result;
    }

    @Override
    public String toString() {
        switch (kind) {
            case HEADER:
                return "HEADER{" + fileName + ", frames=" + totalFrames
                        + ", bytes=" + totalBytes + ", sha256=" + sha256Hex + "}";
            case DATA:
                return "DATA{index=" + index + ", bytes=" + payload.length + "}";
            default:
                return "END{frames=" + frameCount + ", sha256=" + sha256Hex + "}";
        }
    }

    private static String requireHash(String sha256Hex) throws TransferException {
        if (!TransferHash.isHexDigest(sha256Hex)) {
            throw new TransferException(TransferException.Reason.INVALID_FRAME,
                    "SHA-256 must be 64 hexadecimal characters, found '"
                            + sha256Hex + "'");
        }
        return sha256Hex.toLowerCase(Locale.ROOT);
    }

    private static String readHash(DataInputStream in) throws IOException, TransferException {
        byte[] hashBytes = new byte[TransferHash.HEX_LENGTH];
        in.readFully(hashBytes);
        String hash = new String(hashBytes, StandardCharsets.US_ASCII);
        return requireHash(hash);
    }
}
