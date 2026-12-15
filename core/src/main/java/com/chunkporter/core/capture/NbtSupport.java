package com.chunkporter.core.capture;

import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;

/**
 * Small typed-access helpers shared by the capture model's {@code fromNbt} readers.
 * These are internal cache/serialization readers, so malformed input is reported as
 * {@link IllegalArgumentException} (the checked {@code CportFormatException} belongs
 * to the interchange container, not to this internal capture format).
 */
final class NbtSupport {

    private NbtSupport() {
    }

    static int requireInt(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtInt) {
            return ((NbtInt) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_Int, found " + describe(tag));
    }

    static long requireLong(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtLong) {
            return ((NbtLong) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_Long, found " + describe(tag));
    }

    static String requireString(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtString) {
            return ((NbtString) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_String, found " + describe(tag));
    }

    static byte[] requireBytes(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtByteArray) {
            return ((NbtByteArray) tag).value();
        }
        throw new IllegalArgumentException(key + " must be a TAG_Byte_Array, found " + describe(tag));
    }

    static NbtCompound requireCompound(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtCompound) {
            return (NbtCompound) tag;
        }
        throw new IllegalArgumentException(key + " must be a TAG_Compound, found " + describe(tag));
    }

    static NbtList requireList(NbtCompound compound, String key) {
        NbtTag tag = compound.get(key);
        if (tag instanceof NbtList) {
            return (NbtList) tag;
        }
        throw new IllegalArgumentException(key + " must be a TAG_List, found " + describe(tag));
    }

    static NbtCompound requireListCompound(NbtList list, int index, String where) {
        NbtTag tag = list.get(index);
        if (tag instanceof NbtCompound) {
            return (NbtCompound) tag;
        }
        throw new IllegalArgumentException(where + " must be a TAG_Compound, found " + describe(tag));
    }

    static String describe(NbtTag tag) {
        return tag == null ? "missing" : tag.type().toString();
    }
}
