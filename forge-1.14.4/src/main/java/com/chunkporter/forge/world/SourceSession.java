package com.chunkporter.forge.world;

import com.chunkporter.core.world.SourceMark;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.DownloadTerrainScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Phase 1 of the import lifecycle: capture the D20 return mark while the source
 * session is still alive, then close that session the way vanilla's
 * "Save and Quit to Title" does.
 *
 * <p>The mark must be taken before anything else, because both
 * {@code Minecraft#getSingleplayerServer()} and {@code #getCurrentServer()} go
 * away with the session. After {@link #leave(Minecraft)} returns, the source
 * integrated server has fully shut down (that is what {@code clearLevel} waits
 * for), so the world-creation phase runs with no active integrated server.</p>
 */
public final class SourceSession {

    private static final Logger LOGGER = LogManager.getLogger();

    private SourceSession() {
    }

    /**
     * Captures where the user currently is.
     *
     * @throws IllegalStateException when no world or server is open
     */
    public static SourceMark capture(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            // 1.14: the save directory is the save-handler folder of the overworld
            // (all levels share one SaveHandler).
            ServerWorld overworld = server.getLevel(DimensionType.OVERWORLD);
            Path root = overworld == null ? null
                    : overworld.getLevelStorage().getFolder().toPath().toAbsolutePath().normalize();
            Path fileName = root == null ? null : root.getFileName();
            String saveName = fileName == null ? "unknown" : fileName.toString();
            return SourceMark.save(saveName, System.currentTimeMillis());
        }
        ServerData serverData = minecraft.getCurrentServer();
        if (serverData != null) {
            String name = serverData.name == null || serverData.name.trim().isEmpty()
                    ? serverData.ip : serverData.name;
            String address = serverData.ip == null ? "" : serverData.ip;
            return SourceMark.server(name, address, System.currentTimeMillis());
        }
        throw new IllegalStateException(
                "no source session: join a world or server before importing");
    }

    /**
     * Disconnects from the current session and waits for its integrated server to
     * shut down. Mirrors {@code IngameMenuScreen}'s "Save and Quit" minus the
     * destination screen: the caller immediately loads the created world.
     */
    public static void leave(Minecraft minecraft) {
        if (minecraft.level == null) {
            return;
        }
        boolean local = minecraft.getSingleplayerServer() != null;
        minecraft.level.disconnect();
        if (local) {
            minecraft.clearLevel(new DownloadTerrainScreen());
        } else {
            minecraft.clearLevel();
        }
    }

    /**
     * Removes a half-created save directory, but only when it holds nothing but
     * the session lock (i.e. this import created it and wrote nothing yet).
     */
    static void deleteUnusedWorldIfEmpty(Path worldDir) {
        if (worldDir == null || !Files.isDirectory(worldDir)) {
            return;
        }
        boolean onlyLock = true;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(worldDir)) {
            for (Path entry : stream) {
                if (!"session.lock".equals(entry.getFileName().toString())) {
                    onlyLock = false;
                    break;
                }
            }
        } catch (IOException e) {
            return;
        }
        if (!onlyLock) {
            return;
        }
        try (Stream<Path> walk = Files.walk(worldDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort cleanup of our own scratch directory
                }
            });
        } catch (IOException ignored) {
            // best-effort cleanup of our own scratch directory
        }
    }
}
