package com.chunkporter.neoforge.world;

import com.chunkporter.core.world.SourceMark;
import com.mojang.logging.LogUtils;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.slf4j.Logger;

/**
 * Persists and reads the D20 return mark in the created world.
 *
 * <p>Phase 4 calls {@link #persist(Minecraft, SourceMark)} immediately after
 * {@code Minecraft#doWorldLoad} returns: the integrated server and its overworld
 * exist by then, but the player has not joined yet (doWorldLoad only starts the
 * local login handshake). The mark is flushed to
 * {@code <save>/data/chunkporter_source.dat}, so it survives restarts and is
 * available to T40's pause-screen button.</p>
 */
public final class SourceMarkStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 1.21.1 requires a {@link SavedData.Factory} carrying the deserializer and fixer type. */
    private static final SavedData.Factory<SourceMarkData> FACTORY =
            new SavedData.Factory<SourceMarkData>(SourceMarkData::new, SourceMarkData::load, DataFixTypes.LEVEL);

    private SourceMarkStore() {
    }

    /**
     * Writes the mark into the newly loaded world and flushes it.
     *
     * @return {@code true} when the mark was stored; {@code false} when the world
     *         is not loaded yet (logged, never thrown - the world itself is fine)
     */
    public static boolean persist(Minecraft minecraft, SourceMark mark) {
        ServerLevel overworld = overworld(minecraft);
        if (overworld == null) {
            LOGGER.warn("Chunk Porter: cannot store the source mark, no overworld is loaded yet");
            return false;
        }
        try {
            DimensionDataStorage storage = overworld.getDataStorage();
            SourceMarkData data = storage.computeIfAbsent(FACTORY, SourceMarkData.DATA_NAME);
            data.setMark(mark);
            storage.save();
            return true;
        } catch (RuntimeException e) {
            // The world is already loaded at this point; losing the return mark
            // must not turn a successful import into a failure.
            LOGGER.error("Chunk Porter: failed to store the source mark", e);
            return false;
        }
    }

    /** Reads the mark stored in the currently loaded world, if any. */
    public static Optional<SourceMark> read(Minecraft minecraft) {
        ServerLevel overworld = overworld(minecraft);
        if (overworld == null) {
            return Optional.empty();
        }
        SourceMarkData data = overworld.getDataStorage()
                .get(FACTORY, SourceMarkData.DATA_NAME);
        return data == null ? Optional.empty() : data.mark();
    }

    private static ServerLevel overworld(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        return server == null ? null : server.overworld();
    }
}
