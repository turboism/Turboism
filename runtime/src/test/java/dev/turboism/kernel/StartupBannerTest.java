package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.kernel.wiring.StartupBanner;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class StartupBannerTest {

    @Test
    void rendersTheCompleteAuthoritativeStartupSummary() {
        final String banner =
                StartupBanner.render(new StartupBanner.Details("0.43.3", "GraalVM 25.0.4", "5.3.03", 25, true, 3));

        assertTrue(banner.startsWith(" _____ _   _ ____  ____   ___ ___ ____  __  __"));
        assertTrue(banner.contains("For you, a bouquet."));
        assertTrue(banner.contains("Cubism Extensibility Framework"));
        assertTrue(banner.contains("Version   : 0.43.3"));
        assertTrue(banner.contains("Java      : GraalVM 25.0.4"));
        assertTrue(banner.contains("Cubism    : 5.3.03"));
        assertTrue(banner.contains("Plugins   : 25"));
        assertTrue(banner.contains("Python    : on (3 scripts)"));
        assertFalse(banner.contains("GraalVM   :"));
        assertTrue(banner.endsWith("[Turboism] Runtime initialized."));
    }

    @Test
    void reportsADisabledScriptEngineAsOff() {
        final String banner = StartupBanner.render(
                new StartupBanner.Details("0.43.3", "bundled Java 17.0.3.1", "5.2.03", 4, false, 0));

        assertTrue(banner.contains("Python    : off"));
    }

    @Test
    void readsSingleInstalledScriptAsSingular() {
        final String banner =
                StartupBanner.render(new StartupBanner.Details("0.43.3", "GraalVM 25.0.4", "5.3.03", 25, true, 1));

        assertTrue(banner.contains("Python    : on (1 script)"));
    }

    @Test
    void publishesEveryDestinationOnlyOncePerRuntimeProcess() {
        final StartupBanner banner = new StartupBanner();
        final List<String> runtimeLog = new ArrayList<>();
        final List<String> hostConsole = new ArrayList<>();
        final StartupBanner.Details details =
                new StartupBanner.Details("0.43.3", "bundled Java 17", "5.2.03", 4, false, 0);

        banner.publish(List.of(runtimeLog::add, hostConsole::add), details);
        banner.publish(List.of(runtimeLog::add, hostConsole::add), details);

        assertEquals(1, runtimeLog.size());
        assertEquals(runtimeLog, hostConsole);
    }

    @Test
    void readsThePackagedFrameworkVersion() {
        final var info = dev.turboism.core.FrameworkBuildInfo.current();
        assertEquals(info.version(), StartupBanner.frameworkVersion());
        assertEquals(info.displayVersion(), StartupBanner.frameworkDisplayVersion());
        assertTrue(!info.version().equals("unknown"));
    }
}
