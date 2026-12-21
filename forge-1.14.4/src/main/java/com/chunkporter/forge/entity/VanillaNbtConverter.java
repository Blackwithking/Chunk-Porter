package com.chunkporter.forge.entity;

import com.chunkporter.core.nbt.NbtByte;
import com.chunkporter.core.nbt.NbtByteArray;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtFloat;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtIntArray;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtLong;
import com.chunkporter.core.nbt.NbtLongArray;
import com.chunkporter.core.nbt.NbtShort;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtTag;
import net.minecraft.nbt.ByteArrayNBT;
import net.minecraft.nbt.ByteNBT;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.DoubleNBT;
import net.minecraft.nbt.FloatNBT;
import net.minecraft.nbt.IntArrayNBT;
import net.minecraft.nbt.IntNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.LongArrayNBT;
import net.minecraft.nbt.LongNBT;
import net.minecraft.nbt.ShortNBT;
import net.minecraft.nbt.StringNBT;
import net.minecraft.nbt.INBT;

/**
 * Copies a vanilla {@link CompoundNBT} into the pure-Java NBT model of the
 * {@code core} module, so a captured entity can be written into a {@code .cport}
 * container without the core module ever seeing a Minecraft type.
 *
 * <p><b>Everything is copied verbatim.</b> Key names, tag types and values are
 * preserved; no {@code DataFixer} runs on export. A field that belongs to a
 * newer data version therefore travels unchanged and is fixed up (or ignored)
 * by the importer's own DFU, exactly like the chunk retention rule in
 * {@code docs/cport-format.md}.</p>
 *
 * <p>The copy is recursive, so a depth cap matching vanilla NBT's own read limit
 * (512) stops a pathological modded tag from overflowing the stack; the whole
 * offending field is dropped (never partially copied).</p>
 */
final class VanillaNbtConverter {

    /** Vanilla refuses to read NBT nested deeper than this; we stop copying there. */
    private static final int MAX_DEPTH = 512;

    private VanillaNbtConverter() {
    }

    /**
     * Converts a compound. Returns a fresh empty compound when the input is not
     * convertible (which cannot happen for a tag produced by
     * {@code Entity#saveWithoutId}); the caller always receives a non-null value.
     */
    static NbtCompound toCore(CompoundNBT tag) {
        NbtTag converted = toCoreTag(tag, 0);
        if (converted instanceof NbtCompound) {
            return (NbtCompound) converted;
        }
        return new NbtCompound();
    }

    private static NbtTag toCoreTag(net.minecraft.nbt.INBT tag, int depth) {
        if (tag == null || depth > MAX_DEPTH) {
            return null;
        }
        if (tag instanceof net.minecraft.nbt.ByteNBT) {
            return new NbtByte(((net.minecraft.nbt.ByteNBT) tag).getAsByte());
        }
        if (tag instanceof net.minecraft.nbt.ShortNBT) {
            return new NbtShort(((net.minecraft.nbt.ShortNBT) tag).getAsShort());
        }
        if (tag instanceof net.minecraft.nbt.IntNBT) {
            return new NbtInt(((net.minecraft.nbt.IntNBT) tag).getAsInt());
        }
        if (tag instanceof net.minecraft.nbt.LongNBT) {
            return new NbtLong(((net.minecraft.nbt.LongNBT) tag).getAsLong());
        }
        if (tag instanceof net.minecraft.nbt.FloatNBT) {
            return new NbtFloat(((net.minecraft.nbt.FloatNBT) tag).getAsFloat());
        }
        if (tag instanceof net.minecraft.nbt.DoubleNBT) {
            return new NbtDouble(((net.minecraft.nbt.DoubleNBT) tag).getAsDouble());
        }
        if (tag instanceof net.minecraft.nbt.ByteArrayNBT) {
            return new NbtByteArray(((net.minecraft.nbt.ByteArrayNBT) tag).getAsByteArray());
        }
        if (tag instanceof net.minecraft.nbt.StringNBT) {
            return new NbtString(((net.minecraft.nbt.StringNBT) tag).getAsString());
        }
        if (tag instanceof ListNBT) {
            return convertList((ListNBT) tag, depth);
        }
        if (tag instanceof CompoundNBT) {
            return convertCompound((CompoundNBT) tag, depth);
        }
        if (tag instanceof net.minecraft.nbt.IntArrayNBT) {
            return new NbtIntArray(((net.minecraft.nbt.IntArrayNBT) tag).getAsIntArray());
        }
        if (tag instanceof net.minecraft.nbt.LongArrayNBT) {
            return new NbtLongArray(((net.minecraft.nbt.LongArrayNBT) tag).getAsLongArray());
        }
        // Unknown ids cannot be emitted by the vanilla hierarchy. Drop the field
        // instead of failing the entity.
        return null;
    }

    private static NbtList convertList(ListNBT list, int depth) {
        NbtList converted = new NbtList();
        for (int i = 0; i < list.size(); i++) {
            NbtTag element = toCoreTag(list.get(i), depth + 1);
            if (element == null) {
                // A heterogeneous/unknown list cannot be represented by the core
                // model; drop the field rather than emit an invalid list.
                return null;
            }
            converted.add(element);
        }
        return converted;
    }

    private static NbtCompound convertCompound(CompoundNBT compound, int depth) {
        NbtCompound converted = new NbtCompound();
        for (String key : compound.getAllKeys()) {
            NbtTag value = toCoreTag(compound.get(key), depth + 1);
            if (value != null) {
                converted.put(key, value);
            }
        }
        return converted;
    }
}
