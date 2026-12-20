package com.chunkporter.neoforge.world;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Placeholder {@link RegionWriter} until T13 lands: logs the seam call and
 * writes nothing, so the four-phase lifecycle can be run end to end.
 */
public final class NoopRegionWriter implements RegionWriter {

    public static final NoopRegionWriter INSTANCE = new NoopRegionWriter();

    private static final Logger LOGGER = LogUtils.getLogger();

    private NoopRegionWriter() {
    }

    @Override
    public void write(CreatedWorld world, boolean toOrigin) {
        LOGGER.info("Chunk Porter: no region writer installed yet (T13); world '{}' created empty"
                        + " (file={}, center={},{} toOrigin={}, save={})",
                world.levelId(), world.importFile(), world.centerX(), world.centerZ(),
                toOrigin, world.saveDir());
    }
}
