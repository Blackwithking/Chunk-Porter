package com.chunkporter.forge.client.pause;

import com.chunkporter.core.world.ReturnTarget;
import com.chunkporter.forge.world.SourceSession;
import org.apache.logging.log4j.LogManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConnectingScreen;
import net.minecraft.client.gui.screen.MainMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.gui.toasts.SystemToast;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraft.world.storage.SaveFormat;
import net.minecraft.world.storage.WorldInfo;
import net.minecraft.world.WorldSettings;
import org.apache.logging.log4j.Logger;

/**
 * T40 return action: leave the imported world, then reconnect to the recorded
 * server or reopen the recorded save (1.14.4).
 *
 * <p>Ordering is deliberate and mirrors T12's proven import lifecycle:</p>
 *
 * <ol>
 *   <li><b>pre-flight</b> - a missing source save or an unusable address is
 *       reported while the imported world is still open, so a doomed click never
 *       costs the player their session.</li>
 *   <li><b>save and fully close</b> - {@link SourceSession#leave(Minecraft)} is
 *       the same {@code level.disconnect() -> clearLevel()} sequence vanilla's
 *       "Save and Quit to Title" uses (and T12 already uses before creating a
 *       world); it returns only after the integrated server has shut down. The
 *       post-condition is asserted before a connection is attempted, so there is
 *       never a live integrated server next to a new connection.</li>
 *   <li><b>return</b> - multiplayer: a new {@link ConnectingScreen} (1.14.4 has no
 *       static {@code startConnecting}); singleplayer: the vanilla
 *       {@code Minecraft#selectLevel} path, which loads the existing save through
 *       its stored level.dat when {@code SaveFormat#getDataTagFor} finds it.</li>
 *   <li><b>failure recovery</b> - {@link PauseScreenButtons} watches the client
 *       tick: a connection error, a cancelled connect, or a save that never opens
 *       reports the problem and reopens the just-saved imported world. The
 *       fallback of the fallback is the title screen, never a stuck loading
 *       screen.</li>
 * </ol>
 */
public final class ReturnToSource {

    private static final Logger LOGGER = LogManager.getLogger();

    private ReturnToSource() {
    }

    /**
     * Runs the return flow for a button press. Client thread only.
     *
     * @param importedLevelId save-directory id of the world being left, used to
     *                        reopen it when returning fails
     */
    static void start(Minecraft minecraft, ReturnTarget target, String importedLevelId) {
        String problemKey = preflight(minecraft, target);
        if (problemKey != null) {
            report(minecraft, new TranslationTextComponent("gui.chunkporter.return_unavailable",
                    new net.minecraft.util.text.StringTextComponent(target.name()),
                    new TranslationTextComponent(problemKey)));
            return;
        }

        SourceSession.leave(minecraft);
        if (minecraft.getSingleplayerServer() != null || minecraft.getConnection() != null) {
            // Should be unreachable: clearLevel waits for the integrated server.
            // Refuse to connect anyway instead of leaving a half-closed session.
            LOGGER.error("Chunk Porter: not returning to {} while the imported server is still running",
                    target);
            report(minecraft, new TranslationTextComponent("gui.chunkporter.return_busy"));
            minecraft.setScreen(new MainMenuScreen());
            return;
        }

        LOGGER.info("Chunk Porter: imported world closed, returning to {}", target);
        switch (target.kind()) {
            case SERVER:
                connect(minecraft, target, importedLevelId);
                break;
            case SAVE:
            default:
                openSave(minecraft, target.saveName().orElse(""), importedLevelId);
                break;
        }
    }

    /**
     * Validates the target before the imported world is closed.
     *
     * @return a translation key describing the problem, or null when the target
     *         looks usable
     */
    private static String preflight(Minecraft minecraft, ReturnTarget target) {
        switch (target.kind()) {
            case SERVER: {
                String address = target.address().orElse("");
                return parseAddress(address) == null ? "gui.chunkporter.return_bad_address" : null;
            }
            case SAVE:
            default: {
                String saveName = target.saveName().orElse("");
                return minecraft.getLevelSource().levelExists(saveName)
                        ? null : "gui.chunkporter.return_missing_save";
            }
        }
    }

