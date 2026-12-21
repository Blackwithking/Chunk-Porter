package com.chunkporter.forge.world;

import com.chunkporter.core.nbt.NbtCompound;
import com.chunkporter.core.nbt.NbtDouble;
import com.chunkporter.core.nbt.NbtList;
import com.chunkporter.core.nbt.NbtTag;
import java.util.Map;

/**
 * Shared entity-list helpers for the 1.15.2 target. The 1.18-style chunk composer
 * itself was replaced by {@link Legacy15Composer}; these two statics survive
 * because {@code ExportPipeline} distributes entities through them.
 */
final class ChunkNbtComposer {

    private ChunkNbtComposer() {
    }

    /** The canonical entity list (empty when the exporter wrote none). */
    static NbtList entities(NbtCompound canonical) {
        NbtTag tag = canonical.get("Entities");
        if (tag == null) {
            return new NbtList();
        }
        if (!(tag instanceof NbtList)) {
            throw new IllegalArgumentException("canonical chunk field 'Entities'"
                    + " must be a TAG_List, found " + tag.type());
        }
        return (NbtList) tag;
    }

    /** Translates an entity list by a whole number of blocks (defensive copy). */
    static NbtList translateEntities(NbtList entities, int blockShiftX, int blockShiftZ) {
        NbtList out = new NbtList();
        for (NbtTag tag : entities) {
            if (!(tag instanceof NbtCompound)) {
                throw new IllegalArgumentException("canonical entity must be a TAG_Compound");
            }
            NbtCompound entity = copy((NbtCompound) tag);
            translatePosition(entity, blockShiftX, blockShiftZ);
            out.add(entity);
        }
        return out;
    }

    private static void translatePosition(NbtCompound entity, int dx, int dz) {
        if (dx == 0 && dz == 0) {
            return;
        }
        NbtTag posTag = entity.get("Pos");
        if (!(posTag instanceof NbtList)) {
            return;
        }
        NbtList pos = (NbtList) posTag;
        if (pos.size() < 3) {
            return;
        }
        NbtTag xTag = pos.get(0);
        NbtTag zTag = pos.get(2);
        if (!(xTag instanceof NbtDouble) || !(zTag instanceof NbtDouble)) {
            return;
        }
        NbtList moved = new NbtList();
        moved.add(new NbtDouble(((NbtDouble) xTag).value() + dx));
        moved.add(pos.get(1));
        moved.add(new NbtDouble(((NbtDouble) zTag).value() + dz));
        entity.put("Pos", moved);
    }

    private static NbtCompound copy(NbtCompound source) {
        NbtCompound out = new NbtCompound();
        for (Map.Entry<String, NbtTag> entry : source.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }
}
