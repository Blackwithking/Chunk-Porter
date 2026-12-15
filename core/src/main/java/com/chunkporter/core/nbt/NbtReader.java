package com.chunkporter.core.nbt;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UTFDataFormatException;
import java.util.Arrays;
import java.util.zip.ZipException;

import com.chunkporter.core.cport.CportFormatException;

/**
 * Reads big-endian binary NBT from a raw (uncompressed) stream. The gzip wrapping is
 * handled by the caller (see {@code CportReader}); this class only knows NBT.
 *
 * <p>Every failure mode is reported as {@link CportFormatException} — a truncated
 * stream, a bad tag id, a negative list/array length, trailing garbage after the
 * root compound, or nesting beyond {@link #MAX_DEPTH}. {@link EOFException} never
 * leaks out and no partially-built compound is ever returned.</p>
 */
public final class NbtReader {

    /** Maximum nesting depth of compounds and lists; deeper input is rejected. */
    public static final int MAX_DEPTH = 512;

    /** Initial page size used when buffering array payloads (anti-claimed-length-OOM). */
    private static final int ARRAY_PAGE = 8192;

    private final DataInputStream in;

    private NbtReader(DataInputStream in) {
        this.in = in;
    }

    /** A read root: its name and its compound payload. */
    public static final class Root {

        private final String name;
        private final NbtCompound compound;

        Root(String name, NbtCompound compound) {
            this.name = name;
            this.compound = compound;
        }

        /** The name the root compound was serialized with (may be empty, never null). */
        public String name() {
            return name;
        }

        /** The root compound payload. */
        public NbtCompound compound() {
            return compound;
        }
    }

