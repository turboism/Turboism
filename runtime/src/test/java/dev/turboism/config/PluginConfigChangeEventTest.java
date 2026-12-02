package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pins the veto and observation semantics of {@link PluginConfigChangedEvent}. */
class PluginConfigChangeEventTest {

    private static final String PLUGIN_ID = "dev.turboism.plugin.config-events";
    private static final String CONFIG_PATH = "settings/main.cfg";
    private static final ConfigKey<Boolean> ENABLED =
            new ConfigKey<>("main", "enabled", true, ConfigCodecs.booleanValue());

    @TempDir
    java.nio.file.Path temporary;

    private DisposableScope scope = new DisposableScope();
    private RuntimeScheduler scheduler;
    private RuntimeEventBroker broker;

    @AfterEach
    void cleanup() throws Exception {
        if (scope != null) {
            scope.close();
            scope = null;
        }
        if (scheduler != null) {
            scheduler.shutdown();
            scheduler = null;
        }
    }

    @Test
    void cancelledBeforeAbortsTheWriteCleanly() throws Exception {
        final RuntimeEventBroker eventBroker = broker();
        final RuntimeEventBroker.Owner observer = eventBroker.admit("config.veto-observer");
        final List<String> retainedReasons = new CopyOnWriteArrayList<>();
        final CountDownLatch vetoed = new CountDownLatch(1);
        eventBroker.subscribe(observer.key(), PluginConfigChangedEvent.Before.class, event -> {
            event.cancel("endpoint write is not allowed now");
            // A second veto never replaces the first reason.
            event.cancel("a later subscriber");
            retainedReasons.add(event.cancellationReason().orElse("none"));
            vetoed.countDown();
        });
        observer.activate();
        final RuntimeTypedPluginConfigRegistry registry = registry(eventBroker);
        register(registry);

        final var result =
                registry.write(ENABLED, false, 0L).toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertTrue(vetoed.await(2, TimeUnit.SECONDS));
        assertFalse(result.written(), "a vetoed write must not persist");
        assertEquals(List.of("endpoint write is not allowed now"), retainedReasons);
        assertEquals(
                ConfigValueSource.STORED,
                registry.read(ENABLED)
                        .toCompletableFuture()
                        .get(5, TimeUnit.SECONDS)
                        .value()
                        .source());
        assertTrue(
                registry.read(ENABLED)
                        .toCompletableFuture()
                        .get(5, TimeUnit.SECONDS)
                        .value()
                        .value(),
                "the vetoed value must never reach storage");
    }

    @Test
    void committedWritePublishesOnThenAfter() throws Exception {
        final RuntimeEventBroker eventBroker = broker();
        final RuntimeEventBroker.Owner observer = eventBroker.admit("config.write-observer");
        final List<String> phases = new CopyOnWriteArrayList<>();
        final CountDownLatch settled = new CountDownLatch(2);
        eventBroker.subscribe(observer.key(), PluginConfigChangedEvent.On.class, event -> {
            phases.add("on:" + event.documentPath() + ":" + event.key().orElse("none"));
            settled.countDown();
        });
        eventBroker.subscribe(observer.key(), PluginConfigChangedEvent.After.class, event -> {
            phases.add("after:" + event.succeeded());
            settled.countDown();
        });
        observer.activate();
        final RuntimeTypedPluginConfigRegistry registry = registry(eventBroker);
        register(registry);

        final var result =
                registry.write(ENABLED, false, 0L).toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertTrue(result.written());
        assertTrue(settled.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("on:" + CONFIG_PATH + ":enabled", "after:true"), phases);
    }

    @Test
    void failedWritePublishesAFailedAfterWithoutOn() throws Exception {
        final RuntimeEventBroker eventBroker = broker();
        final RuntimeEventBroker.Owner observer = eventBroker.admit("config.failed-write-observer");
        final List<String> phases = new CopyOnWriteArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        eventBroker.subscribe(observer.key(), PluginConfigChangedEvent.On.class, event -> phases.add("on"));
        eventBroker.subscribe(observer.key(), PluginConfigChangedEvent.After.class, event -> {
            phases.add("after:" + event.succeeded());
            settled.countDown();
        });
        observer.activate();
        final RuntimeTypedPluginConfigRegistry registry = registry(eventBroker);
        register(registry);

        // A revision conflict is a rejected write that never reached storage.
        final var result =
                registry.write(ENABLED, false, 7L).toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertFalse(result.written());
        assertTrue(settled.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("after:false"), phases);
    }

    private RuntimeEventBroker broker() {
        scope = new DisposableScope();
        scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        broker = new RuntimeEventBroker(scheduler);
        return broker;
    }

    private RuntimeTypedPluginConfigRegistry registry(final RuntimeEventBroker eventBroker) {
        final Set<String> permissions =
                Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE);
        final RuntimePluginTaskScheduler tasks = new RuntimePluginTaskScheduler(PLUGIN_ID, scheduler, scope);
        return new RuntimeTypedPluginConfigRegistry(
                new NoopLegacyRegistry(),
                PLUGIN_ID,
                temporary.resolve("typed-config"),
                permissions,
                tasks,
                scope,
                new dev.turboism.cleanup.CleanupEvidenceCollector(),
                dev.turboism.failure.RuntimeFailureSink.noop(),
                null,
                null,
                eventBroker);
    }

    private void register(final RuntimeTypedPluginConfigRegistry registry) throws Exception {
        registry.registerSchema(new ConfigSchema("main", CONFIG_PATH, 1, List.of(ENABLED)), List.of())
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);
    }

    /** The typed registry delegates scope handling to this no-op legacy surface. */
    private static final class NoopLegacyRegistry implements dev.turboism.sdk.config.PluginConfigRegistry {
        @Override
        public Registration readScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public java.util.Optional<String> readString(final String relativePath, final String key) {
            return java.util.Optional.empty();
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value) {}
    }
}
