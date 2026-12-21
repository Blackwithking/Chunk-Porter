package com.chunkporter.legacy12;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtWriter;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

/**
 * Converts between the vanilla 1.12.2 NBT classes and the pure-Java {@code core}
 * NBT model by serializing through the standard compressed NBT stream format
 * ({@code CompressedStreamTools.writeCompressed} / {@code readCompressed} against
 * {@code NbtReader}/{@code NbtWriter}). Both sides are full deep copies; the
 * vanilla side stays inside the loader module (core must never touch
 * {@code net.minecraft}). This avoids per-type accessors, several of which the
 * 1.12.2 mappings do not expose (e.g. {@code NBTTagLongArray}).
 */
public final class NbtBridge {

    private NbtBridge() {
    }

    /** Vanilla {@code NBTTagCompound} → core {@code NbtCompound} (deep copy). */
    public static NbtCompound toCore(NBTTagCompound vanilla) {
        if (vanilla == null) {
            return null;
        }
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            CompressedStreamTools.writeCompressed(vanilla, buffer);
            return NbtReader.readRoot(
                    new GZIPInputStream(new ByteArrayInputStream(buffer.toByteArray()), 4096))
                    .compound();
        } catch (IOException | CportFormatException e) {
            throw new IllegalStateException("NBT bridge: vanilla compound cannot be "
                    + "re-serialized: " + e.getMessage(), e);
        }
    }

    /** Core {@code NbtCompound} → vanilla {@code NBTTagCompound} (deep copy). */
    public static NBTTagCompound toVanilla(NbtCompound core) {
        if (core == null) {
            return null;
        }
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            NbtWriter.writeRoot(buffer, "", core);
            return CompressedStreamTools.readCompressed(
                    new ByteArrayInputStream(buffer.toByteArray()));
        } catch (IOException | CportFormatException e) {
            throw new IllegalStateException("NBT bridge: core compound cannot be "
                    + "re-serialized: " + e.getMessage(), e);
        }
    }
}
