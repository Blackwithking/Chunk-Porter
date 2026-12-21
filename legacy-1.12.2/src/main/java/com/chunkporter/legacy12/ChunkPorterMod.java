package com.chunkporter.legacy12;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

import com.chunkporter.core.command.CommandLine;
import com.chunkporter.core.command.CommandParser;
import com.chunkporter.core.command.ParseResult;
import com.chunkporter.core.command.Subcommand;
import com.chunkporter.core.cport.CportFormatException;
import com.chunkporter.core.world.SourceMark;
import com.chunkporter.core.world.ReturnTarget;
import com.chunkporter.legacy12.capture.CaptureHook;
import com.chunkporter.legacy12.capture.LegacyCaptureStore;
import com.chunkporter.legacy12.export.LegacyExportManager;
import com.chunkporter.legacy12.imports.LegacyImportManager;
import com.chunkporter.legacy12.world.LegacyWorldCreator;

import net.minecraft.client.Minecraft;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import org.apache.logging.log4j.Logger;

/**
 * Chunk Porter — 1.12.2 target (T34): capture + import on top of the T33 adapter.
 *
 * <p>Client commands are handled through {@code ClientChatEvent} (1.12.2 Forge has
 * no client command dispatcher like 1.20.1's {@code RegisterClientCommandsEvent};
 * the event-based seam is the era equivalent and never reaches the server because
 * the event is canceled).</p>
 */
@Mod(modid = "chunkporter",
     name = "Chunk Porter",
     version = "1.0.0-alpha.1",
     acceptedMinecraftVersions = "[1.12,1.13)",
     dependencies = "after:forge",
     clientSideOnly = true)
public class ChunkPorterMod {

    private static Logger log;

