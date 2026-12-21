package com.chunkporter.fabric.entity;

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
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Copies a vanilla {@link CompoundTag} into the pure-Java NBT model of the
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
    static NbtCompound toCore(CompoundTag tag) {
        NbtTag converted = toCoreTag(tag, 0);
        if (converted instanceof NbtCompound) {
            return (NbtCompound) converted;
        }
        return new NbtCompound();
    }

    private static NbtTag toCoreTag(Tag tag, int depth) {
        if (tag == null || depth > MAX_DEPTH) {
            return null;
        }
        if (tag instanceof ByteTag) {
            return new NbtByte(((ByteTag) tag).getAsByte());
        }
        if (tag instanceof ShortTag) {
            return new NbtShort(((ShortTag) tag).getAsShort());
        }
        if (tag instanceof IntTag) {
            return new NbtInt(((IntTag) tag).getAsInt());
        }
        if (tag instanceof LongTag) {
            return new NbtLong(((LongTag) tag).getAsLong());
        }
        if (tag instanceof FloatTag) {
            return new NbtFloat(((FloatTag) tag).getAsFloat());
        }
        if (tag instanceof DoubleTag) {
            return new NbtDouble(((DoubleTag) tag).getAsDouble());
        }
        if (tag instanceof ByteArrayTag) {
            return new NbtByteArray(((ByteArrayTag) tag).getAsByteArray());
        }
        if (tag instanceof StringTag) {
            return new NbtString(((StringTag) tag).getAsString());
        }
        if (tag instanceof ListTag) {
            return convertList((ListTag) tag, depth);
        }
        if (tag instanceof CompoundTag) {
            return convertCompound((CompoundTag) tag, depth);
        }
        if (tag instanceof IntArrayTag) {
            return new NbtIntArray(((IntArrayTag) tag).getAsIntArray());
        }
        if (tag instanceof LongArrayTag) {
            return new NbtLongArray(((LongArrayTag) tag).getAsLongArray());
        }
        // Unknown ids cannot be emitted by the vanilla hierarchy. Drop the field
        // instead of failing the entity.
        return null;
    }

    private static NbtList convertList(ListTag list, int depth) {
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

    private static NbtCompound convertCompound(CompoundTag compound, int depth) {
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
