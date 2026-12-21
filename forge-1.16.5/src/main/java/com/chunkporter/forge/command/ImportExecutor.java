package com.chunkporter.forge.command;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.world.WorldNaming;
import com.chunkporter.forge.config.ClientConfig;
import com.chunkporter.forge.world.IntoCurrentImporter;
import com.chunkporter.forge.world.RegionWriterImpl;
import com.chunkporter.forge.world.RelightWaiter;
import com.chunkporter.forge.world.WorldCreator;
import com.chunkporter.forge.world.WorldGenerator;
import org.apache.logging.log4j.LogManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.MainMenuScreen;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;
import org.apache.logging.log4j.Logger;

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

    private static final Logger LOGGER = LogManager.getLogger();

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
            feedback("commands.chunkporter.import.already_running");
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
                feedback("commands.chunkporter.import.bad_name", e.getMessage());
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
        WorldGenerator generator = ClientConfig.generator();
        String label = file.getFileName().toString();

        feedback("commands.chunkporter.import.creating", generator.label(), label);
        running = true;
        try {
            RegionWriterImpl writer = new RegionWriterImpl();
            Minecraft minecraft = Minecraft.getInstance();
            Runnable relight = writer.relightHook(minecraft, RelightWaiter.DEFAULT_TIMEOUT_MILLIS);
            new WorldCreator(minecraft, writer).importToNewWorld(
                    file, nameOverride, centerX, centerZ, generator, toOrigin, relight);
        } catch (Exception e) {
            LOGGER.error("Chunk Porter import failed for {}", file, e);
            feedback("commands.chunkporter.import.failed", e.getMessage());
            if (Minecraft.getInstance().level == null) {
                Minecraft.getInstance().setScreen(new MainMenuScreen());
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
            feedback(minecraft.getCurrentServer() != null
                    ? "commands.chunkporter.import.into_current_hosted"
                    : "commands.chunkporter.import.into_current_need_world");
            return;
        }
        Path file = requireImportFile(command);
        if (file == null) {
            return;
        }
        if (running) {
            feedback("commands.chunkporter.import.already_running");
            return;
        }
        if (command.hasFlag("name")) {
            feedback("commands.chunkporter.import.name_ignored");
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

        feedback("commands.chunkporter.import.saving_closing");
        running = true;
        try {
            IntoCurrentImporter.Result result = new IntoCurrentImporter(minecraft)
                    .importIntoCurrent(file, placeAt, atX, atZ, toOrigin);
            feedback("commands.chunkporter.import.into_current_done",
                    result.chunkCount(), result.levelId(), result.dimensionId(),
                    result.shiftX(), result.shiftZ());
            feedback("commands.chunkporter.import.backup", result.backupDir());
            feedback("commands.chunkporter.import.reopening", result.levelId());
        } catch (Exception e) {
            LOGGER.error("Chunk Porter --into-current failed for {}", file, e);
            feedback("commands.chunkporter.import.into_current_failed", e.getMessage());
            if (minecraft.level == null && minecraft.screen == null) {
                minecraft.setScreen(new MainMenuScreen());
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
            feedback("commands.chunkporter.import.need_file");
            return null;
        }
        if (args.size() > 1) {
            feedback("commands.chunkporter.import.one_file", args.size());
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() == null && minecraft.getCurrentServer() == null) {
            feedback("commands.chunkporter.import.need_session");
            return null;
        }
        Path file;
        try {
            file = resolveFile(minecraft, args.get(0));
        } catch (IllegalArgumentException e) {
            feedback("commands.chunkporter.import.invalid_file", e.getMessage());
            return null;
        }
        if (!Files.isRegularFile(file)) {
            feedback("commands.chunkporter.import.file_not_found", file);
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

    /** One chat line, echoed to the log so the command leaves evidence there too. */
    private static void feedback(String key, Object... args) {
        ChatFeedback.line(key, args);
        LOGGER.info(new TranslationTextComponent(key, args).getString());
    }
}
