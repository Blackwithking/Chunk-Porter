package com.chunkporter.neoforge.client.pause;

import com.chunkporter.core.world.PauseButtonPlan;
import com.chunkporter.core.world.ReturnTarget;
import com.chunkporter.core.world.SourceMark;
import com.chunkporter.neoforge.ChunkPorter;
import com.chunkporter.neoforge.world.SourceMarkStore;
import com.mojang.logging.LogUtils;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * T40: splits the pause menu's "Save and Quit to Title" button into two halves
 * when the current world was created by an import.
 *
 * <p><b>Only on imported worlds.</b> No source mark means no widget is touched,
 * so vanilla's pause screen stays pixel-identical. The mark is read from the
 * integrated server through {@link SourceMarkStore}; a multiplayer world (no
 * integrated server) can never have one, and the guard short-circuits before any
 * widget work.</p>
 *
 * <p><b>Geometry.</b> The vanilla button keeps its exact rectangle: the left half
 * becomes {@code gui.chunkporter.return_to_source} and the right half keeps the
 * vanilla save-and-quit action (by delegating to the original button's
 * {@code onPress}). {@link PauseButtonPlan} performs the split and is unit-tested
 * for odd widths.</p>
 *
 * <p><b>Widget API.</b> Forge's {@link ScreenEvent.Init.Post} exposes
 * {@code getListenersList()}, {@code addListener(...)} and
 * {@code removeListener(...)}. Those two consumers are wired by Forge to the
 * screen's own {@code addRenderableWidget}/{@code removeWidget} bookkeeping, so
 * this class needs no Access Transformer and no reflection for the protected
 * {@code Screen} methods.</p>
 *
 * <p><b>Failure watch.</b> After a return is launched, a client-tick watcher
 * observes the outcome: an error or cancelled connect, or a save that never
 * opens, reopens the imported world instead of leaving the player on a loading
 * screen.</p>
 */
@EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class PauseScreenButtons {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Vanilla component key of the local-server "Save and Quit to Title" button. */
    private static final String VANILLA_SAVE_QUIT_KEY = "menu.returnToMenu";

    /** Our return button's language key. */
    private static final String RETURN_KEY = "gui.chunkporter.return_to_source";

    private static final int SERVER_WATCH_TICKS = 20 * 60;
    private static final int SAVE_STUCK_TICKS = 20 * 5;
    private static final int SAVE_WATCH_TICKS = 20 * 20;

    /** Non-null while a return is in flight; client thread only. */
    private static ReturnWatch watch;

    private PauseScreenButtons() {
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isLocalServer()) {
            return;
        }
        Optional<SourceMark> mark = SourceMarkStore.read(minecraft);
        Optional<ReturnTarget> target = ReturnTarget.from(mark);
        if (!target.isPresent()) {
            return;
        }
        List<GuiEventListener> listeners = event.getListenersList();
        if (alreadySplit(listeners)) {
            return;
        }
        Button vanilla = findSaveAndQuit(listeners);
        if (vanilla == null) {
            LOGGER.debug("Chunk Porter: pause screen has no save-and-quit button to split");
            return;
        }

        PauseButtonPlan plan = PauseButtonPlan.split(
                vanilla.getX(), vanilla.getY(), vanilla.getWidth(), vanilla.getHeight());
        final String importedLevelId = importedLevelId(minecraft);
        final ReturnTarget resolved = target.get();

        Button saveAndQuit = Button.builder(vanilla.getMessage(), button -> vanilla.onPress())
                .bounds(plan.right().x(), plan.right().y(),
                        plan.right().width(), plan.right().height())
                .build();
        saveAndQuit.active = vanilla.active;
        saveAndQuit.visible = vanilla.visible;

        Button returnSource = Button.builder(Component.translatable(RETURN_KEY),
                        button -> ReturnToSource.start(minecraft, resolved, importedLevelId))
                .bounds(plan.left().x(), plan.left().y(),
                        plan.left().width(), plan.left().height())
                .build();

        event.removeListener(vanilla);
        event.addListener(saveAndQuit);
        event.addListener(returnSource);
        LOGGER.info("Chunk Porter: pause menu offers a return to {} ({}x{} split)",
                resolved, plan.left().width(), plan.right().width());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (watch == null) {
            return;
        }
        watch.tick(Minecraft.getInstance());
    }

    /** Starts watching a multiplayer reconnect so a failure can reopen the world. */
    static void watchConnection(String importedLevelId, String sourceName) {
        watch = new ReturnWatch(true, importedLevelId, sourceName);
    }

    /** Starts watching a save reopen so a save that never opens can be recovered. */
    static void watchSave(String importedLevelId, String sourceName) {
        watch = new ReturnWatch(false, importedLevelId, sourceName);
    }

    static void clearWatch() {
        watch = null;
    }

    /** Save-directory id of the loaded integrated world, or null outside one. */
    private static String importedLevelId(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return null;
        }
        Path root = server.getWorldPath(LevelResource.ROOT).normalize();
        Path name = root.getFileName();
        return name == null ? null : name.toString();
    }

    private static Button findSaveAndQuit(List<GuiEventListener> listeners) {
        for (GuiEventListener listener : listeners) {
            if (listener instanceof Button) {
                Button button = (Button) listener;
                if (hasKey(button.getMessage(), VANILLA_SAVE_QUIT_KEY)) {
                    return button;
                }
            }
        }
        return null;
    }

    private static boolean alreadySplit(List<GuiEventListener> listeners) {
        for (GuiEventListener listener : listeners) {
            if (listener instanceof Button && hasKey(((Button) listener).getMessage(), RETURN_KEY)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasKey(Component message, String key) {
        if (message.getContents() instanceof TranslatableContents) {
            return key.equals(((TranslatableContents) message.getContents()).getKey());
        }
        return false;
    }

    /**
     * Observes a launched return. Success clears itself; any explicit failure
     * window (vanilla error screen or connect-screen cancellation) or a stuck
     * save load reports the problem and reopens the imported world.
     */
    private static final class ReturnWatch {

        private final boolean server;
        private final String importedLevelId;
        private final String sourceName;
        private int ticks;

        ReturnWatch(boolean server, String importedLevelId, String sourceName) {
            this.server = server;
            this.importedLevelId = importedLevelId;
            this.sourceName = sourceName;
        }

        void tick(Minecraft minecraft) {
            ticks++;
            if (minecraft.level != null && minecraft.getConnection() != null) {
                clearWatch(); // connected/loaded: nothing to recover
                return;
            }
            Screen screen = minecraft.screen;
            if (server) {
                if (screen instanceof DisconnectedScreen) {
                    fail(minecraft, "the connection was refused");
                    return;
                }
                if (screen instanceof TitleScreen || screen instanceof JoinMultiplayerScreen) {
                    fail(minecraft, "the connection was cancelled");
                    return;
                }
                if (ticks > SERVER_WATCH_TICKS) {
                    fail(minecraft, "the connection timed out");
                    return;
                }
            } else {
                if (ticks > SAVE_STUCK_TICKS && screen instanceof GenericMessageScreen) {
                    fail(minecraft, "the source world did not open");
                    return;
                }
                if (ticks > SAVE_WATCH_TICKS) {
                    // Vanilla is showing its own loading/error screen: stop
                    // watching rather than fighting it.
                    clearWatch();
                }
            }
        }

        private void fail(Minecraft minecraft, String reason) {
            LOGGER.warn("Chunk Porter: return to '{}' failed ({}), reopening the imported world '{}'",
                    sourceName, reason, importedLevelId);
            ReturnToSource.failAndReopen(minecraft, importedLevelId,
                    Component.translatable("gui.chunkporter.return_failed", sourceName));
        }
    }
}
