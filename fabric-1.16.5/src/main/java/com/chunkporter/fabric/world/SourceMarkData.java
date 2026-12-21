package com.chunkporter.fabric.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.fabric.capture.McNbt;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * World-scoped persistence of the D20 return mark.
 *
 * <p><b>Why not a level.dat tag?</b> 1.16.5's {@code PrimaryLevelData#createTag}
 * emits only known vanilla fields and {@code LevelStorageAccess#saveDataTag}
 * rebuilds {@code level.dat} from that tag on every save, so a custom root
 * compound would be dropped by the first vanilla save. The supported per-save
 * storage is {@link SavedData}, which the server's {@code DimensionDataStorage}
 * keeps in {@code <save>/data/chunkporter_source.dat}. T40 reads it through
 * {@link SourceMarkStore#read(Minecraft)}.</p>
 *
 * <p>1.16.5 drift vs 1.18+: {@code SavedData} is still the instance style (a
 * {@code SavedData(String id)} constructor plus abstract instance {@code
 * load}/{@code save}); the static-factory shape arrives in 1.18.</p>
 */
public final class SourceMarkData extends SavedData {

    private static final Logger LOGGER = LogManager.getLogger();

    /** Data file name: {@code <save>/data/chunkporter_source.dat}. */
    public static final String DATA_NAME = "chunkporter_source";

    private static final String MARK_KEY = "SourceMark";

    private SourceMark mark;

    public SourceMarkData() {
        super(DATA_NAME);
    }

    /** Instance load per the 1.16 {@code SavedData} contract. */
    @Override
    public void load(CompoundTag tag) {
        CompoundTag markTag = tag.getCompound(MARK_KEY);
        if (!markTag.isEmpty()) {
            try {
                mark = SourceMark.fromNbt(McNbt.convert(markTag));
            } catch (RuntimeException e) {
                LOGGER.warn("Ignoring unreadable Chunk Porter source mark", e);
            }
        }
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
    public CompoundTag save(CompoundTag tag) {
        if (mark != null) {
            tag.put(MARK_KEY, McNbt.toVanilla(mark.toNbt()));
        }
        return tag;
    }
}
