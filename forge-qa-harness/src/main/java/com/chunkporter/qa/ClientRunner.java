package com.chunkporter.qa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * Client-side script runner for the QA harness.
 *
 * <p>Runs on the client tick (END phase) and executes one scripted step per tick,
 * waiting checklist-style on conditions. Commands go through Forge's real client
 * command dispatcher ({@link ClientCommandHandler#runCommand(String)}), which is
 * exactly the path a typed {@code /chunkporter ...} line takes, and server
 * commands go through {@code ClientPacketListener#sendCommand}. This avoids
 * driving the game through the MCP input reflection, which does not work against
 * the SRG production runtime.</p>
 */
public final class ClientRunner {

    private static final Logger LOG = LogUtils.getLogger();

    private static boolean initialised;
    private static boolean done;
    private static List<QaStep> steps;
    private static QaReport report;
    private static int index;
    private static long tick;
    private static long stepDeadline = -1L;
    private static int waitTicks;

    private ClientRunner() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick++;
        if (!initialised) {
            initialise();
        }
        if (done || steps == null) {
            return;
        }
        try {
            run();
        } catch (RuntimeException e) {
            LOG.error("[chunkporterqa] client step failed", e);
            QaStep step = index < steps.size() ? steps.get(index) : null;
            report.fail(step, "exception: " + e);
            advance();
        }
    }

    private static void initialise() {
        initialised = true;
        String scriptPath = System.getProperty("chunkporter.qa.script");
        if (scriptPath == null) {
            done = true;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        String outPath = System.getProperty("chunkporter.qa.out");
        Path out = outPath == null
                ? minecraft.gameDirectory.toPath().resolve("qa-harness-summary.txt")
                : Paths.get(outPath);
        try {
            steps = QaStep.load(Paths.get(scriptPath));
            report = new QaReport(out, LOG);
            LOG.info("[chunkporterqa] client script {} loaded ({} steps), summary {}",
                    scriptPath, steps.size(), out.toAbsolutePath());
        } catch (IOException e) {
            LOG.error("[chunkporterqa] cannot load client script {}", scriptPath, e);
            steps = null;
            done = true;
        }
    }

    private static void run() {
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        while (index < steps.size() && !done) {
            QaStep step = steps.get(index);
            String directive = step.directive;

            if ("wait".equals(directive)) {
                int ticks = intArg(step, 0, 20);
                waitTicks = Math.max(0, ticks);
                report.info(step, "waiting " + ticks + " tick(s)");
                advance();
                return;
            }
            if ("connect".equals(directive)) {
                String[] args = step.args();
                if (args.length == 0) {
                    report.fail(step, "connect needs a host (and optional port)");
                } else {
                    String host = args[0];
                    String port = args.length > 1 ? args[1] : "25565";
                    String address = host + ":" + port;
                    Screen parent = minecraft.screen == null
                            ? new TitleScreen() : minecraft.screen;
                    ServerData data = new ServerData("T17 QA", address, false);
                    ConnectScreen.startConnecting(parent, minecraft,
                            ServerAddress.parseString(address), data, false);
                    report.pass(step, "connecting to " + address);
                }
                advance();
                continue;
            }
            if ("wait-world".equals(directive)) {
                int timeout = intArg(step, 0, 2400);
                if (minecraft.level != null && minecraft.player != null) {
                    report.pass(step, "world joined: " + minecraft.level.dimension().location());
                    advance();
                    continue;
                }
                if (pending(step, timeout, "joining a world")) {
                    return;
                }
                continue;
            }
            if ("wait-singleplayer".equals(directive)) {
                int timeout = intArg(step, 0, 2400);
                if (minecraft.getSingleplayerServer() != null
                        && minecraft.level != null && minecraft.player != null) {
                    report.pass(step, "integrated server world loaded: "
                            + minecraft.level.dimension().location());
                    advance();
                    continue;
                }
                if (pending(step, timeout, "the imported singleplayer world")) {
                    return;
                }
                continue;
            }
            if ("wait-leave".equals(directive)) {
                int timeout = intArg(step, 0, 1200);
                if (minecraft.level == null || minecraft.player == null) {
                    report.pass(step, "left the previous world");
                    advance();
                    continue;
                }
                if (pending(step, timeout, "leaving the previous world")) {
                    return;
                }
                continue;
            }
            if ("assert-file".equals(directive)) {
                String[] args = step.args();
                if (args.length == 0) {
                    report.fail(step, "assert-file needs a path");
                    advance();
                    continue;
                }
                Path file = resolve(minecraft, args[0]);
                int timeout = args.length > 1 ? Integer.parseInt(args[1]) : 600;
                if (Files.isRegularFile(file)) {
                    report.pass(step, "exists: " + file.toAbsolutePath());
                    advance();
                    continue;
                }
                if (pending(step, timeout, "file " + file)) {
                    return;
                }
                continue;
            }
            if ("assert-dir".equals(directive)) {
                String[] args = step.args();
                if (args.length == 0) {
                    report.fail(step, "assert-dir needs a path");
                    advance();
                    continue;
                }
                Path dir = resolve(minecraft, args[0]);
                int timeout = args.length > 1 ? Integer.parseInt(args[1]) : 600;
                if (Files.isDirectory(dir)) {
                    report.pass(step, "exists: " + dir.toAbsolutePath());
                    advance();
                    continue;
                }
                if (pending(step, timeout, "directory " + dir)) {
                    return;
                }
                continue;
            }
            if ("assert-no-file".equals(directive)) {
                String[] args = step.args();
                Path file = args.length == 0 ? null : resolve(minecraft, args[0]);
                if (file == null) {
                    report.fail(step, "assert-no-file needs a path");
                } else if (!Files.exists(file)) {
                    report.pass(step, "absent: " + file.toAbsolutePath());
                } else {
                    report.fail(step, "unexpected file: " + file.toAbsolutePath());
                }
                advance();
                continue;
            }
            if ("cmd".equals(directive)) {
                String command = stripSlash(step.rest);
                boolean handled = ClientCommandHandler.runCommand(command);
                if (handled) {
                    report.pass(step, "client command handled: " + command);
                } else {
                    report.fail(step, "client dispatcher did not handle: " + command);
                }
                advance();
                continue;
            }
            if ("send".equals(directive)) {
                if (minecraft.player == null || minecraft.player.connection == null) {
                    report.fail(step, "no server connection for: " + step.rest);
                } else {
                    minecraft.player.connection.sendCommand(stripSlash(step.rest));
                    report.pass(step, "server command sent: " + stripSlash(step.rest));
                }
                advance();
                continue;
            }
            if ("use".equals(directive)) {
                String[] args = step.args();
                if (args.length < 3 || minecraft.gameMode == null || minecraft.player == null) {
                    report.fail(step, "use needs x y z and an active world");
                } else {
                    BlockPos pos = new BlockPos(Integer.parseInt(args[0]),
                            Integer.parseInt(args[1]), Integer.parseInt(args[2]));
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos),
                            Direction.WEST, pos, false);
                    InteractionResult result = minecraft.gameMode.useItemOn(
                            minecraft.player, InteractionHand.MAIN_HAND, hit);
                    boolean consumed = result != null && result.consumesAction();
                    if (consumed) {
                        report.pass(step, "used block at " + pos);
                    } else {
                        report.fail(step, "block use not accepted at " + pos);
                    }
                }
                advance();
                continue;
            }
            if ("screenshot".equals(directive)) {
                String name = step.rest.isEmpty() ? "qa" : step.rest;
                if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                    name = name + ".png";
                }
                Screenshot.grab(minecraft.gameDirectory, name,
                        minecraft.getMainRenderTarget(), message -> {
                        });
                report.pass(step, "screenshot " + name);
                advance();
                continue;
            }
            if ("assert-log-absent".equals(directive)
                    || "assert-log-contains".equals(directive)) {
                handleLogAssertion(minecraft, step);
                advance();
                continue;
            }
            if ("log".equals(directive)) {
                report.info(step, step.rest);
                advance();
                continue;
            }
            if ("finish".equals(directive)) {
                report.finish();
                done = true;
                index++;
                return;
            }
            if ("stop".equals(directive)) {
                report.info(step, "stopping the client");
                report.finish();
                done = true;
                index++;
                minecraft.stop();
                return;
            }
            report.fail(step, "unknown directive: " + directive);
            advance();
        }
        if (index >= steps.size() && !done) {
            report.finish();
            done = true;
        }
    }

    private static void handleLogAssertion(Minecraft minecraft, QaStep step) {
        String rest = step.rest;
        int split = rest.indexOf(' ');
        if (split <= 0) {
            report.fail(step, "needs <path> <text>");
            return;
        }
        Path file = resolve(minecraft, rest.substring(0, split));
        String needle = rest.substring(split + 1);
        String content;
        try {
            // Minecraft log files are written in the platform charset; reading them as
            // UTF-8 can throw on a single non-ASCII byte. ISO-8859-1 is lossless for the
            // ASCII assertion text used here and never fails on arbitrary bytes.
            content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            report.fail(step, "cannot read " + file + ": " + e.getMessage());
            return;
        }
        boolean contains = content.contains(needle);
        if ("assert-log-absent".equals(step.directive)) {
            if (contains) {
                report.fail(step, "log contains '" + needle + "': " + file.toAbsolutePath());
            } else {
                report.pass(step, "log does not contain '" + needle + "'");
            }
        } else {
            if (contains) {
                report.pass(step, "log contains '" + needle + "'");
            } else {
                report.fail(step, "log misses '" + needle + "': " + file.toAbsolutePath());
            }
        }
    }

    /**
     * Implements a timeout for a condition step.
     *
     * @return true when the caller should return (still waiting or just failed)
     */
    private static boolean pending(QaStep step, int timeoutTicks, String what) {
        if (stepDeadline < 0L) {
            stepDeadline = tick + Math.max(1, timeoutTicks);
            report.info(step, "waiting for " + what);
            return false;
        }
        if (tick >= stepDeadline) {
            report.fail(step, "timed out after " + timeoutTicks + " tick(s) waiting for " + what);
            advance();
            return true;
        }
        return true;
    }

    private static void advance() {
        index++;
        stepDeadline = -1L;
    }

    private static int intArg(QaStep step, int index, int fallback) {
        String[] args = step.args();
        if (args.length <= index) {
            return fallback;
        }
        try {
            return Integer.parseInt(args[index]);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Path resolve(Minecraft minecraft, String raw) {
        Path path = Paths.get(raw);
        if (path.isAbsolute()) {
            return path;
        }
        return minecraft.gameDirectory.toPath().resolve(path).normalize();
    }

    private static String stripSlash(String command) {
        if (command.startsWith("/")) {
            return command.substring(1);
        }
        return command;
    }
}
