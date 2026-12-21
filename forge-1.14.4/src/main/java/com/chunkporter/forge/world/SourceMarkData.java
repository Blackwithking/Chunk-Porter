package com.chunkporter.forge.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.forge.capture.McNbt;
import java.util.Optional;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.world.storage.WorldSavedData;

/**
 * World-scoped persistence of the D20 return mark (1.14.4 {@link WorldSavedData}).
 *
 * <p><b>Why a SavedData and not a level.dat tag?</b> {@code WorldInfo#createTag}
 * emits only known vanilla fields, so a custom root compound inside
 * {@code level.dat} would be dropped by the first vanilla save. Forge's supported
 * per-save storage is {@link WorldSavedData}, which the server's
 * {@link net.minecraft.world.storage.DimensionSavedDataManager} keeps in
 * {@code <save>/data/chunkporter_source.dat}. T40 reads it through
 * {@link SourceMarkStore#read(Minecraft)}.</p>
 */
public final class SourceMarkData extends WorldSavedData {

    /** Data file name: {@code <save>/data/chunkporter_source.dat}. */
    public static final String DATA_NAME = "chunkporter_source";

    private static final String MARK_KEY = "SourceMark";

    private SourceMark mark;

    public SourceMarkData() {
        super(DATA_NAME);
    }

    /** Stores a mark and marks the data dirty; callers flush with {@code DimensionSavedDataManager#save()}. */
    public void setMark(SourceMark mark) {
        this.mark = mark;
        setDirty();
    }

    public Optional<SourceMark> mark() {
        return Optional.ofNullable(mark);
    }

    @Override
    public CompoundNBT save(CompoundNBT tag) {
        if (mark != null) {
            tag.put(MARK_KEY, McNbt.toVanilla(mark.toNbt()));
        }
        return tag;
    }

    @Override
    public void load(CompoundNBT tag) {
        CompoundNBT markTag = tag.getCompound(MARK_KEY);
        if (!markTag.isEmpty()) {
            try {
                this.mark = SourceMark.fromNbt(McNbt.convert(markTag));
            } catch (RuntimeException e) {
                org.apache.logging.log4j.LogManager.getLogger().warn(
                        "Ignoring unreadable Chunk Porter source mark", e);
            }
        }
    }
}
