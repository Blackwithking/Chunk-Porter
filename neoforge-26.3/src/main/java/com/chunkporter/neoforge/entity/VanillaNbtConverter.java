package com.chunkporter.neoforge.entity;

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
        // 26.3 replaced the per-type TAG_* switch with record tag classes.
        if (tag instanceof ByteTag byteTag) {
            return new NbtByte(byteTag.value());
        }
        if (tag instanceof ShortTag shortTag) {
            return new NbtShort(shortTag.value());
        }
        if (tag instanceof IntTag intTag) {
            return new NbtInt(intTag.value());
        }
        if (tag instanceof LongTag longTag) {
            return new NbtLong(longTag.value());
        }
        if (tag instanceof FloatTag floatTag) {
            return new NbtFloat(floatTag.value());
        }
        if (tag instanceof DoubleTag doubleTag) {
            return new NbtDouble(doubleTag.value());
        }
        if (tag instanceof ByteArrayTag byteArrayTag) {
            return new NbtByteArray(byteArrayTag.getAsByteArray());
        }
        if (tag instanceof StringTag stringTag) {
            return new NbtString(stringTag.value());
        }
        if (tag instanceof ListTag listTag) {
            return convertList(listTag, depth);
        }
        if (tag instanceof CompoundTag compoundTag) {
            return convertCompound(compoundTag, depth);
        }
        if (tag instanceof IntArrayTag intArrayTag) {
            return new NbtIntArray(intArrayTag.getAsIntArray());
        }
        if (tag instanceof LongArrayTag longArrayTag) {
            return new NbtLongArray(longArrayTag.getAsLongArray());
        }
        // TAG_End never appears as a value; unknown ids cannot be emitted by
        // the vanilla hierarchy. Drop the field instead of failing the entity.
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
        for (String key : compound.keySet()) {
            NbtTag value = toCoreTag(compound.get(key), depth + 1);
            if (value != null) {
                converted.put(key, value);
            }
        }
        return converted;
    }
}