    @EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        log = event.getModLog();
        log.info("Chunk Porter (1.12.2) loaded: {} block states, {} items",
                RegistrySnapshotAdapter.blockStateCount(),
                RegistrySnapshotAdapter.itemCount());
    }

    @EventHandler
    public void init(FMLInitializationEvent event) {
        CaptureHook.setEnabled(true);
        MinecraftForge.EVENT_BUS.register(this);
        log.info("Chunk Porter (1.12.2) capture enabled (coremod transformer hooks)");
    }

    @SubscribeEvent
    public void onClientChat(ClientChatEvent event) {
        String message = event.getMessage();
        if (message == null || !message.startsWith("/chunkporter")) {
            return;
        }
        event.setCanceled(true);
        try {
            handleCommand(message);
        } catch (CportFormatException e) {
            feedback(TextFormatting.RED + "[Chunk Porter] " + e.getMessage());
        } catch (Exception e) {
            feedback(TextFormatting.RED + "[Chunk Porter] command failed: " + e);
            log.error("command failed", e);
        }
    }

    private void handleCommand(String message) throws Exception {
        ParseResult parsed = CommandParser.parse(message);
        if (parsed instanceof ParseResult.Error) {
            ParseResult.Error error = (ParseResult.Error) parsed;
            feedback(TextFormatting.YELLOW + "[Chunk Porter] "
                    + com.chunkporter.core.command.UsageText.message(error.messageKey(),
                            error.detail()));
            return;
        }
        CommandLine command = ((ParseResult.Success) parsed).command();
        switch (command.subcommand()) {
            case EXPORT:
                handleExport(command);
                break;
            case IMPORT:
                handleImport(command);
                break;
            default:
                feedback(TextFormatting.YELLOW + "[Chunk Porter] unsupported subcommand on this version: "
                        + command.subcommand().token());
        }
    }

    private void handleExport(CommandLine command) throws Exception {
        // grammar = the core parser's flags: /chunkporter export --radius <r> |
        // --rect <x1> <z1> <x2> <z2> [--name <n>] (1.20.1 parity; --radius centers
        // on the player's chunk, --rect keeps original coordinates)
        if (!command.args().isEmpty()) {
            feedback(TextFormatting.YELLOW + "[Chunk Porter] usage: /chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <n>]");
            return;
        }
        boolean hasRadius = command.hasFlag("radius");
        boolean hasRect = command.hasFlag("rect");
        if (hasRadius == hasRect) {
            feedback(TextFormatting.YELLOW + "[Chunk Porter] usage: /chunkporter export --radius <r> | --rect <x1> <z1> <x2> <z2> [--name <n>]");
            return;
        }
        com.chunkporter.core.geometry.RangeSpec range;
        try {
            if (hasRadius) {
                int radius = Integer.parseInt(command.flagValues("radius").get(0));
                net.minecraft.client.entity.EntityPlayerSP player = Minecraft.getMinecraft().player;
                if (player == null) {
                    feedback(TextFormatting.RED + "[Chunk Porter] join a world first");
                    return;
                }
                int centerX = net.minecraft.util.math.MathHelper.floor(player.posX) >> 4;
                int centerZ = net.minecraft.util.math.MathHelper.floor(player.posZ) >> 4;
                range = com.chunkporter.core.geometry.RangeSpecs.radius(centerX, centerZ,
                        radius);
            } else {
                List<String> corners = command.flagValues("rect");
                range = com.chunkporter.core.geometry.RangeSpecs.rect(
                        Integer.parseInt(corners.get(0)), Integer.parseInt(corners.get(1)),
                        Integer.parseInt(corners.get(2)), Integer.parseInt(corners.get(3)));
            }
        } catch (IllegalArgumentException e) {
            feedback(TextFormatting.RED + "[Chunk Porter] invalid range: " + e.getMessage());
            return;
        }
        List<String> names = command.flagValues("name");
        String name = names.isEmpty() ? null : names.get(0);
        Path exports = chunkPorterDir().resolve("exports");
        LocalDateTime now = LocalDateTime.now();
        String file = name != null ? name
                : "cport-minecraft_overworld-" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                        + ".cport";
        LegacyExportManager.Result result = LegacyExportManager.export(range,
                exports.resolve(file),
                Minecraft.getMinecraft().getCurrentServerData() != null
                        ? Minecraft.getMinecraft().getCurrentServerData().serverIP
                        : "singleplayer",
                now);
        feedback(TextFormatting.GREEN + "[Chunk Porter] exported " + result.chunks
                + " chunk(s) -> " + result.file + " (" + result.bytes + " bytes)");
    }

    private void handleImport(CommandLine command) throws Exception {
        List<String> args = command.args();
        if (args.isEmpty()) {
            feedback(TextFormatting.YELLOW + "[Chunk Porter] usage: /chunkporter import <file> [--name <n>]");
            return;
        }
        Path file = chunkPorterDir().resolve("exports").resolve(args.get(0));
        if (!java.nio.file.Files.isRegularFile(file)) {
            file = Paths.get(args.get(0));
        }
        List<String> names = command.flagValues("name");
        String serverIp = Minecraft.getMinecraft().getCurrentServerData() != null
                ? Minecraft.getMinecraft().getCurrentServerData().serverIP : "singleplayer";
        SourceMark source = SourceMark.server(serverIp, serverIp,
                System.currentTimeMillis());
        // spawn at the range center surface; y is refined by the game on load
        LegacyWorldCreator.CreatedWorld world = LegacyWorldCreator.create(
                Minecraft.getMinecraft().gameDir.toPath().resolve("saves"),
                source, 0, 0, 0, 64, 0, LocalDateTime.now(),
                names.isEmpty() ? null : names.get(0));
        LegacyImportManager.Result result = LegacyImportManager.importCport(file,
                world.worldDir);
        feedback(TextFormatting.GREEN + "[Chunk Porter] imported " + result.chunks
                + " chunk(s) into world '" + world.name + "'. Reopen this instance and select the world to play.");
    }

    private static Path chunkPorterDir() {
        return Minecraft.getMinecraft().gameDir.toPath().resolve("chunkporter");
    }

    private static void feedback(String text) {
        Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(
                new TextComponentString(text));
    }
}
