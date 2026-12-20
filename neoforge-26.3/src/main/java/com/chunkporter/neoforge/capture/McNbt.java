package com.chunkporter.neoforge.capture;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtInt;
import com.chunkporter.core.nbt.NbtReader;
import com.chunkporter.core.nbt.NbtString;
import com.chunkporter.core.nbt.NbtWriter;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * Bridges Minecraft's {@link CompoundTag} tree into the pure-Java capture model.
 *
 * <p>Instead of re-implementing a tag-type switch, the conversion writes the vanilla
 * tag with {@link NbtIo} and reads it back with the project's own
 * {@link NbtReader}. Both sides speak the same binary NBT format, so every tag type
 * (including long arrays used by heightmaps) round-trips without a per-type
 * translation table. The cost is a few hundred bytes of transient buffer per chunk
 * packet, which is irrelevant next to the packet itself.</p>
 */
public final class McNbt {

    private McNbt() {
    }

    /** Converts a vanilla compound tag into the capture model's compound. */
    public static NbtCompound convert(CompoundTag tag) {
        if (tag == null) {
            return new NbtCompound();
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);
        try {
            NbtIo.write(tag, new DataOutputStream(buffer));
            NbtReader.Root root = NbtReader.readRoot(new ByteArrayInputStream(buffer.toByteArray()));
            return root.compound();
        } catch (IOException e) {
            throw new IllegalStateException("failed to re-encode a vanilla NBT tag", e);
        } catch (CportFormatException e) {
            throw new IllegalStateException("failed to re-read a re-encoded vanilla NBT tag", e);
        }
    }

    /**
     * Converts a core compound into a vanilla {@link CompoundTag} through the same
     * binary NBT round-trip. Used for small persistence payloads (the D20 source
     * mark), never on chunk hot paths.
     */
    /**
     * 26.3 encodes item stacks through {@link ItemStack#OPTIONAL_CODEC} (data
     * components) instead of the removed {@code ItemStack#save}; the empty stack
     * encodes as an empty compound, matching the old save() contract.
     */
    public static CompoundTag vanillaItemStack(ItemStack stack, HolderLookup.Provider registries) {
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        return (CompoundTag) ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).getOrThrow();
    }

    public static CompoundTag toVanilla(NbtCompound compound) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(256);
        try {
            NbtWriter.writeRoot(buffer, "", compound);
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(buffer.toByteArray())));
        } catch (IOException e) {
            throw new IllegalStateException("failed to encode a core NBT tag as a vanilla tag", e);
        } catch (CportFormatException e) {
            throw new IllegalStateException("failed to encode a core NBT tag", e);
        }
    }

    /**
     * Builds the 1.18-style block-entity compound stored in {@code ChunkBaseline}:
     * world-absolute {@code x}/{@code y}/{@code z} plus a namespaced {@code id}.
     * The wire tag usually carries both already; they are only filled in when the
     * server omitted them (the packet's own type field is authoritative).
     */
    public static NbtCompound blockEntity(BlockPos pos, BlockEntityType<?> type, CompoundTag tag) {
        NbtCompound compound = convert(tag);
        if (!compound.contains("x")) {
            compound.put("x", new NbtInt(pos.getX()));
        }
        if (!compound.contains("y")) {
            compound.put("y", new NbtInt(pos.getY()));
        }
        if (!compound.contains("z")) {
            compound.put("z", new NbtInt(pos.getZ()));
        }
        if (!compound.contains("id") && type != null) {
            Identifier key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
            if (key != null) {
                compound.put("id", new NbtString(key.toString()));
            }
        }
        return compound;
    }
}
