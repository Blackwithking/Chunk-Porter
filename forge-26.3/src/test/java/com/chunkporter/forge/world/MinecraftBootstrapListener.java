package com.chunkporter.forge.world;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Bootstraps the vanilla registries once per JUnit launcher session.
 *
 * <p>The offline integration tests write real region files through
 * {@code RegionWriterImpl}, whose classpath touches {@code Level} and therefore
 * the static {@code BuiltInRegistries} chain. Vanilla 26.3 refuses to populate
 * built-in registries before {@link Bootstrap#bootStrap()} ran ("Not
 * bootstrapped"); the ForgeGradle 7 test setup has no FML-side harness that does
 * this (unlike ModDevGradle's {@code unitTest}, which the neoforge-26.3 module
 * uses), so the session listener provides it globally for every test class.</p>
 */
public final class MinecraftBootstrapListener implements LauncherSessionListener {

    private static final AtomicBoolean BOOTSTRAPPED = new AtomicBoolean();

    private static void bootstrapOnce() {
        if (BOOTSTRAPPED.compareAndSet(false, true)) {
            // The vanilla startup order: detect the running game version first,
            // then populate the built-in registries.
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
        }
    }

    @Override
    public void launcherSessionOpened(LauncherSession session) {
        bootstrapOnce();
    }
}
