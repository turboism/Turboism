package dev.turboism.plugin.settingsbinding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigValue;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

final class SettingsBindingSupportTest {

    private static final ConfigKey<String> TEXT_KEY =
            new ConfigKey<>("test.config", "text-key", "default-text", ConfigCodecs.stringValue(64));
    private static final ConfigKey<Integer> INT_KEY =
            new ConfigKey<>("test.config", "int-key", 10, ConfigCodecs.boundedInt(1, 100));
    private static final ConfigKey<Boolean> BOOL_KEY =
            new ConfigKey<>("test.config", "bool-key", false, ConfigCodecs.booleanValue());

    @Test
    void revisionBridgeRetriesOnceOnRevisionConflictAndUpdatesRevision() {
        final AtomicReference<String> stored = new AtomicReference<>("initial");
        final AtomicLong currentRevision = new AtomicLong(5L);
        final AtomicInteger writeAttempts = new AtomicInteger();
        final AtomicInteger readAttempts = new AtomicInteger();

        final PluginConfigRegistry registry = registryProxy(
                key -> {
                    readAttempts.incrementAndGet();
                    return CompletableFuture.completedFuture(new ConfigReadResult<>(
                            new ConfigValue<>(stored.get(), ConfigValueSource.STORED, currentRevision.get()),
                            Optional.empty()));
                },
                (key, value, expectedRevision) -> {
                    writeAttempts.incrementAndGet();
                    if (expectedRevision != currentRevision.get()) {
                        return CompletableFuture.completedFuture(new ConfigWriteResult(
                                false,
                                currentRevision.get(),
                                Optional.of(new ConfigError(
                                        ConfigErrorCode.REVISION_CONFLICT, key.name(), "stale revision"))));
                    }
                    stored.set((String) value);
                    final long next = currentRevision.incrementAndGet();
                    return CompletableFuture.completedFuture(new ConfigWriteResult(true, next, Optional.empty()));
                });

        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(registry);
        // First write uses initial revision 0 while registry is at revision 5: triggers conflict, re-read, and retry.
        assertTrue(bridge.write(TEXT_KEY, "updated"));
        assertEquals("updated", stored.get());
        assertEquals(2, writeAttempts.get(), "should attempt initial write plus one retry");
        assertEquals(1, readAttempts.get(), "should refresh revision once after conflict");
        assertEquals(6L, currentRevision.get());

        // Subsequent write uses updated revision 6 without conflict.
        assertTrue(bridge.write(TEXT_KEY, "second"));
        assertEquals("second", stored.get());
        assertEquals(3, writeAttempts.get());
        assertEquals(1, readAttempts.get());
    }

    @Test
    void revisionBridgeStopsAfterSingleRetryWhenConflictPersists() {
        final AtomicInteger writeAttempts = new AtomicInteger();
        final PluginConfigRegistry registry = registryProxy(
                key -> CompletableFuture.completedFuture(new ConfigReadResult<>(
                        new ConfigValue<>("stored", ConfigValueSource.STORED, 1L), Optional.empty())),
                (key, value, expectedRevision) -> {
                    writeAttempts.incrementAndGet();
                    return CompletableFuture.completedFuture(new ConfigWriteResult(
                            false,
                            99L,
                            Optional.of(new ConfigError(
                                    ConfigErrorCode.REVISION_CONFLICT, key.name(), "persistent conflict"))));
                });

        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(registry);
        assertFalse(bridge.write(TEXT_KEY, "value"));
        assertEquals(2, writeAttempts.get(), "must not retry more than once");
    }

    @Test
    void revisionBridgeFallsBackToDefaultOnReadFailure() {
        final PluginConfigRegistry failing = registryProxy(
                key -> CompletableFuture.failedFuture(new IllegalStateException("unavailable")),
                (key, value, expectedRevision) ->
                        CompletableFuture.failedFuture(new IllegalStateException("unavailable")));

        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(failing);
        assertEquals("default-text", bridge.read(TEXT_KEY));
        assertFalse(bridge.write(TEXT_KEY, "ignored"));
    }

