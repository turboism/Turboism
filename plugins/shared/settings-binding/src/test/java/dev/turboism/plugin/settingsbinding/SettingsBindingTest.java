package dev.turboism.plugin.settingsbinding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigValue;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class SettingsBindingTest {

    private static final ConfigKey<Boolean> ENABLED_KEY =
            new ConfigKey<>("test-config", "enabled", false, () -> "boolean");
    private static final ConfigKey<String> MODE_KEY = new ConfigKey<>("test-config", "mode", "fast", () -> "string");
    private static final ConfigKey<String> LABEL_KEY = new ConfigKey<>("test-config", "label", "", () -> "string");

    @Test
    void bridgeRetriesOnceOnRevisionConflictAndFallsBackOnReadFailure() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        registry.store(MODE_KEY, "balanced", 5L);
        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(registry);

        // First write uses stale revision 0 -> conflict -> refreshes to 5 -> succeeds at 6.
        assertTrue(bridge.write(MODE_KEY, "strict"));
        assertEquals("strict", bridge.read(MODE_KEY));
        assertEquals(6L, registry.currentRevision());
        assertEquals(2, registry.writeCalls.get());

        // Async write also handles revision conflict cleanly.
        registry.bumpRevisionExternally();
        assertTrue(bridge.writeAsync(MODE_KEY, "fast").toCompletableFuture().join());
        assertEquals("fast", bridge.readAsync(MODE_KEY).join());

        // Failing registry falls back to key default without throwing.
        final ConfigRevisionBridge failingBridge = new ConfigRevisionBridge(new FailingConfigRegistry());
        assertEquals("fast", failingBridge.read(MODE_KEY));
        assertEquals("fast", failingBridge.readAsync(MODE_KEY).join());
        assertFalse(failingBridge.write(MODE_KEY, "strict"));
        assertThrows(IllegalArgumentException.class, () -> new ConfigRevisionBridge(registry, 0L));
    }

    @Test
    void supportBuildsControlsAndSkipsUnchangedWrites() {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry();
        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(registry);
        final SettingsTab tab = new SettingsTab("shared-test", "Shared Test");
        final SettingsContributionSupport support = new SettingsContributionSupport(tab, "test.", bridge);

        assertEquals("test.enabled", support.controlId(ENABLED_KEY));

        final SettingsContribution toggleContribution = support.toggle(1, ENABLED_KEY, "Enable");
        final SettingsControl.Toggle toggle =
                assertInstanceOf(SettingsControl.Toggle.class, toggleContribution.control());
        assertEquals(Optional.of(Boolean.FALSE), toggle.binding().defaultValue());
        assertFalse(toggle.binding().read());
        // Writing the same value skips the underlying registry write.
        toggle.binding().write(false);
        assertEquals(0, registry.writeCalls.get());
        toggle.binding().write(true);
        assertEquals(1, registry.writeCalls.get());
        assertTrue(bridge.read(ENABLED_KEY));

        final SettingsContribution choiceContribution = support.choice(
                2,
                MODE_KEY,
                "Mode",
                List.of(new SettingsControl.Option("fast", "Fast"), new SettingsControl.Option("strict", "Strict")));
        final SettingsControl.Choice choice =
                assertInstanceOf(SettingsControl.Choice.class, choiceContribution.control());
        assertEquals(Optional.of("fast"), choice.binding().defaultValue());
        assertEquals("fast", choice.binding().read());
        choice.binding().write("unknown");
        assertEquals("fast", bridge.read(MODE_KEY));

        final SettingsContribution textContribution = support.text(3, LABEL_KEY, "Label", 20, 4);
        final SettingsControl.Text text = assertInstanceOf(SettingsControl.Text.class, textContribution.control());
        assertEquals(Optional.of(""), text.binding().defaultValue());
        text.binding().write("abcdef");
        assertEquals("abcd", bridge.read(LABEL_KEY));

        final ConfigKey<Integer> portKey = new ConfigKey<>("test-config", "port", 8080, () -> "int");
        final SettingsContribution intContribution =
                support.boundedIntText(4, portKey, 1, 65535, "Port", "Invalid", "Must be 1-65535");
        final SettingsControl.Text intControl = assertInstanceOf(SettingsControl.Text.class, intContribution.control());
        assertEquals(Optional.of("8080"), intControl.binding().defaultValue());
    }

    @Test
    void supportBuildsDirectBindingControlsWithoutBridge() {
        final SettingsTab tab = new SettingsTab("direct-test", "Direct Test");
        final SettingsContributionSupport support = new SettingsContributionSupport(tab, "direct.");

        assertEquals("direct.note", support.controlId("note"));
        assertThrows(IllegalStateException.class, () -> support.toggle(1, ENABLED_KEY, "Needs bridge"));

        final SettingsContribution note = support.note("direct.note", "Helpful note");
        assertTrue(note.index().isEmpty());
        assertEquals(
                "Helpful note",
                assertInstanceOf(SettingsControl.Note.class, note.control()).label());

        final boolean[] enabled = {false};
        final SettingsContribution toggle = support.toggle(
                "direct.enabled",
                "Enable",
                dev.turboism.sdk.ui.settings.SettingsBinding.of(() -> enabled[0], value -> enabled[0] = value));
        assertTrue(toggle.index().isEmpty());
        final SettingsControl.Toggle toggleControl = assertInstanceOf(SettingsControl.Toggle.class, toggle.control());
        toggleControl.binding().write(true);
        assertTrue(enabled[0]);

        final String[] mode = {"fast"};
        final SettingsContribution choice = support.choice(
                10,
                "direct.mode",
                "Mode",
                List.of(new SettingsControl.Option("fast", "Fast"), new SettingsControl.Option("slow", "Slow")),
                dev.turboism.sdk.ui.settings.SettingsBinding.of(() -> mode[0], value -> mode[0] = value));
        assertEquals(10, choice.index().orElseThrow());
        assertInstanceOf(SettingsControl.Choice.class, choice.control())
                .binding()
                .write("slow");
        assertEquals("slow", mode[0]);

        final String[] path = {"/tmp/app"};
        final SettingsContribution filePath = support.filePath(
                "direct.path",
                "Executable",
                24,
                dev.turboism.sdk.ui.settings.SettingsBinding.of(() -> path[0], value -> path[0] = value),
                "Browse...",
                () -> Optional.of("/tmp/picked"));
        final SettingsControl.FilePath filePathControl =
                assertInstanceOf(SettingsControl.FilePath.class, filePath.control());
        assertEquals(24, filePathControl.columns());
        assertEquals(Optional.of("/tmp/picked"), filePathControl.browse().get());

        final int[] port = {8080};
        final SettingsContribution bounded = support.boundedIntText(
                20,
                "direct.port",
                "Port",
                8,
                1,
                65535,
                "Invalid port",
                "Enter 1-65535",
                () -> port[0],
                value -> port[0] = value);
        final SettingsControl.Text boundedControl = assertInstanceOf(SettingsControl.Text.class, bounded.control());
        assertEquals(8, boundedControl.columns());
        assertTrue(boundedControl.binding().defaultValue().isEmpty());
        assertEquals("8080", boundedControl.binding().read());
        assertFalse(boundedControl.validator().validate("8080", "99999").accepted());
        assertTrue(boundedControl.validator().validate("8080", "9090").accepted());
        boundedControl.binding().write("9090");
        assertEquals(9090, port[0]);
        boundedControl.binding().write("not-a-number");
        assertEquals(9090, port[0]);

        final SettingsContribution boundedWithDefault = support.boundedIntText(
                21,
                "direct.port.defaulted",
                "Port With Default",
                8,
                1,
                65535,
                8080,
                "Invalid port",
                "Enter 1-65535",
                () -> port[0],
                value -> port[0] = value);
        final SettingsControl.Text boundedDefaultControl =
                assertInstanceOf(SettingsControl.Text.class, boundedWithDefault.control());
        assertEquals(Optional.of("8080"), boundedDefaultControl.binding().defaultValue());
        boundedDefaultControl
                .binding()
                .write(boundedDefaultControl.binding().defaultValue().orElseThrow());
        assertEquals(8080, port[0]);
    }

    private static final class InMemoryConfigRegistry implements PluginConfigRegistry {
        private final Map<String, Object> values = new HashMap<>();
        private final AtomicLong revision = new AtomicLong(1L);
        private final AtomicInteger writeCalls = new AtomicInteger();

        <T> void store(final ConfigKey<T> key, final T value, final long newRevision) {
            values.put(key.name(), value);
            revision.set(newRevision);
        }

        void bumpRevisionExternally() {
            revision.incrementAndGet();
        }

        long currentRevision() {
            return revision.get();
        }

        @Override
        public Registration readScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            return Optional.empty();
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value) {}

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
            final T stored = (T) values.get(key.name());
            final ConfigValue<T> value = stored != null
                    ? new ConfigValue<>(stored, ConfigValueSource.STORED, revision.get())
                    : new ConfigValue<>(key.defaultValue(), ConfigValueSource.DEFAULT_MISSING, revision.get());
            return CompletableFuture.completedFuture(new ConfigReadResult<>(value, Optional.empty()));
        }

        @Override
        public <T> CompletionStage<dev.turboism.sdk.config.ConfigWriteResult> write(
                final ConfigKey<T> key, final T value, final long expectedRevision) {
            writeCalls.incrementAndGet();
            if (expectedRevision != revision.get()) {
                return CompletableFuture.completedFuture(new dev.turboism.sdk.config.ConfigWriteResult(
                        false,
                        revision.get(),
                        Optional.of(new ConfigError(ConfigErrorCode.REVISION_CONFLICT, "stale revision", key.name()))));
            }
            values.put(key.name(), value);
            final long next = revision.incrementAndGet();
            return CompletableFuture.completedFuture(
                    new dev.turboism.sdk.config.ConfigWriteResult(true, next, Optional.empty()));
        }
    }

    private static final class FailingConfigRegistry implements PluginConfigRegistry {
        @Override
        public Registration readScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            return Optional.empty();
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value) {}

        @Override
        public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
            return CompletableFuture.failedFuture(new IllegalStateException("unavailable"));
        }

        @Override
        public <T> CompletionStage<dev.turboism.sdk.config.ConfigWriteResult> write(
                final ConfigKey<T> key, final T value, final long expectedRevision) {
            return CompletableFuture.failedFuture(new IllegalStateException("unavailable"));
        }
    }
}
