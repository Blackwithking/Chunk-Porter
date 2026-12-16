package com.chunkporter.core.anvil;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Typed NBT access for the delta payloads. Unlike the capture model's internal
 * readers (which throw {@link IllegalArgumentException}), a malformed delta is input
 * corruption and surfaces as the checked {@link CportFormatException}.
 */
final class AnvilNbt {

    private AnvilNbt() {
    }

    static int requireInt(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtInt) {
            return ((NbtInt) tag).value();
        }
        throw new CportFormatException("delta payload field " + key
                + " must be a TAG_Int, found " + describe(tag));
    }

    static String requireString(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtString) {
            return ((NbtString) tag).value();
        }
        throw new CportFormatException("delta payload field " + key
                + " must be a TAG_String, found " + describe(tag));
    }

    static byte[] requireBytes(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtByteArray) {
            return ((NbtByteArray) tag).value();
        }
        throw new CportFormatException("delta payload field " + key
                + " must be a TAG_Byte_Array, found " + describe(tag));
    }

    static NbtCompound requireCompound(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtCompound) {
            return (NbtCompound) tag;
        }
        throw new CportFormatException("delta payload field " + key
                + " must be a TAG_Compound, found " + describe(tag));
    }

    static NbtList requireList(NbtCompound compound, String key) throws CportFormatException {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtList) {
            return (NbtList) tag;
        }
        throw new CportFormatException("delta payload field " + key
                + " must be a TAG_List, found " + describe(tag));
    }

    static NbtCompound requireCompoundAt(NbtList list, int index, String where)
            throws CportFormatException {
        NbtTag tag = list.get(index);
        if (tag instanceof NbtCompound) {
            return (NbtCompound) tag;
        }
        throw new CportFormatException(where + " must be a TAG_Compound, found " + describe(tag));
    }

    private static String describe(NbtTag tag) {
        return tag == null ? "missing" : tag.type().toString();
    }
}
