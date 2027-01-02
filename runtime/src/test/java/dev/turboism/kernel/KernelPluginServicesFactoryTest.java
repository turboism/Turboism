package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.failure.RuntimeFailureCollector;
import dev.turboism.kernel.wiring.KernelPluginServicesFactory;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.userfile.UserFileGrantSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

final class KernelPluginServicesFactoryTest {

    private static final UserFileRequest REQUEST =
            new UserFileRequest("req", "title", List.of("cmo3"), UserFileMode.WRITE, UserFileLifetime.ONE_OPERATION);

    @Test
    void userFileGrantSourceStaysUnavailableWithoutTheTaskProperty() {
        final String key = "turboism.preview.userFileFixedGrant";
        final String previous = System.getProperty(key);
        try {
            System.clearProperty(key);
            final var decision = KernelPluginServicesFactory.userFileGrantSource()
                    .request(REQUEST)
                    .toCompletableFuture()
                    .join();
            assertInstanceOf(UserFileGrantSource.Unavailable.class, decision);
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
    }

    @Test
    void userFileGrantSourceHonorsTheTaskPinnedFixedGrant() {
        final String key = "turboism.preview.userFileFixedGrant";
        final String previous = System.getProperty(key);
        try {
            System.setProperty(key, Path.of("task-dir", "persisted.cmo3").toString());
            final var decision = KernelPluginServicesFactory.userFileGrantSource()
                    .request(REQUEST)
                    .toCompletableFuture()
                    .join();
            assertInstanceOf(UserFileGrantSource.Selected.class, decision);
            assertEquals(Path.of("task-dir", "persisted.cmo3"), ((UserFileGrantSource.Selected) decision).path());
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
    }

    @Test
    void generatedSettingsTabUsesLocalizedPluginName() {
        assertEquals(
                "物理演算エディター",
                KernelPluginServicesFactory.pluginDisplayName("Physics Editor", localization(true, "物理演算エディター")));
        assertEquals(
                "Physics Editor",
                KernelPluginServicesFactory.pluginDisplayName("Physics Editor", localization(false, "plugin.name")));
    }

    @Test
    void createsFreshUnavailableGrantSourceForEachPlugin() {
        final RuntimeFailureCollector failures = new RuntimeFailureCollector();
        final CleanupEvidenceCollector evidence = new CleanupEvidenceCollector();
        final UserFileGrantSource first =
                KernelPluginServicesFactory.newUserFileGrantSource("plugin.one", failures, evidence);
        final UserFileGrantSource second =
                KernelPluginServicesFactory.newUserFileGrantSource("plugin.two", failures, evidence);

        // The stateless sources hold no resources; requesting from either completes
        // with an Unavailable decision without touching any UI.
        try {
            final UserFileGrantSource.Decision decision = first.request(new UserFileRequest(
                            "context-fixture-file",
                            "Select fixture file",
                            java.util.List.of("txt"),
                            UserFileMode.READ,
                            UserFileLifetime.ONE_OPERATION))
                    .toCompletableFuture()
                    .get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(UserFileGrantSource.Unavailable.INSTANCE, decision);
        } catch (final Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static PluginLocalization localization(final boolean containsName, final String pluginName) {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.JAPANESE;
            }

            @Override
            public String text(final String key) {
                return "plugin.name".equals(key) ? pluginName : key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return text(key);
            }

            @Override
            public boolean contains(final String key) {
                return containsName && "plugin.name".equals(key);
            }
        };
    }
}
