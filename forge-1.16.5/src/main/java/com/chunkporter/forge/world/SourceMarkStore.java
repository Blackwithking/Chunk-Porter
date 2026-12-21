package com.chunkporter.forge.world;

import com.chunkporter.core.world.SourceMark;
import com.chunkporter.forge.capture.McNbt;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.RegistryKey;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.storage.DimensionSavedDataManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Persists and reads the D20 return mark in the created world (1.14.4).
 *
 * <p>The mark is flushed to {@code <save>/data/chunkporter_source.dat} through the
 * overworld's {@link DimensionSavedDataManager}, so it survives restarts and is
 * available to T40's pause-screen button.</p>
 */
public final class SourceMarkStore {

    private static final Logger LOGGER = LogManager.getLogger();

    private SourceMarkStore() {
    }

    /**
     * Writes the mark into the newly loaded world and flushes it.
     *
     * @return {@code true} when the mark was stored; {@code false} when the world
     *         is not loaded yet (logged, never thrown - the world itself is fine)
     */
    public static boolean persist(Minecraft minecraft, SourceMark mark) {
        ServerWorld overworld = overworld(minecraft);
        if (overworld == null) {
            LOGGER.warn("Chunk Porter: cannot store the source mark, no overworld is loaded yet");
            return false;
        }
        try {
            DimensionSavedDataManager storage = overworld.getDataStorage();
            SourceMarkData data = storage.computeIfAbsent(
                    new java.util.function.Supplier<SourceMarkData>() {
                        @Override
                        public SourceMarkData get() {
                            return new SourceMarkData();
                        }
                    }, SourceMarkData.DATA_NAME);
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
        ServerWorld overworld = overworld(minecraft);
        if (overworld == null) {
            return Optional.empty();
        }
        SourceMarkData data = overworld.getDataStorage()
                .get(new java.util.function.Supplier<SourceMarkData>() {
                    @Override
                    public SourceMarkData get() {
                        return new SourceMarkData();
                    }
                }, SourceMarkData.DATA_NAME);
        return data == null ? Optional.empty() : data.mark();
    }

    private static ServerWorld overworld(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        return server == null ? null : server.getLevel(World.OVERWORLD);
    }
}
