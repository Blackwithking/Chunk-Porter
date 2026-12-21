package com.chunkporter.forge.world;

import org.apache.logging.log4j.LogManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.server.integrated.IntegratedServer;

import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.IChunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.apache.logging.log4j.Logger;

/**
 * The relight wait wired into {@link WorldCreator}'s {@code beforePlayerJoin} seam.
 *
 * <p>Imported chunks are written with {@code isLightOn = false}, so the target light
 * engine must recompute their light before a player can safely stand in them. This
 * waiter runs after {@code Minecraft#selectLevel} (the integrated server and its
 * levels exist, the local login handshake has started but not completed):</p>
 *
 * <ol>
 *   <li>on the client thread it polls via {@code Minecraft#managedBlock}, so the
 *       client keeps pumping its task queue while the integrated server works;</li>
 *   <li>on the server thread it force-loads every imported chunk
 *       ({@code getChunk(..., ChunkStatus.FULL, true)});</li>
 *   <li>it succeeds only when, for two consecutive polls, every imported chunk reports
 *       {@code IChunk#isLightCorrect()} (the value serialized as
 *       {@code isLightOn}) and {@code ServerWorldLightManager#hasLightWork()} is false.</li>
 * </ol>
 *
 * <p>A timeout is an explicit failure: it names the still-dark chunks and throws
 * {@link IllegalStateException}; the importer reports it and never silently lets the
 * player into a half-lit world.</p>
 */
public final class RelightWaiter {

    /** 1.15 dimension id string for logging. */
    private static String dimName(DimensionType type) {
        net.minecraft.util.ResourceLocation name = DimensionType.getName(type);
        return name == null ? "unknown" : name.toString();
    }

    /** How long the light engine may take before the import is declared failed. */
    public static final long DEFAULT_TIMEOUT_MILLIS = 60_000L;

    /** Consecutive clean polls required, so a brief gap between light tasks cannot win. */
    private static final int REQUIRED_CLEAN_POLLS = 2;

    /** Poll spacing on the client thread (pumped with {@code managedBlock}). */
    private static final long POLL_INTERVAL_MILLIS = 50L;

    private static final Logger LOGGER = LogManager.getLogger();

    private RelightWaiter() {
    }

    /**
     * Blocks the client thread until the imported chunks are lit, or fails.
     *
     * @throws IllegalStateException when the integrated server or the dimension never
     *         becomes available, or the light engine does not converge in time
     */
    public static void await(Minecraft minecraft, DimensionType dimension,
                             List<ChunkPos> chunks, long timeoutMillis) {
        if (minecraft == null) {
            throw new IllegalArgumentException("minecraft must not be null");
        }
        if (chunks.isEmpty()) {
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            throw new IllegalStateException("Chunk Porter: the integrated server is not"
                    + " available for the relight wait");
        }
        final long deadline = Util.getMillis() + Math.max(1L, timeoutMillis);

        ServerWorld level = awaitLevel(minecraft, server, dimension, deadline);
        LOGGER.info("Chunk Porter: waiting for the light engine to relight {} imported chunk(s)"
                + " in {} (timeout {} ms)", chunks.size(), dimName(dimension), timeoutMillis);

        int cleanPolls = 0;
        LightReport last = null;
        while (true) {
            LightReport report = poll(minecraft, server, dimension, chunks, deadline);
            last = report;
            if (report.litCount == chunks.size() && !report.lightWork) {
                cleanPolls++;
                if (cleanPolls >= REQUIRED_CLEAN_POLLS) {
                    LOGGER.info("Chunk Porter: relight converged: {}/{} chunk(s) isLightOn,"
                            + " no pending light work in {}",
                            report.litCount, chunks.size(), dimName(dimension));
                    return;
                }
            } else {
                cleanPolls = 0;
            }
            if (Util.getMillis() >= deadline) {
                String dark = report.darkChunks.isEmpty() ? "<none>"
                        : String.join(", ", report.darkChunks);
                LOGGER.error("Chunk Porter: light engine did not converge within {} ms"
                                + " ({}/{} lit, pendingLightWork={}, dark=[{}]); import aborted",
                        timeoutMillis, report.litCount, chunks.size(), report.lightWork, dark);
                throw new IllegalStateException("light engine did not converge within "
                        + timeoutMillis + " ms for " + chunks.size() + " imported chunk(s): "
                        + report.litCount + " lit, pending light work " + report.lightWork
                        + (report.darkChunks.isEmpty() ? "" : ", still dark: " + dark));
            }
            final long nextPoll = Util.getMillis() + POLL_INTERVAL_MILLIS;
            minecraft.managedBlock(new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return Util.getMillis() >= nextPoll;
                }
            });
        }
    }

    private static ServerWorld awaitLevel(Minecraft minecraft, final IntegratedServer server,
                                          final DimensionType dimension, final long deadline) {
        ServerWorld level = server.getLevel(dimension);
        if (level != null) {
            return level;
        }
        minecraft.managedBlock(new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return server.getLevel(dimension) != null || Util.getMillis() >= deadline;
            }
        });
        level = server.getLevel(dimension);
        if (level == null) {
            throw new IllegalStateException("Chunk Porter: the imported dimension "
                    + dimName(dimension) + " is not loaded by the integrated server");
        }
        return level;
    }

    /** Runs one check on the server thread and waits for its result. */
    private static LightReport poll(Minecraft minecraft, final IntegratedServer server,
                                    final DimensionType dimension, final List<ChunkPos> chunks,
                                    final long deadline) {
        final AtomicReference<LightReport> result = new AtomicReference<LightReport>();
        final boolean[] finished = new boolean[1];
        server.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ServerWorld level = server.getLevel(dimension);
                    if (level == null) {
                        result.set(new LightReport(0, true,
                                Collections.singletonList("dimension " + dimName(dimension)
                                        + " not loaded")));
                        return;
                    }
                    int lit = 0;
                    List<String> dark = new ArrayList<String>();
                    for (ChunkPos pos : chunks) {
                        IChunk chunk = level.getChunk(pos.x, pos.z, ChunkStatus.FULL, true);
                        if (chunk != null && chunk.isLightCorrect()) {
                            lit++;
                        } else {
                            dark.add(pos.x + "," + pos.z);
                        }
                    }
                    result.set(new LightReport(lit, level.getChunkSource().getLightEngine().hasLightWork(), dark));
                } catch (RuntimeException e) {
                    LOGGER.error("Chunk Porter: relight poll failed on the server thread", e);
                    result.set(new LightReport(0, true,
                            Collections.singletonList("poll failed: " + e)));
                } finally {
                    finished[0] = true;
                }
            }
        });
        minecraft.managedBlock(new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return finished[0] || Util.getMillis() >= deadline;
            }
        });
        LightReport report = result.get();
        if (report == null) {
            throw new IllegalStateException("Chunk Porter: the integrated server did not run"
                    + " the relight check before the timeout expired");
        }
        return report;
    }

    /** One server-side observation of the imported chunks. */
    private static final class LightReport {

        final int litCount;
        final boolean lightWork;
        final List<String> darkChunks;

        LightReport(int litCount, boolean lightWork, List<String> darkChunks) {
            this.litCount = litCount;
            this.lightWork = lightWork;
            this.darkChunks = darkChunks;
        }
    }
}