    @Test
    void revisionBridgeRestoresInterruptFlagOnInterruptedReadAndWrite() {
        final PluginConfigRegistry blocking = registryProxy(
                key -> new CompletableFuture<>(), (key, value, expectedRevision) -> new CompletableFuture<>());

        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(blocking);
        Thread.currentThread().interrupt();
        try {
            assertEquals("default-text", bridge.read(TEXT_KEY));
            assertTrue(Thread.interrupted(), "read must restore the thread interrupt flag");

            Thread.currentThread().interrupt();
            assertFalse(bridge.write(TEXT_KEY, "ignored"));
            assertTrue(Thread.interrupted(), "write must restore the thread interrupt flag");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void keyBindingSkipsUnchangedWritesAndLazilyInitializes() {
        final AtomicReference<String> stored = new AtomicReference<>("alpha");
        final AtomicLong revision = new AtomicLong(1L);
        final AtomicInteger readCount = new AtomicInteger();
        final AtomicInteger writeCount = new AtomicInteger();

        final PluginConfigRegistry registry = registryProxy(
                key -> {
                    readCount.incrementAndGet();
                    return CompletableFuture.completedFuture(new ConfigReadResult<>(
                            new ConfigValue<>(stored.get(), ConfigValueSource.STORED, revision.get()),
                            Optional.empty()));
                },
                (key, value, expectedRevision) -> {
                    writeCount.incrementAndGet();
                    stored.set((String) value);
                    return CompletableFuture.completedFuture(
                            new ConfigWriteResult(true, revision.incrementAndGet(), Optional.empty()));
                });

        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(registry);
        final ConfigKeyBinding<String, String> binding =
                new ConfigKeyBinding<>(TEXT_KEY, bridge, Function.identity(), Function.identity());

        // Write before read lazily reads "alpha" and skips the redundant write.
        binding.write("alpha");
        assertEquals(1, readCount.get());
        assertEquals(0, writeCount.get(), "unchanged value must not trigger registry write");

        // Writing a new value persists once and updates initial state.
        binding.write("beta");
        assertEquals(1, writeCount.get());
        assertEquals("beta", stored.get());

        // Writing the same value again is skipped.
        binding.write("beta");
        assertEquals(1, writeCount.get(), "repeated identical write must be skipped");
    }

    @Test
    void contributionSupportBuildsControlsAndValidatesInputs() {
        final AtomicReference<Object> stored = new AtomicReference<>("INVALID_OPTION");
        final AtomicLong revision = new AtomicLong(0L);
        final PluginConfigRegistry registry = registryProxy(
                key -> CompletableFuture.completedFuture(new ConfigReadResult<>(
                        new ConfigValue<>(stored.get(), ConfigValueSource.STORED, revision.get()), Optional.empty())),
                (key, value, expectedRevision) -> {
                    stored.set(value);
                    return CompletableFuture.completedFuture(
                            new ConfigWriteResult(true, revision.incrementAndGet(), Optional.empty()));
                });

        final SettingsTab tab = new SettingsTab("sample", "Sample");
        final SettingsContributionSupport support =
                new SettingsContributionSupport(tab, "sample.", new ConfigRevisionBridge(registry));

        final SettingsContribution choiceContribution = support.choice(
                10,
                TEXT_KEY,
                "Mode",
                List.of(
                        new SettingsControl.Option("default-text", "Default"),
                        new SettingsControl.Option("alt", "Alt")));
        assertEquals("sample.text-key", choiceContribution.id());
        final SettingsControl.Choice choice = (SettingsControl.Choice) choiceContribution.control();
        assertEquals("default-text", choice.binding().read(), "unknown stored value falls back to key default");
        assertEquals(Optional.of("default-text"), choice.binding().defaultValue());

        final SettingsContribution intContribution =
                support.boundedIntText(20, INT_KEY, 1, 100, "Budget", "Invalid", "Must be 1..100");
        final SettingsControl.Text intControl = (SettingsControl.Text) intContribution.control();
        assertEquals(Optional.of("10"), intControl.binding().defaultValue());
        assertTrue(intControl.validator().validate("10", "50").accepted());
        assertFalse(intControl.validator().validate("10", "0").accepted());
        assertFalse(intControl.validator().validate("10", "101").accepted());
        assertFalse(intControl.validator().validate("10", "abc").accepted());

        final SettingsContribution toggleContribution = support.toggle(30, BOOL_KEY, "Enable");
        assertEquals("sample.bool-key", toggleContribution.id());
        final SettingsControl.Toggle toggleControl = (SettingsControl.Toggle) toggleContribution.control();
        assertEquals(Optional.of(Boolean.FALSE), toggleControl.binding().defaultValue());

        final AtomicInteger callbackInt = new AtomicInteger(42);
        final SettingsContribution callbackBounded = support.boundedIntText(
                40,
                "sample.callback-int",
                "Callback Int",
                8,
                1,
                100,
                25,
                "Invalid",
                "Must be 1..100",
                callbackInt::get,
                callbackInt::set);
        final SettingsControl.Text callbackBoundedControl = (SettingsControl.Text) callbackBounded.control();
        assertEquals(Optional.of("25"), callbackBoundedControl.binding().defaultValue());
        callbackBoundedControl
                .binding()
                .write(callbackBoundedControl.binding().defaultValue().orElseThrow());
        assertEquals(25, callbackInt.get());

        assertEquals(42, SettingsContributionSupport.parseBoundedIntOrNull(" 42 ", 1, 100));
        assertNull(SettingsContributionSupport.parseBoundedIntOrNull("", 1, 100));
        assertNull(SettingsContributionSupport.parseBoundedIntOrNull(null, 1, 100));
        assertEquals("", SettingsContributionSupport.clampString(null, 5));
        assertEquals("abc", SettingsContributionSupport.clampString("abcdef", 3));
        assertEquals("ab", SettingsContributionSupport.clampString("ab", 5));
    }

    @FunctionalInterface
    private interface ReadHandler {
        CompletableFuture<ConfigReadResult<?>> read(ConfigKey<?> key);
    }

    @FunctionalInterface
    private interface WriteHandler {
        CompletableFuture<ConfigWriteResult> write(ConfigKey<?> key, Object value, long expectedRevision);
    }

    private static PluginConfigRegistry registryProxy(final ReadHandler reader, final WriteHandler writer) {
        return (PluginConfigRegistry) Proxy.newProxyInstance(
                PluginConfigRegistry.class.getClassLoader(),
                new Class<?>[] {PluginConfigRegistry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "read" -> reader.read((ConfigKey<?>) args[0]);
                    case "write" -> writer.write((ConfigKey<?>) args[0], args[1], (Long) args[2]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
