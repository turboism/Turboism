package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class LifecycleRegistrationSupportTest {

    @Test
    void registerReplacesPriorRegistrationForSamePluginIdAndInvokesPostRegisterCallback() {
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        final TestHooks first = new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "v1");
        final TestHooks second = new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "v2");
        final AtomicReference<LifecycleRegistrationSupport.Registration<TestHooks>> callbackSeen =
                new AtomicReference<>();

        support.register(first);
        assertEquals(1, support.registrations().size());
        assertSame(first, support.registrations().get(0).plugin());

        support.register(second, callbackSeen::set);
        assertEquals(1, support.registrations().size());
        assertSame(second, support.registrations().get(0).plugin());
        assertSame(support.registrations().get(0), callbackSeen.get());
        support.close();
    }

    @Test
    void tokenScopedRegistrationAndUnregistrationRespectsGenerationIdentity() {
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        final Object tokenA = new Object();
        final Object tokenB = new Object();
        final TestHooks hooksA = new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "gen-a");
        final TestHooks hooksB = new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "gen-b");
        final List<String> registered = new CopyOnWriteArrayList<>();

        support.register(tokenA, hooksA, reg -> registered.add(reg.plugin().tag()));
        support.register(tokenB, hooksB, reg -> registered.add(reg.plugin().tag()));
        assertEquals(List.of("gen-a", "gen-b"), registered);
        assertEquals(2, support.registrations().size());

        // Unregistering with an unknown token leaves both generations intact.
        support.unregister("plugin-a", new Object());
        assertEquals(2, support.registrations().size());

        // Removing generation A keeps generation B registered and able to execute callbacks.
        support.unregister("plugin-a", tokenA);
        assertEquals(1, support.registrations().size());
        assertSame(hooksB, support.registrations().get(0).plugin());

        final AtomicInteger executed = new AtomicInteger();
        support.submit(support.registrations().get(0), "test.op", executed::incrementAndGet);
        support.awaitIdle();
        assertEquals(1, executed.get());

        // Removing generation B clears the last registration for plugin-a.
        support.unregister("plugin-a", tokenB);
        assertTrue(support.registrations().isEmpty());
        support.close();
    }

    @Test
    void unregisterHonorsConfiguredPluginIdValidationPolicy() {
        final LifecycleRegistrationSupport<TestHooks> nonBlankSupport =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        assertThrows(NullPointerException.class, () -> nonBlankSupport.unregister(null));
        assertThrows(IllegalArgumentException.class, () -> nonBlankSupport.unregister("   "));
        assertThrows(IllegalArgumentException.class, () -> nonBlankSupport.unregister("   ", new Object()));
        nonBlankSupport.close();

        final LifecycleRegistrationSupport<TestHooks> nonNullSupport =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_NULL_PLUGIN_ID);
        assertThrows(NullPointerException.class, () -> nonNullSupport.unregister(null));
        assertThrows(NullPointerException.class, () -> nonNullSupport.unregister(null, new Object()));
        // Blank id with non-matching token does not fail upfront when only non-null is required.
        nonNullSupport.unregister("   ", new Object());
        assertThrows(NullPointerException.class, () -> nonNullSupport.unregister("   ", null));
        nonNullSupport.close();
    }

    @Test
    void attachEventBrokerIsIdempotentForSameBrokerAndRejectsDifferentBrokerWithExactMessage() {
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        final RuntimeEventBroker first = new RuntimeEventBroker(scheduler());
        final RuntimeEventBroker second = new RuntimeEventBroker(scheduler());

        assertNull(support.eventBroker());
        assertThrows(NullPointerException.class, () -> support.attachEventBroker(null));

        support.attachEventBroker(first);
        assertSame(first, support.eventBroker());
        // Attaching the same broker again is a no-op.
        support.attachEventBroker(first);
        assertSame(first, support.eventBroker());

        final IllegalStateException conflict =
                assertThrows(IllegalStateException.class, () -> support.attachEventBroker(second));
        assertEquals("Test lifecycle already belongs to another Runtime event broker.", conflict.getMessage());
        assertSame(first, support.eventBroker());
        support.close();
    }

    @Test
    void submitDropsCallbacksForRemovedRegistrationsAndRunsActiveOnes() throws Exception {
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        final TestHooks hooks = new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "v1");
        support.register(hooks);
        final LifecycleRegistrationSupport.Registration<TestHooks> active =
                support.registrations().get(0);

        final CountDownLatch ran = new CountDownLatch(1);
        support.submit(active, "test.active", ran::countDown);
        assertTrue(ran.await(2, TimeUnit.SECONDS));
        support.awaitIdle();

        support.unregister("plugin-a");
        final AtomicBoolean shouldNotRun = new AtomicBoolean(false);
        support.submit(active, "test.removed", () -> shouldNotRun.set(true));
        support.awaitIdle();
        assertFalse(shouldNotRun.get());
        support.close();
    }

    @Test
    void closeClearsRegistrationsAndRunsCleanupBeforeShutdown() {
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        support.register(new TestHooks(Stubs.pluginDescriptor("plugin-a"), Stubs.noopLogger(), "v1"));
        assertEquals(1, support.registrations().size());

        final AtomicBoolean cleanupSawEmptyRegistrations = new AtomicBoolean(false);
        support.close(
                () -> cleanupSawEmptyRegistrations.set(support.registrations().isEmpty()));

        assertTrue(cleanupSawEmptyRegistrations.get());
        assertTrue(support.registrations().isEmpty());
    }

    @Test
    void logHookFailureFormatsPrefixSwallowsNonFatalLoggerErrorsAndRethrowsFatalErrors() {
        final List<String> loggedMessages = new CopyOnWriteArrayList<>();
        final PluginLogger recordingLogger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                loggedMessages.add(message);
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                loggedMessages.add(message + ":" + throwable.getMessage());
            }
        };
        final PluginLogger failingLogger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                throw new IllegalStateException("logger broken");
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                throw new IllegalStateException("logger broken");
            }
        };
        final PluginLogger fatalLogger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                throw new OutOfMemoryError("fatal");
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                throw new OutOfMemoryError("fatal");
            }
        };

        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        support.logHookFailure(
                new TestHooks(Stubs.pluginDescriptor("plugin-a"), recordingLogger, "ok"),
                "beforeTest",
                new RuntimeException("boom"));
        assertEquals(List.of("Cubism test lifecycle hook failed safely: beforeTest:boom"), loggedMessages);

        // Non-fatal logger exception is swallowed.
        support.logHookFailure(
                new TestHooks(Stubs.pluginDescriptor("plugin-b"), failingLogger, "fail"),
                "beforeTest",
                new RuntimeException("boom"));

        // Fatal error from logger is rethrown.
        assertThrows(
                OutOfMemoryError.class,
                () -> support.logHookFailure(
                        new TestHooks(Stubs.pluginDescriptor("plugin-c"), fatalLogger, "fatal"),
                        "beforeTest",
                        new RuntimeException("boom")));
        support.close();
    }

    @Test
    void isObservedReflectsBrokerAttachmentAndActiveSubscriptions() {
        final RuntimeScheduler scheduler = scheduler();
        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        try {
            assertFalse(support.isObserved(DrawableOpacityEvent.Before.class));
            assertFalse(LifecycleRegistrationSupport.isObserved(null, DrawableOpacityEvent.Before.class));
            assertThrows(NullPointerException.class, () -> support.isObserved(null));

            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            support.attachEventBroker(broker);
            assertFalse(support.isObserved(DrawableOpacityEvent.Before.class));
            assertFalse(LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.Before.class));

            final RuntimeEventBroker.Owner owner = broker.admit("plugin-a");
            final Registration subscription =
                    broker.subscribe(owner.key(), DrawableOpacityEvent.Before.class, ignored -> {});
            owner.activate();

            assertTrue(support.isObserved(DrawableOpacityEvent.Before.class));
            assertTrue(LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.Before.class));
            assertFalse(support.isObserved(DrawableOpacityEvent.After.class));

            subscription.close();
            assertFalse(support.isObserved(DrawableOpacityEvent.Before.class));
        } finally {
            support.close();
            scheduler.shutdown();
        }
    }

    @Test
    void transformCallbackEvaluatesEventLazilyAndDelegatesClose() {
        final EventBus.TurboismEvent event = new EventBus.TurboismEvent() {};
        final AtomicInteger eventCalls = new AtomicInteger();
        final AtomicBoolean closed = new AtomicBoolean(false);

        final RuntimeEventBroker.TransformCallback callback = LifecycleRegistrationSupport.transformCallback(
                () -> {
                    eventCalls.incrementAndGet();
                    if (closed.get()) {
                        throw new IllegalStateException("scope closed");
                    }
                    return event;
                },
                () -> closed.set(true));

        assertEquals(0, eventCalls.get());
        assertSame(event, callback.event());
        assertEquals(1, eventCalls.get());

        callback.close();
        assertTrue(closed.get());
        assertThrows(IllegalStateException.class, callback::event);

        assertThrows(NullPointerException.class, () -> LifecycleRegistrationSupport.transformCallback(null, () -> {}));
        assertThrows(
                NullPointerException.class, () -> LifecycleRegistrationSupport.transformCallback(() -> event, null));
    }

    @Test
    void publishAsyncFiltersByObservePermissionAndIsolatesFailures() {
        final List<String> logged = new CopyOnWriteArrayList<>();
        final PluginLogger recordingLogger = recordingLogger(logged);
        final List<String> calls = new CopyOnWriteArrayList<>();

        final LifecycleRegistrationSupport<TestHooks> support =
                newSupport(LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
        try {
            support.register(new TestHooks(
                    Stubs.pluginDescriptor("plugin-disabled"),
                    recordingLogger,
                    "disabled",
                    false,
                    List.of("disabled-hook")));
            support.register(new TestHooks(
                    Stubs.pluginDescriptor("plugin-enabled"), recordingLogger, "enabled", true, List.of("fail", "ok")));

            support.publishAsync("test.single", TestHooks::observeAllowed, TestHooks::entrypoints, hook -> {
                calls.add("single:" + hook);
                if ("fail".equals(hook)) {
                    throw new IllegalStateException("single boom");
                }
            });
            support.awaitIdle();

            assertEquals(List.of("single:fail", "single:ok"), calls);
            assertEquals(List.of("Cubism test lifecycle hook failed safely: test.single:single boom"), logged);

            calls.clear();
            logged.clear();

            // Two-phase dispatch: when changed == true, an exception in onCall is logged under onPhase
            // and afterCall still runs for the same hook.
            support.publishAsync(
                    "test.two-phase",
                    TestHooks::observeAllowed,
                    TestHooks::entrypoints,
                    true,
                    "onPhase",
                    hook -> {
                        calls.add("on:" + hook);
                        if ("fail".equals(hook)) {
                            throw new IllegalStateException("on boom");
                        }
                    },
                    "afterPhase",
                    hook -> calls.add("after:" + hook));
            support.awaitIdle();

            assertEquals(List.of("on:fail", "after:fail", "on:ok", "after:ok"), calls);
            assertEquals(List.of("Cubism test lifecycle hook failed safely: onPhase:on boom"), logged);

            calls.clear();
            logged.clear();

            // Two-phase dispatch: when changed == false, onCall is skipped and only afterCall runs.
            support.publishAsync(
                    "test.unchanged",
                    TestHooks::observeAllowed,
                    TestHooks::entrypoints,
                    false,
                    "onPhase",
                    hook -> calls.add("on:" + hook),
                    "afterPhase",
                    hook -> calls.add("after:" + hook));
            support.awaitIdle();

            assertEquals(List.of("after:fail", "after:ok"), calls);
            assertTrue(logged.isEmpty());
        } finally {
            support.close();
        }
    }

    @Test
    void reentrancyGuardRejectsRecursiveCallsCleansUpAfterFailureAndIsolatesChannels() {
        final LifecycleReentrancyGuard primary = new LifecycleReentrancyGuard("Recursive primary: ");
        final LifecycleReentrancyGuard secondary = new LifecycleReentrancyGuard("Recursive secondary.");

        assertFalse(primary.isActive());
        assertFalse(secondary.isActive());

        primary.runGuarded("op.a", () -> {
            assertTrue(primary.isActive());
            assertFalse(secondary.isActive());

            final IllegalStateException nested =
                    assertThrows(IllegalStateException.class, () -> primary.runGuarded("op.b", () -> {}));
            assertEquals("Recursive primary: op.b", nested.getMessage());

            // A separate guard channel can run concurrently on the same thread.
            secondary.runGuarded(() -> {
                assertTrue(secondary.isActive());
                final IllegalStateException nestedSecondary =
                        assertThrows(IllegalStateException.class, () -> secondary.runGuarded(() -> {}));
                assertEquals("Recursive secondary.", nestedSecondary.getMessage());
            });
            assertFalse(secondary.isActive());
        });
        assertFalse(primary.isActive());

        // Failure inside the guarded block still removes ThreadLocal state.
        assertThrows(
                IllegalArgumentException.class,
                () -> primary.runGuarded("op.fail", () -> {
                    assertTrue(primary.isActive());
                    throw new IllegalArgumentException("boom");
                }));
        assertFalse(primary.isActive());

        final AtomicBoolean ranAfterFailure = new AtomicBoolean(false);
        primary.runGuarded("op.recover", () -> ranAfterFailure.set(true));
        assertTrue(ranAfterFailure.get());

        assertThrows(NullPointerException.class, () -> new LifecycleReentrancyGuard(null));
        assertThrows(IllegalArgumentException.class, () -> new LifecycleReentrancyGuard("   "));
        assertThrows(NullPointerException.class, () -> primary.runGuarded(null));
        assertThrows(NullPointerException.class, () -> primary.runGuarded(null, () -> {}));
    }

    private static PluginLogger recordingLogger(final List<String> loggedMessages) {
        return new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                loggedMessages.add(message);
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                loggedMessages.add(message + ":" + throwable.getMessage());
            }
        };
    }

    private static LifecycleRegistrationSupport<TestHooks> newSupport(final UnaryOperator<String> pluginIdValidator) {
        return new LifecycleRegistrationSupport<>(
                "Test",
                LifecycleRegistrationSupport.defaultExecutors(),
                "Test lifecycle already belongs to another Runtime event broker.",
                "Cubism test lifecycle hook failed safely: ",
                TestHooks::descriptor,
                TestHooks::logger,
                pluginIdValidator);
    }

    private static RuntimeScheduler scheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(
                        1, 8, ignored -> {}, Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC)),
                ignored -> {});
    }

    private record TestHooks(
            PluginDescriptor descriptor,
            PluginLogger logger,
            String tag,
            boolean observeAllowed,
            List<String> entrypoints) {
        private TestHooks(final PluginDescriptor descriptor, final PluginLogger logger, final String tag) {
            this(descriptor, logger, tag, true, List.of());
        }
    }
}