    private static void connect(Minecraft minecraft, ReturnTarget target, String importedLevelId) {
        String address = target.address().orElse("");
        ServerAddress parsed = parseAddress(address);
        if (parsed == null) {
            failAndReopen(minecraft, importedLevelId,
                    new TranslationTextComponent("gui.chunkporter.return_bad_address"));
            return;
        }
        // Watch before connecting: the connection can finish (successfully or
        // not) before the next tick, and the watcher must see the outcome.
        PauseScreenButtons.watchConnection(importedLevelId, target.name());
        ServerData serverData = new ServerData(target.name(), address, false);
        // 1.14.4 has no ConnectScreen.startConnecting: the screen itself opens the
        // connection from its constructor.
        minecraft.setScreen(new ConnectingScreen(new MainMenuScreen(), minecraft, serverData));
    }

    private static void openSave(Minecraft minecraft, String saveName, String importedLevelId) {
        PauseScreenButtons.watchSave(importedLevelId, saveName);
        try {
            reopen(minecraft, saveName);
        } catch (RuntimeException e) {
            LOGGER.error("Chunk Porter: could not open the source save '{}'", saveName, e);
            failAndReopen(minecraft, importedLevelId,
                    new TranslationTextComponent("gui.chunkporter.return_failed", saveName));
        }
    }

    /** Reports a failure and reopens the imported world (title screen if that fails too). */
    static void failAndReopen(Minecraft minecraft, String importedLevelId, ITextComponent reason) {
        report(minecraft, reason);
        reopenImported(minecraft, importedLevelId);
    }

    /**
     * Reopens a save through vanilla's loader: {@code Minecraft#selectLevel} loads
     * the existing save through its stored level.dat when
     * {@code SaveFormat#getDataTagFor} finds it.
     */
    static void reopen(Minecraft minecraft, String levelId) {
        SaveFormat saveFormat = minecraft.getLevelSource();
        WorldInfo info = saveFormat.getDataTagFor(levelId);
        WorldSettings settings = info == null
                ? new WorldSettings(0L, net.minecraft.world.GameType.CREATIVE, true, false,
                        net.minecraft.world.WorldType.FLAT)
                : new WorldSettings(info);
        minecraft.selectLevel(levelId, levelId, settings);
    }

    /** Reopens the just-saved imported world through the vanilla save loader. */
    static void reopenImported(Minecraft minecraft, String importedLevelId) {
        PauseScreenButtons.clearWatch();
        if (importedLevelId == null || importedLevelId.isEmpty()
                || !minecraft.getLevelSource().levelExists(importedLevelId)) {
            LOGGER.error("Chunk Porter: cannot reopen the imported world '{}'", importedLevelId);
            report(minecraft, new TranslationTextComponent("gui.chunkporter.return_failed",
                    importedLevelId == null ? "" : importedLevelId));
            minecraft.setScreen(new MainMenuScreen());
            return;
        }
        LOGGER.info("Chunk Porter: reopening the imported world '{}'", importedLevelId);
        try {
            reopen(minecraft, importedLevelId);
        } catch (RuntimeException e) {
            LOGGER.error("Chunk Porter: reopening the imported world '{}' failed", importedLevelId, e);
            minecraft.setScreen(new MainMenuScreen());
        }
    }

    /** Explicit, non-blocking error: chat line (in game) plus toast, always logged. */
    static void report(Minecraft minecraft, ITextComponent message) {
        LOGGER.warn("Chunk Porter: {}", message.getString());
        if (minecraft.getConnection() != null) {
            minecraft.gui.getChat().addMessage(message);
        }
        SystemToast.addOrUpdate(minecraft.getToasts(), SystemToast.Type.WORLD_BACKUP,
                new TranslationTextComponent("gui.chunkporter.title"), message);
    }

    private static ServerAddress parseAddress(String address) {
        if (address == null || address.trim().isEmpty()) {
            return null;
        }
        try {
            return ServerAddress.parseString(address);
        } catch (RuntimeException e) {
            LOGGER.warn("Chunk Porter: unusable server address '{}'", address, e);
            return null;
        }
    }
}