    /**
     * Reads exactly one named root compound from the stream and requires the stream
     * to be exhausted afterwards.
     *
     * @throws CportFormatException on any format violation, including truncation
     *         (originating as {@code EOFException}), malformed modified-UTF-8,
     *         corrupt compressed data from the underlying stream, a non-compound
     *         root, trailing garbage, or excessive nesting
     * @throws java.io.IOException only for genuine I/O failures on the underlying stream
     */
    public static Root readRoot(InputStream raw) throws CportFormatException, IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(raw, ARRAY_PAGE));
        NbtReader reader = new NbtReader(in);
        try {
            int rootId = in.read();
            if (rootId == -1) {
                throw new CportFormatException("empty stream: expected a TAG_Compound root");
            }
            if (rootId != NbtType.COMPOUND.id()) {
                throw new CportFormatException(
                        "root tag must be TAG_Compound (id 10), found id " + rootId);
            }
            String name = reader.readString();
            NbtCompound compound = reader.readCompoundPayload(0);
            int trailing = in.read();
            if (trailing != -1) {
                throw new CportFormatException(
                        "trailing garbage after root compound (unexpected byte " + trailing + ")");
            }
            return new Root(name, compound);
        } catch (EOFException e) {
            throw new CportFormatException("truncated NBT stream: input ended before the root compound was complete", e);
        } catch (UTFDataFormatException e) {
            throw new CportFormatException("malformed modified-UTF-8 string: " + e.getMessage(), e);
        } catch (ZipException e) {
            throw new CportFormatException("corrupt compressed data: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new CportFormatException("I/O error while reading NBT: " + e.getMessage(), e);
        }
    }

    private void checkDepth(int depth) throws CportFormatException {
        if (depth > MAX_DEPTH) {
            throw new CportFormatException(
                    "NBT nesting deeper than " + MAX_DEPTH + " compounds/lists is rejected");
        }
    }

    private NbtCompound readCompoundPayload(int depth) throws IOException, CportFormatException {
        checkDepth(depth);
        NbtCompound compound = new NbtCompound();
        while (true) {
            int id = in.read();
            if (id == -1) {
                throw new EOFException();
            }
            if (id == NbtType.END.id()) {
                return compound;
            }
            NbtType type = NbtType.byId(id);
            if (type == null) {
                throw new CportFormatException("unknown tag id " + id + " inside compound");
            }
            String key = readString();
            compound.put(key, readPayload(type, depth + 1));
        }
    }

    private NbtTag readPayload(NbtType type, int depth) throws IOException, CportFormatException {
        switch (type) {
            case BYTE:
                return new NbtByte(in.readByte());
            case SHORT:
                return new NbtShort(in.readShort());
            case INT:
                return new NbtInt(in.readInt());
            case LONG:
                return new NbtLong(in.readLong());
            case FLOAT:
                return new NbtFloat(in.readFloat());
            case DOUBLE:
                return new NbtDouble(in.readDouble());
            case BYTE_ARRAY:
                return new NbtByteArray(readBytePayload(checkLength(in.readInt(), "byte array")));
            case STRING:
                return new NbtString(readString());
            case LIST:
                return readListPayload(depth);
            case COMPOUND:
                return readCompoundPayload(depth);
            case INT_ARRAY:
                return new NbtIntArray(readIntPayload(checkLength(in.readInt(), "int array")));
            case LONG_ARRAY:
                return new NbtLongArray(readLongPayload(checkLength(in.readInt(), "long array")));
            case END:
            default:
                throw new CportFormatException("tag type " + type + " cannot appear as a payload");
        }
    }

    private NbtList readListPayload(int depth) throws IOException, CportFormatException {
        checkDepth(depth);
        int elementId = in.read();
        if (elementId == -1) {
            throw new EOFException();
        }
        NbtType elementType = NbtType.byId(elementId);
        if (elementType == null) {
            throw new CportFormatException("invalid list element tag id " + elementId);
        }
        int length = checkLength(in.readInt(), "list");
        if (elementType == NbtType.END && length != 0) {
            throw new CportFormatException("a list of TAG_End must have length 0, found " + length);
        }
        NbtList list = new NbtList();
        for (int i = 0; i < length; i++) {
            list.add(readPayload(elementType, depth + 1));
        }
        return list;
    }

    private int checkLength(int length, String what) throws CportFormatException {
        if (length < 0) {
            throw new CportFormatException("negative " + what + " length: " + length);
        }
        return length;
    }

    private String readString() throws IOException {
        return in.readUTF();
    }

    /**
     * Array payloads are buffered page-wise with doubling growth: the buffer only
     * grows as real bytes arrive, so a tiny file claiming a huge array fails with a
     * truncation error instead of an OutOfMemoryError.
     */
    private byte[] readBytePayload(int length) throws IOException {
        byte[] out = new byte[Math.min(length, ARRAY_PAGE)];
        int filled = 0;
        while (filled < length) {
            if (filled == out.length) {
                int grown = (int) Math.min(2L * out.length, length);
                out = Arrays.copyOf(out, grown);
            }
            int n = in.read(out, filled, Math.min(length - filled, out.length - filled));
            if (n == -1) {
                throw new EOFException();
            }
            filled += n;
        }
        return out;
    }

    private int[] readIntPayload(int length) throws IOException {
        int[] out = new int[Math.min(length, ARRAY_PAGE)];
        int filled = 0;
        while (filled < length) {
            if (filled == out.length) {
                int grown = (int) Math.min(2L * out.length, length);
                out = Arrays.copyOf(out, grown);
            }
            for (int i = filled; i < Math.min(length, out.length); i++) {
                out[i] = in.readInt();
            }
            filled = Math.min(length, out.length);
        }
        return out;
    }

    private long[] readLongPayload(int length) throws IOException {
        long[] out = new long[Math.min(length, ARRAY_PAGE)];
        int filled = 0;
        while (filled < length) {
            if (filled == out.length) {
                int grown = (int) Math.min(2L * out.length, length);
                out = Arrays.copyOf(out, grown);
            }
            for (int i = filled; i < Math.min(length, out.length); i++) {
                out[i] = in.readLong();
            }
            filled = Math.min(length, out.length);
        }
        return out;
    }
}
