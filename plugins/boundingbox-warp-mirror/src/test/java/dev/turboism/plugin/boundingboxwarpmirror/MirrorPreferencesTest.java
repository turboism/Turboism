package dev.turboism.plugin.boundingboxwarpmirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class MirrorPreferencesTest {

    @Test
    void defaultsToTrueAndPersistsAcrossSessions() throws Exception {
        final InMemoryConfig config = new InMemoryConfig();
        final RecordingLogger logger = new RecordingLogger();

        try (DisposableScope firstScope = new DisposableScope()) {
            final MirrorPreferences firstSession = new MirrorPreferences();
            firstSession.enable(config, firstScope, logger);
            assertEquals(1, config.readCount);
            assertTrue(firstSession.preserveDescendants());
            assertEquals(1, config.readCount);

            firstSession.savePreserveDescendants(false);
            assertFalse(firstSession.preserveDescendants());
            assertEquals(1, config.readCount);
            assertEquals(1, config.writeCount);
            assertEquals(
                    "false",
                    config.values.get(
                            MirrorPreferences.CONFIG_FILE + ":" + MirrorPreferences.PRESERVE_DESCENDANTS_KEY));
            firstSession.disable();
        }

        try (DisposableScope secondScope = new DisposableScope()) {
            final MirrorPreferences secondSession = new MirrorPreferences();
            secondSession.enable(config, secondScope, logger);
            assertEquals(2, config.readCount);
            assertFalse(secondSession.preserveDescendants());

            secondSession.savePreserveDescendants(true);
            assertTrue(secondSession.preserveDescendants());
            assertEquals(2, config.writeCount);
        }
        assertTrue(logger.warnings.isEmpty());
    }

    @Test
    void fallsBackToDefaultWhenStoredValueIsMalformed() throws Exception {
        final InMemoryConfig config = new InMemoryConfig();
        config.values.put(
                MirrorPreferences.CONFIG_FILE + ":" + MirrorPreferences.PRESERVE_DESCENDANTS_KEY, "not-a-boolean");
        final RecordingLogger logger = new RecordingLogger();

        try (DisposableScope scope = new DisposableScope()) {
            final MirrorPreferences preferences = new MirrorPreferences();
            preferences.enable(config, scope, logger);
            assertTrue(preferences.preserveDescendants());
        }
    }

    @Test
    void retainsInMemoryChoiceWhenConfigIsUnavailableOrWriteFails() throws Exception {
        final RecordingLogger logger = new RecordingLogger();
        try (DisposableScope unavailableScope = new DisposableScope()) {
            final MirrorPreferences unavailablePrefs = new MirrorPreferences();
            unavailablePrefs.enable(PluginConfigRegistry.unavailable(), unavailableScope, logger);

            assertTrue(unavailablePrefs.preserveDescendants());
            unavailablePrefs.savePreserveDescendants(false);
            assertFalse(unavailablePrefs.preserveDescendants());
        }

        final InMemoryConfig failingConfig = new InMemoryConfig();
        failingConfig.failWrites = true;
        try (DisposableScope failingScope = new DisposableScope()) {
            final MirrorPreferences failingPrefs = new MirrorPreferences();
            failingPrefs.enable(failingConfig, failingScope, logger);

            failingPrefs.savePreserveDescendants(false);
            assertFalse(failingPrefs.preserveDescendants());
            assertFalse(logger.warnings.isEmpty());
        }
    }

    private static final class InMemoryConfig implements PluginConfigRegistry {
        final Map<String, String> values = new HashMap<>();
        boolean failWrites;
        int readCount;
        int writeCount;
        private boolean readOpen;
        private boolean writeOpen;

        @Override
        public Registration readScope(final String relativePath) {
            readOpen = true;
            return () -> readOpen = false;
        }

        @Override
        public Registration writeScope(final String relativePath) {
            writeOpen = true;
            return () -> writeOpen = false;
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            if (!readOpen) {
                throw new IllegalStateException("read scope closed");
            }
            readCount++;
            return Optional.ofNullable(values.get(relativePath + ":" + key));
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value)
                throws PluginConfigException {
            if (!writeOpen) {
                throw new IllegalStateException("write scope closed");
            }
            if (failWrites) {
                throw new PluginConfigException("simulated write failure");
            }
            writeCount++;
            values.put(relativePath + ":" + key, value);
        }
    }

    private static final class RecordingLogger implements PluginLogger {
        final List<String> warnings = new ArrayList<>();

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {
            warnings.add(message);
        }

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {}
    }
}
