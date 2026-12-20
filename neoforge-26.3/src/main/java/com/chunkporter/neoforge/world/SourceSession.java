package com.chunkporter.neoforge.world;

import com.chunkporter.core.world.SourceMark;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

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
            // getWorldPath(ROOT) is "<save>/." - normalize before taking the name.
            Path root = server.getWorldPath(LevelResource.ROOT).normalize();
            Path fileName = root.getFileName();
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
     * shut down. Mirrors {@code PauseScreen#onDisconnect} minus the destination
     * screen: the caller immediately loads the created world.
     */
    public static void leave(Minecraft minecraft) {
        if (minecraft.level == null) {
            return;
        }
        boolean local = minecraft.getSingleplayerServer() != null;
        // 26.3 ClientLevel#disconnect takes the quit message component.
        minecraft.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        if (local) {
            // 1.21.1: GenericDirtMessageScreen was replaced by GenericMessageScreen and
            // Minecraft.clearLevel(...) by clearClientLevel(Screen).
            minecraft.clearClientLevel(new GenericMessageScreen(
                    Component.translatable("menu.savingLevel")));
        } else {
            minecraft.clearClientLevel(null);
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
