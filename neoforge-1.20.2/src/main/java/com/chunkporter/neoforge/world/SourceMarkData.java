package com.chunkporter.neoforge.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.neoforge.capture.McNbt;
import com.mojang.logging.LogUtils;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

/**
 * World-scoped persistence of the D20 return mark.
 *
 * <p><b>Why not a level.dat ForgeData tag?</b> 1.20.1/1.21.1 have no {@code ForgeData} on
 * level data: {@code PrimaryLevelData#createTag} emits only known vanilla fields
 * and {@code LevelStorageAccess#saveDataTag} rebuilds {@code level.dat} from that
 * tag on every save, so a custom root compound would be dropped by the first
 * vanilla save. Forge's supported per-save storage is {@link SavedData}, which the
 * server's {@link DimensionDataStorage} keeps in
 * {@code <save>/data/chunkporter_source.dat}. T40 reads it through
 * {@link SourceMarkStore#read(Minecraft)}.</p>
 */
public final class SourceMarkData extends SavedData {

    /** Data file name: {@code <save>/data/chunkporter_source.dat}. */
    public static final String DATA_NAME = "chunkporter_source";

    private static final String MARK_KEY = "SourceMark";

    private SourceMark mark;

    public static SourceMarkData load(CompoundTag tag, HolderLookup.Provider registries) {
        SourceMarkData data = new SourceMarkData();
        CompoundTag markTag = tag.getCompound(MARK_KEY);
        if (!markTag.isEmpty()) {
            try {
                data.mark = SourceMark.fromNbt(McNbt.convert(markTag));
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Ignoring unreadable Chunk Porter source mark", e);
            }
        }
        return data;
    }

    /** Stores a mark and marks the data dirty; callers flush with {@code DimensionDataStorage#save()}. */
    public void setMark(SourceMark mark) {
        this.mark = mark;
        setDirty();
    }

    public Optional<SourceMark> mark() {
        return Optional.ofNullable(mark);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (mark != null) {
            tag.put(MARK_KEY, McNbt.toVanilla(mark.toNbt()));
        }
        return tag;
    }
}
