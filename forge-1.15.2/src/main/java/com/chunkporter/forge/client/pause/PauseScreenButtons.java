package com.chunkporter.forge.client.pause;

import com.chunkporter.core.world.PauseButtonPlan;
import com.chunkporter.core.world.ReturnTarget;
import com.chunkporter.core.world.SourceMark;
import com.chunkporter.forge.ChunkPorter;
import com.chunkporter.forge.world.SourceMarkStore;
import org.apache.logging.log4j.LogManager;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.IGuiEventListener;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.DownloadTerrainScreen;
import net.minecraft.client.gui.screen.IngameMenuScreen;
import net.minecraft.client.gui.screen.MainMenuScreen;
import net.minecraft.client.gui.screen.MultiplayerScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.Widget;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.text.TranslationTextComponent;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.Logger;

/**
 * T40: splits the pause menu's "Save and Quit to Title" button into two halves
 * when the current world was created by an import (1.15.2).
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
 * <p><b>Widget API (1.15.2).</b> Forge's {@code GuiScreenEvent.InitGuiEvent.Post}
 * exposes {@code getWidgetList()}, {@code addWidget(...)} and
 * {@code removeWidget(...)}. 1.15.2 buttons are {@code String}-message widgets
 * (no {@code ITextComponent} ctor), so the vanilla split button is found by
 * comparing the resolved translation of the vanilla key against
 * {@link Button#getMessage()}, and our half is built from a freshly resolved
 * translation of its own key.</p>
 *
 * <p><b>Failure watch.</b> After a return is launched, a client-tick watcher
 * observes the outcome: an error or cancelled connect, or a save that never
 * opens, reopens the imported world instead of leaving the player on a loading
 * screen.</p>
 */
@Mod.EventBusSubscriber(modid = ChunkPorter.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PauseScreenButtons {

    private static final Logger LOGGER = LogManager.getLogger();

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
    public static void onScreenInit(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.getGui() instanceof IngameMenuScreen)) {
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
        List<net.minecraft.client.gui.widget.Widget> listeners = event.getWidgetList();
        if (alreadySplit(listeners)) {
            return;
        }
        Button vanilla = findSaveAndQuit(listeners);
        if (vanilla == null) {
            LOGGER.debug("Chunk Porter: pause screen has no save-and-quit button to split");
            return;
        }

        PauseButtonPlan plan = PauseButtonPlan.split(
                vanilla.x, vanilla.y, vanilla.getWidth(), vanilla.getHeight());
        final String importedLevelId = importedLevelId(minecraft);
        final ReturnTarget resolved = target.get();

        Button saveAndQuit = new Button(plan.right().x(), plan.right().y(),
                plan.right().width(), plan.right().height(),
                vanilla.getMessage(), button -> vanilla.onPress());
        saveAndQuit.active = vanilla.active;
        saveAndQuit.visible = vanilla.visible;

        Button returnSource = new Button(plan.left().x(), plan.left().y(),
                plan.left().width(), plan.left().height(),
                new TranslationTextComponent(RETURN_KEY).getString(),
                button -> ReturnToSource.start(minecraft, resolved, importedLevelId));

        event.removeWidget(vanilla);
        event.addWidget(saveAndQuit);
        event.addWidget(returnSource);
        LOGGER.info("Chunk Porter: pause menu offers a return to {} ({}x{} split)",
                resolved, plan.left().width(), plan.right().width());
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || watch == null) {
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
        // 1.15: the save directory is the overworld's save-handler folder.
        ServerWorld overworld = server.getLevel(DimensionType.OVERWORLD);
        if (overworld == null) {
            return null;
        }
        Path root = overworld.getLevelStorage().getFolder().toPath()
                .toAbsolutePath().normalize();
        Path name = root.getFileName();
        return name == null ? null : name.toString();
    }

    private static Button findSaveAndQuit(List<net.minecraft.client.gui.widget.Widget> listeners) {
        // 1.15.2 buttons carry a resolved String, so the vanilla key is matched
        // through its freshly resolved translation (the key has no format args,
        // so both sides resolve to the identical string on the same locale).
        String expected = new TranslationTextComponent(VANILLA_SAVE_QUIT_KEY).getString();
        for (net.minecraft.client.gui.widget.Widget widget : listeners) {
            if (widget instanceof Button) {
                Button button = (Button) widget;
                if (expected.equals(button.getMessage())) {
                    return button;
                }
            }
        }
        return null;
    }

    private static boolean alreadySplit(List<net.minecraft.client.gui.widget.Widget> listeners) {
        String expected = new TranslationTextComponent(RETURN_KEY).getString();
        for (net.minecraft.client.gui.widget.Widget widget : listeners) {
            if (widget instanceof Button && expected.equals(((Button) widget).getMessage())) {
                return true;
            }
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
                if (screen instanceof MainMenuScreen || screen instanceof MultiplayerScreen) {
                    fail(minecraft, "the connection was cancelled");
                    return;
                }
                if (ticks > SERVER_WATCH_TICKS) {
                    fail(minecraft, "the connection timed out");
                    return;
                }
            } else {
                if (ticks > SAVE_STUCK_TICKS && screen instanceof DownloadTerrainScreen) {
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
                    new TranslationTextComponent("gui.chunkporter.return_failed", sourceName));
        }
    }
}
