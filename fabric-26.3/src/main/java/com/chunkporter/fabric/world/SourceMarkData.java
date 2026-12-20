package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.fabric.capture.McNbt;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * World-scoped persistence of the D20 return mark.
 *
 * <p><b>Why not a level.dat magic tag?</b> 26.x rebuilds {@code level.dat} from
 * known vanilla fields on every save, so a custom root compound would be dropped.
 * The supported per-save storage is {@link SavedData}. In 26.3 the old
 * {@code DimensionDataStorage}/{@code SavedData.Factory} pair was replaced by
 * {@link SavedDataType} + {@code SavedDataStorage}; the storage writes the codec
 * result under the {@code data} key of
 * {@code <save>/data/chunkporter/chunkporter_source.dat} (the 26.1 data folder
 * layout namespaces saved data per mod). T40 reads it through
 * {@link SourceMarkStore#read(net.minecraft.client.Minecraft)}.</p>
 */
public final class SourceMarkData extends SavedData {

    /** Saved-data id; resolves to {@code <save>/data/chunkporter/chunkporter_source.dat}. */
    public static final Identifier DATA_ID =
            Identifier.fromNamespaceAndPath("chunkporter", "chunkporter_source");

    /** Codec of the inner {@code data} compound written by {@code SavedDataStorage}. */
    public static final Codec<SourceMarkData> CODEC =
            CompoundTag.CODEC.xmap(SourceMarkData::fromTag, SourceMarkData::toTag);

    /** 26.3 saved-data descriptor; vanilla requires the DataFixTypes slot (null = none). */
    public static final SavedDataType<SourceMarkData> TYPE =
            new SavedDataType<SourceMarkData>(DATA_ID, SourceMarkData::new, CODEC, null);

    private static final String MARK_KEY = "SourceMark";

    private SourceMark mark;

    public static SourceMarkData fromTag(CompoundTag tag) {
        SourceMarkData data = new SourceMarkData();
        Optional<CompoundTag> markTag = tag.getCompound(MARK_KEY);
        if (markTag.isPresent() && !markTag.get().isEmpty()) {
            try {
                data.mark = SourceMark.fromNbt(McNbt.convert(markTag.get()));
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Ignoring unreadable Chunk Porter source mark", e);
            }
        }
        return data;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        if (mark != null) {
            tag.put(MARK_KEY, McNbt.toVanilla(mark.toNbt()));
        }
        return tag;
    }

    /** Stores a mark and marks the data dirty; callers flush with {@code saveAndJoin()}. */
    public void setMark(SourceMark mark) {
        this.mark = mark;
        setDirty();
    }

    public Optional<SourceMark> mark() {
        return Optional.ofNullable(mark);
    }
}
