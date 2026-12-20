package com.chunkporter.neoforge.world;

/**
 * Phase 3 seam: writes the imported chunks into the created save before the
 * world is loaded.
 *
 * <p>T13 implements this interface. It runs after phase 1 (source session
 * closed) and phase 2 (unloaded world created) and before phase 4
 * ({@code Minecraft#doWorldLoad}). It may therefore write
 * {@code region/} and {@code entities/} files directly and set the spawn point
 * through {@link CreatedWorld#primaryLevelData()}, without fighting a live
 * {@code ChunkMap}. {@code toOrigin} is the {@code --to-origin} flag: translate
 * the imported range so its centre lands near {@code (0, 0)}.</p>
 *
 * <p>T12 ships a no-op implementation so the lifecycle is runnable end to end.</p>
 */
public interface RegionWriter {

    /**
     * Writes the import into {@code world} while it is unloaded.
     *
     * @param world    the created, unloaded world; its save directory is writable
     * @param toOrigin whether {@code --to-origin} was given
     */
    void write(CreatedWorld world, boolean toOrigin);
}
