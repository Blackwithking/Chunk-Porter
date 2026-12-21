package com.chunkporter.forge.capture;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.CompressedStreamTools;

/**
 * Bridges Minecraft's {@link CompoundNBT} tree into the pure-Java capture model.
 *
 * <p>Instead of re-implementing a tag-type switch, the conversion writes the vanilla
 * tag with {@link CompressedStreamTools} and reads it back with the project's own
 * {@link NbtReader}. Both sides speak the same binary NBT format, so every tag type
 * (including long arrays used by heightmaps) round-trips without a per-type
 * translation table. The cost is a few hundred bytes of transient buffer per chunk
 * packet, which is irrelevant next to the packet itself.</p>
 */
public final class McNbt {

    private McNbt() {
    }

    /** Converts a vanilla compound tag into the capture model's compound. */
    public static NbtCompound convert(CompoundNBT tag) {
        if (tag == null) {
            return new NbtCompound();
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);
        try {
            CompressedStreamTools.write(tag, new DataOutputStream(buffer));
            NbtReader.Root root = NbtReader.readRoot(new ByteArrayInputStream(buffer.toByteArray()));
            return root.compound();
        } catch (IOException e) {
            throw new IllegalStateException("failed to re-encode a vanilla NBT tag", e);
        } catch (CportFormatException e) {
            throw new IllegalStateException("failed to re-read a re-encoded vanilla NBT tag", e);
        }
    }

    /**
     * Converts a core compound into a vanilla {@link CompoundNBT} through the same
     * binary NBT round-trip. Used for small persistence payloads (the D20 source
     * mark), never on chunk hot paths.
     */
    public static CompoundNBT toVanilla(NbtCompound compound) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);
        try {
            NbtWriter.writeRoot(buffer, "", compound);
            return CompressedStreamTools.read(new DataInputStream(new ByteArrayInputStream(buffer.toByteArray())));
        } catch (IOException e) {
            throw new IllegalStateException("failed to encode a core NBT tag as a vanilla tag", e);
        } catch (CportFormatException e) {
            throw new IllegalStateException("failed to encode a core NBT tag", e);
        }
    }

    /**
     * Builds the canonical block-entity compound stored in {@code ChunkBaseline}:
     * world-absolute {@code x}/{@code y}/{@code z} plus a namespaced {@code id}.
     *
     * <p>A 1.14.4 {@code ClientboundLevelChunkPacket#getBlockEntitiesTags()} tag already carries
     * its world-absolute {@code x}/{@code y}/{@code z} ints (vanilla offsets the
     * section-local coordinates into the chunk when writing the packet) and, for
     * most block entities, the {@code id} string. The method only fills a missing
     * {@code id} with the sentinel name so preflight can still classify the entry.</p>
     */
    public static NbtCompound blockEntity(CompoundNBT tag) {
        NbtCompound compound = convert(tag);
        if (!compound.contains("id")) {
            compound.put("id", new NbtString("chunkporter:unknown_block_entity"));
        }
        return compound;
    }
}
