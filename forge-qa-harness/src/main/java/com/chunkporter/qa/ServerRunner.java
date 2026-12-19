package com.chunkporter.qa;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/**
 * Dedicated-server script runner.
 *
 * <p>Runs commands on the server command dispatcher ({@code performPrefixedCommand})
 * so the OP-only export command can be exercised without the MCP input layer: a
 * console source has permission level 4, and a source clamped to permission level 0
 * exercises the non-OP denial path. Every assertion is a PASS/FAIL line in the
 * summary file.</p>
 */
public final class ServerRunner {

    private static final Logger LOG = LogUtils.getLogger();

    private static MinecraftServer server;
    private static List<QaStep> steps;
    private static QaReport report;
    private static int index;
    private static long tick;
    private static long startTick = -1L;
    private static int waitTicks;
    private static boolean done;

    private ServerRunner() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        server = event.getServer();
        String scriptPath = System.getProperty("chunkporter.qa.server");
        if (scriptPath == null || report != null) {
            return;
        }
        String outPath = System.getProperty("chunkporter.qa.out");
        Path out = outPath == null ? null : Paths.get(outPath);
        try {
            steps = QaStep.load(Paths.get(scriptPath));
            report = new QaReport(out, LOG);
            LOG.info("[chunkporterqa] server script {} loaded ({} steps)",
                    scriptPath, steps.size());
        } catch (IOException e) {
            LOG.error("[chunkporterqa] cannot load server script {}", scriptPath, e);
            done = true;
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick++;
        if (done || server == null || steps == null || report == null) {
            return;
        }
        if (startTick < 0L) {
            startTick = tick;
        }
        // Give the freshly started server a few seconds to settle its spawn chunks.
        if (tick - startTick < 100L) {
            return;
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        try {
            run();
        } catch (RuntimeException e) {
            LOG.error("[chunkporterqa] server step failed", e);
            QaStep step = index < steps.size() ? steps.get(index) : null;
            report.fail(step, "exception: " + e);
            index++;
        }
    }

    private static void run() {
        while (index < steps.size() && !done) {
            QaStep step = steps.get(index);
            String directive = step.directive;

            if ("wait".equals(directive)) {
                int ticks = intArg(step, 20);
                waitTicks = Math.max(0, ticks);
                report.info(step, "waiting " + ticks + " tick(s)");
                index++;
                return;
            }
            if ("run".equals(directive)) {
                int result = execute(step.rest, server.createCommandSourceStack());
                report.info(step, "result=" + result);
                index++;
                continue;
            }
            if ("run-up".equals(directive)) {
                int result = execute(step.rest, server.createCommandSourceStack());
                if (result > 0) {
                    report.pass(step, "result=" + result + " (> 0)");
                } else {
                    report.fail(step, "expected result > 0, got " + result);
                }
                index++;
                continue;
            }
            if ("run-down".equals(directive)) {
                int result = execute(step.rest, server.createCommandSourceStack());
                if (result == 0) {
                    report.pass(step, "result=0 as expected");
                } else {
                    report.fail(step, "expected result 0, got " + result);
                }
                index++;
                continue;
            }
            if ("run-low".equals(directive)) {
                CommandSourceStack low = server.createCommandSourceStack()
                        .withPermission(0).withSuppressedOutput();
                int result = execute(step.rest, low);
                if (result == 0) {
                    report.pass(step, "non-OP source was denied (result=0)");
                } else {
                    report.fail(step, "non-OP source was not denied, result=" + result);
                }
                index++;
                continue;
            }
            if ("log".equals(directive)) {
                report.info(step, step.rest);
                index++;
                continue;
            }
            if ("finish".equals(directive)) {
                report.finish();
                done = true;
                index++;
                return;
            }
            report.fail(step, "unknown directive: " + directive);
            index++;
        }
        if (index >= steps.size() && !done) {
            report.finish();
            done = true;
        }
    }

    private static int execute(String command, CommandSourceStack source) {
        String normalized = command.startsWith("/") ? command.substring(1) : command;
        return server.getCommands().performPrefixedCommand(source, normalized);
    }

    private static int intArg(QaStep step, int fallback) {
        String[] args = step.args();
        if (args.length == 0) {
            return fallback;
        }
        try {
            return Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
