package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.world.WorldNaming;
import com.chunkporter.forge.config.ImportConfig;
import com.chunkporter.forge.world.IntoCurrentImporter;
import com.chunkporter.forge.world.RegionWriterImpl;
import com.chunkporter.forge.world.RelightWaiter;
import com.chunkporter.forge.world.WorldCreator;
import com.chunkporter.forge.world.WorldGenerator;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;

/**
 * {@code /chunkporter import <file> [--into-current] [--at <x> <z> | --to-origin]
 * [--name <name>]}.
 *
 * <p>Two paths:</p>
 *
 * <ul>
 *   <li><b>new world</b> (T12/T13): create an unloaded save, let
 *       {@link RegionWriterImpl} fill it, then load it. {@code --name} overrides the
 *       generated world name.</li>
 *   <li><b>{@code --into-current}</b> (T14): {@link IntoCurrentImporter} saves and quits
 *       the open singleplayer world, backs up every region/entities file the import
 *       will touch, rewrites them offline with the same T13 writer and reopens the
 *       save. The whole thing is all-or-nothing; the backup is left in place and is
 *       never deleted automatically. {@code --name} does not apply.</li>
 * </ul>
 *
 * <p>The {@code --at} + {@code --to-origin} conflict is rejected by the parser before
 * this executor runs, so its message is printed once, by the command handler.</p>
 */
final class ImportExecutor implements SubcommandExecutor {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Guards against a second import while the first is still creating/loading. */
    private static boolean running;

    @Override
    public void execute(CommandLine command) {
        if (!ChatFeedback.requireWorld()) {
            return;
        }
        if (command.hasFlag("into-current")) {
            executeIntoCurrent(command);
            return;
        }
        if (running) {
            ChatFeedback.line("[Chunk Porter] an import is already in progress.");
            return;
        }
        Path file = requireImportFile(command);
        if (file == null) {
            return;
        }

        String nameOverride = null;
        if (command.hasFlag("name")) {
            nameOverride = command.flagValues("name").get(0);
            try {
                nameOverride = WorldNaming.override(nameOverride);
            } catch (IllegalArgumentException e) {
                ChatFeedback.line("[Chunk Porter] " + e.getMessage());
                return;
            }
        }

        int centerX = 0;
        int centerZ = 0;
        if (command.hasFlag("at")) {
            List<String> at = command.flagValues("at");
            centerX = Integer.parseInt(at.get(0));
            centerZ = Integer.parseInt(at.get(1));
        }
        boolean toOrigin = command.hasFlag("to-origin");
        WorldGenerator generator = ImportConfig.generator();
        String label = file.getFileName().toString();

        ChatFeedback.line("[Chunk Porter] creating a new " + generator.label()
                + " world from " + label + " ...");
        running = true;
        try {
            RegionWriterImpl writer = new RegionWriterImpl();
            Minecraft minecraft = Minecraft.getInstance();
            Runnable relight = writer.relightHook(minecraft, RelightWaiter.DEFAULT_TIMEOUT_MILLIS);
            new WorldCreator(minecraft, writer).importToNewWorld(
                    file, nameOverride, centerX, centerZ, generator, toOrigin, relight);
        } catch (Exception e) {
            LOGGER.error("Chunk Porter import failed for {}", file, e);
            ChatFeedback.line("[Chunk Porter] import failed: " + e.getMessage());
            if (Minecraft.getInstance().level == null) {
                Minecraft.getInstance().setScreen(new TitleScreen());
            }
        } finally {
            running = false;
        }
    }

    /**
     * {@code --into-current}: rewrite the open singleplayer save, behind a mandatory
     * verified backup. The file and flags are validated here; the transaction itself
     * (close, backup, rewrite, reopen) lives in {@link IntoCurrentImporter}.
     */
    private void executeIntoCurrent(CommandLine command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() == null) {
            ChatFeedback.line(minecraft.getCurrentServer() != null
                    ? "[Chunk Porter] --into-current rewrites a local save, but this world"
                            + " is hosted on a server."
                    : "[Chunk Porter] --into-current needs an open singleplayer world:"
                            + " join a local world first.");
            return;
        }
        Path file = requireImportFile(command);
        if (file == null) {
            return;
        }
        if (running) {
            ChatFeedback.line("[Chunk Porter] an import is already in progress.");
            return;
        }
        if (command.hasFlag("name")) {
            ChatFeedback.line("[Chunk Porter] --name is ignored with --into-current:"
                    + " the open world keeps its name.");
        }
        boolean placeAt = command.hasFlag("at");
        int atX = 0;
        int atZ = 0;
        if (placeAt) {
            List<String> at = command.flagValues("at");
            atX = Integer.parseInt(at.get(0));
            atZ = Integer.parseInt(at.get(1));
        }
        boolean toOrigin = command.hasFlag("to-origin");

        ChatFeedback.line("[Chunk Porter] --into-current: saving and closing the world"
                + " before rewriting its region files ...");
        running = true;
        try {
            IntoCurrentImporter.Result result = new IntoCurrentImporter(minecraft)
                    .importIntoCurrent(file, placeAt, atX, atZ, toOrigin);
            ChatFeedback.line("[Chunk Porter] imported " + result.chunkCount()
                    + " chunk(s) into " + result.levelId() + " (" + result.dimensionId()
                    + "), shift " + result.shiftX() + "," + result.shiftZ() + " chunks.");
            ChatFeedback.line("[Chunk Porter] region backup: " + result.backupDir());
            ChatFeedback.line("[Chunk Porter] reopening " + result.levelId() + " ...");
        } catch (Exception e) {
            LOGGER.error("Chunk Porter --into-current failed for {}", file, e);
            ChatFeedback.line("[Chunk Porter] --into-current failed: " + e.getMessage());
            if (minecraft.level == null && minecraft.screen == null) {
                minecraft.setScreen(new TitleScreen());
            }
        } finally {
            running = false;
        }
    }

    /**
     * Resolves and checks the single {@code .cport} argument, printing the reason when
     * it is missing or unusable.
     *
     * @return the readable file, or {@code null} when the command was answered already
     */
    private static Path requireImportFile(CommandLine command) {
        List<String> args = command.args();
        if (args.isEmpty()) {
            ChatFeedback.line("[Chunk Porter] import needs a .cport file:"
                    + " /chunkporter import <file> [--into-current]"
                    + " [--at <x> <z> | --to-origin] [--name <name>]");
            return null;
        }
        if (args.size() > 1) {
            ChatFeedback.line("[Chunk Porter] import takes exactly one .cport file, got "
                    + args.size() + " arguments.");
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() == null && minecraft.getCurrentServer() == null) {
            ChatFeedback.line("[Chunk Porter] import needs a source session:"
                    + " join a world or a server first.");
            return null;
        }
        Path file;
        try {
            file = resolveFile(minecraft, args.get(0));
        } catch (IllegalArgumentException e) {
            ChatFeedback.line("[Chunk Porter] " + e.getMessage());
            return null;
        }
        if (!Files.isRegularFile(file)) {
            ChatFeedback.line("[Chunk Porter] .cport file not found: " + file);
            return null;
        }
        return file;
    }

    private static Path resolveFile(Minecraft minecraft, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("import file name must not be blank");
        }
        Path path = minecraft.gameDirectory.toPath()
                .resolve("chunkporter")
                .resolve("exports")
                .resolve(raw)
                .normalize();
        return path;
    }
}
