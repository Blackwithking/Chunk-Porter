package com.chunkporter.core.nbt;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Map;

import com.chunkporter.core.cport.CportFormatException;

/**
 * Writes big-endian binary NBT to a raw (uncompressed) stream. The gzip wrapping is
 * handled by the caller (see {@code CportWriter}); this class only knows NBT.
 *
 * <p>Serialization is deterministic: compounds are written in insertion order and
 * lists carry the element type derived from their first element (empty lists are
 * written as element type {@link NbtType#END}, length 0). A string whose
 * modified-UTF-8 encoding exceeds 65 535 bytes is rejected with
 * {@link CportFormatException} rather than leaking a {@code UTFDataFormatException}.</p>
 */
public final class NbtWriter {

    private NbtWriter() {
    }

    /**
     * Writes one named root compound to the stream and flushes the internal buffer.
     * The caller owns (and closes) the stream.
     *
     * @throws CportFormatException if a string cannot fit the NBT modified-UTF-8
     *         string limit
     * @throws java.io.IOException on failures of the underlying stream
     */
    public static void writeRoot(OutputStream raw, String rootName, NbtCompound root)
            throws CportFormatException, IOException {
        if (rootName == null || root == null) {
            throw new IllegalArgumentException("rootName and root must not be null");
        }
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw, 8192));
        try {
            out.writeByte(NbtType.COMPOUND.id());
            writeString(out, rootName);
            writeCompoundPayload(out, root);
            out.flush();
        } catch (java.io.UTFDataFormatException e) {
            throw new CportFormatException("string too long for NBT modified-UTF-8: " + e.getMessage(), e);
        }
    }

    private static void writeCompoundPayload(DataOutputStream out, NbtCompound compound) throws IOException {
        for (Map.Entry<String, NbtTag> entry : compound.entries()) {
            NbtTag tag = entry.getValue();
            out.writeByte(tag.type().id());
            writeString(out, entry.getKey());
            writePayload(out, tag);
        }
        out.writeByte(NbtType.END.id());
    }

    private static void writePayload(DataOutputStream out, NbtTag tag) throws IOException {
        switch (tag.type()) {
            case BYTE:
                out.writeByte(((NbtByte) tag).value());
                break;
            case SHORT:
                out.writeShort(((NbtShort) tag).value());
                break;
            case INT:
                out.writeInt(((NbtInt) tag).value());
                break;
            case LONG:
                out.writeLong(((NbtLong) tag).value());
                break;
            case FLOAT:
                out.writeFloat(((NbtFloat) tag).value());
                break;
            case DOUBLE:
                out.writeDouble(((NbtDouble) tag).value());
                break;
            case BYTE_ARRAY:
                writeByteArray(out, (NbtByteArray) tag);
                break;
            case STRING:
                writeString(out, ((NbtString) tag).value());
                break;
            case LIST:
                writeList(out, (NbtList) tag);
                break;
            case COMPOUND:
                writeCompoundPayload(out, (NbtCompound) tag);
                break;
            case INT_ARRAY:
                writeIntArray(out, (NbtIntArray) tag);
                break;
            case LONG_ARRAY:
                writeLongArray(out, (NbtLongArray) tag);
                break;
            case END:
            default:
                throw new IllegalStateException("tag " + tag.type() + " cannot be serialized as a payload");
        }
    }

    private static void writeList(DataOutputStream out, NbtList list) throws IOException {
        out.writeByte(list.elementType().id());
        out.writeInt(list.size());
        for (NbtTag tag : list) {
            writePayload(out, tag);
        }
    }

    private static void writeByteArray(DataOutputStream out, NbtByteArray array) throws IOException {
        byte[] value = array.value();
        out.writeInt(value.length);
        out.write(value);
    }

    private static void writeIntArray(DataOutputStream out, NbtIntArray array) throws IOException {
        int[] value = array.value();
        out.writeInt(value.length);
        for (int item : value) {
            out.writeInt(item);
        }
    }

    private static void writeLongArray(DataOutputStream out, NbtLongArray array) throws IOException {
        long[] value = array.value();
        out.writeInt(value.length);
        for (long item : value) {
            out.writeLong(item);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        out.writeUTF(value);
    }
}
