package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.externalapp.RuntimeExternalAppLinkService;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.IntegrationExternalAppAliases;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies unified delegation of {@link EditorParameterizedCommand#EXTERNAL_APP_SETTING} to
 * {@link RuntimeExternalAppLinkService}, including synchronous {@code BeforeVeto} interception,
 * {@code DeferredSemanticLifecycleScope} gating, {@code lifecycleLock} serialization, status
 * mapping, rollback verification, and standalone adapter fallback.
 */
final class VerifiedExternalAppCommandDelegationTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-01T12:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void resetHost() {
        FakeExternalAppHost.reset();
    }

    @Test
    void beforeVetoCancelsCommandReturnsRejectedLeavesHostUntouchedAndEmitsZeroSemanticEvents() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
        final AtomicReference<ExternalAppLinkLifecycleEvent.Descriptor> vetoDescriptor = new AtomicReference<>();

        final RuntimeEventBroker.Owner governance = broker.admit("security.governance.plugin");
        broker.subscribe(governance.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, event -> {
            vetoDescriptor.set(event.descriptor());
            trace.add("EXT_BEFORE_VETO:" + event.operation());
            if (Boolean.TRUE.equals(event.descriptor().allowRemoteConnections().orElse(false))) {
                event.cancel("Remote connections are prohibited by security policy");
            }
        });
        broker.subscribe(
                governance.key(),
                ExternalAppLinkLifecycleEvent.Before.class,
                event -> trace.add("EXT_BEFORE:" + event.operation()));
        broker.subscribe(
                governance.key(),
                ExternalAppLinkLifecycleEvent.On.class,
                event -> trace.add("EXT_ON:" + event.operation()));
        broker.subscribe(
                governance.key(),
                ExternalAppLinkLifecycleEvent.After.class,
                event -> trace.add("EXT_AFTER:" + event.operation()));
        broker.subscribe(governance.key(), CubismOperationLifecycleEvent.Before.class, event -> {
            semanticEvents.add(event);
            trace.add("SEM_BEFORE:" + event.operation().operation());
        });
        broker.subscribe(governance.key(), CubismOperationLifecycleEvent.On.class, event -> {
            semanticEvents.add(event);
            trace.add("SEM_ON:" + event.operation().operation());
        });
        broker.subscribe(governance.key(), CubismOperationLifecycleEvent.After.class, event -> {
            semanticEvents.add(event);
            trace.add("SEM_AFTER:" + event.operation().operation());
        });
        governance.activate();

        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");
        final RuntimeExternalAppLinkService linkService =
                new RuntimeExternalAppLinkService(externalResolver, configResolver, null, () -> broker, FIXED_CLOCK);

        try (VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, externalResolver)) {
            adapter.bindExternalAppStartDelegate(linkService::start);
            final RuntimeEditorCommandService commandService = new RuntimeEditorCommandService(
                    adapter, fullGate(), EditorFileCommandResolver.unavailable(), () -> true, semanticCoordinator);

            final EditorCommandResult result =
                    commandService.execute(new EditorExternalAppSettingsRequest(24080, true));

            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(EditorParameterizedCommand.EXTERNAL_APP_SETTING.id(), result.commandId());
            assertEquals(Operation.START, vetoDescriptor.get().operation());
            assertEquals(24080, vetoDescriptor.get().targetPort().orElseThrow());
            assertEquals(
                    Boolean.TRUE, vetoDescriptor.get().allowRemoteConnections().orElseThrow());

            // Host state must remain completely untouched.
            assertEquals(22033, FakeExternalAppHost.SERVER.port);
            assertFalse(FakeExternalAppHost.remoteConnect);
            assertFalse(FakeExternalAppHost.SERVER.connected);
            assertFalse(FakeExternalAppHost.SERVER.started);
            assertFalse(FakeExternalAppHost.CONFIG.values.containsKey(
                    VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY));

            // No Before/On/After external-app events and zero CubismOperationLifecycleEvents.
            assertTrue(semanticEvents.isEmpty(), "Vetoed EXTERNAL_APP_SETTING must emit zero semantic events");
            assertEquals(List.of("EXT_BEFORE_VETO:START"), List.copyOf(trace));
        } finally {
            linkService.close();
        }
    }

    @Test
    void admittedCommandPublishesOrderedLifecycleAndDeferredSemanticEvents() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);

        final List<String> trace = new CopyOnWriteArrayList<>();
        FakeExternalAppHost.onStartHook = () -> trace.add("HOST_START");

        final RuntimeEventBroker.Owner observer = broker.admit("audit.observer.plugin");
        broker.subscribe(
                observer.key(),
                ExternalAppLinkLifecycleEvent.BeforeVeto.class,
                event -> trace.add("EXT_BEFORE_VETO:" + event.operation()));
        broker.subscribe(
                observer.key(),
                ExternalAppLinkLifecycleEvent.Before.class,
                event -> trace.add("EXT_BEFORE:" + event.operation()));
        broker.subscribe(
                observer.key(),
                ExternalAppLinkLifecycleEvent.On.class,
                event -> trace.add("EXT_ON:" + event.operation()));
        broker.subscribe(
                observer.key(),
                ExternalAppLinkLifecycleEvent.After.class,
                event -> trace.add(
                        "EXT_AFTER:" + event.operation() + ":" + event.result().status()));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.Before.class,
                event -> trace.add("SEM_BEFORE:" + event.operation().operation()));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.On.class,
                event -> trace.add("SEM_ON:" + event.operation().operation()));
        broker.subscribe(
                observer.key(),
                CubismOperationLifecycleEvent.After.class,
                event -> trace.add("SEM_AFTER:" + event.operation().operation() + ":" + event.confirmed()));
        observer.activate();

        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");
        final RuntimeExternalAppLinkService linkService =
                new RuntimeExternalAppLinkService(externalResolver, configResolver, null, () -> broker, FIXED_CLOCK);

        try (VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, externalResolver)) {
            adapter.bindExternalAppStartDelegate(linkService::start);
            final RuntimeEditorCommandService commandService = new RuntimeEditorCommandService(
                    adapter, fullGate(), EditorFileCommandResolver.unavailable(), () -> true, semanticCoordinator);

            final EditorCommandResult result =
                    commandService.execute(new EditorExternalAppSettingsRequest(23050, false));

            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(FakeExternalAppHost.SERVER.connected);
            assertEquals(23050, FakeExternalAppHost.SERVER.port);
            assertFalse(FakeExternalAppHost.remoteConnect);
            assertEquals(
                    Boolean.FALSE,
                    FakeExternalAppHost.CONFIG.values.get(
                            VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY));

            assertEquals(
                    List.of(
                            "EXT_BEFORE_VETO:START",
                            "EXT_BEFORE:START",
                            "SEM_BEFORE:" + CubismOperation.EXECUTE_EDITOR_COMMAND,
                            "HOST_START",
                            "SEM_ON:" + CubismOperation.EXECUTE_EDITOR_COMMAND,
                            "SEM_AFTER:" + CubismOperation.EXECUTE_EDITOR_COMMAND + ":true",
                            "EXT_ON:START",
                            "EXT_AFTER:START:OK"),
                    List.copyOf(trace));
        } finally {
            linkService.close();
        }
    }

    @Test
    void concurrentCommandAndLinkServiceCallsSerializeUnderLifecycleLockWithoutDeadlock() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final SemanticOperationLifecycleCoordinator semanticCoordinator = new SemanticOperationLifecycleCoordinator();
        semanticCoordinator.attachEventBroker(broker);

        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");
        final RuntimeExternalAppLinkService linkService =
                new RuntimeExternalAppLinkService(externalResolver, configResolver, null, () -> broker, FIXED_CLOCK);

        // BeforeVeto subscriber reads status() while command runs on EDT — must not deadlock.
        final RuntimeEventBroker.Owner observer = broker.admit("concurrency.observer");
        broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, event -> {
            assertFalse(linkService.status().available()); // partial resolver lacks auth aliases, returns safely
        });
        observer.activate();

        final AtomicInteger activeHostWriters = new AtomicInteger();
        final AtomicInteger maxConcurrentWriters = new AtomicInteger();
        final CountDownLatch insideStart = new CountDownLatch(1);
        final CountDownLatch releaseStart = new CountDownLatch(1);

        FakeExternalAppHost.onStartHook = () -> {
            final int concurrent = activeHostWriters.incrementAndGet();
            maxConcurrentWriters.accumulateAndGet(concurrent, Math::max);
            try {
                insideStart.countDown();
                try {
                    assertTrue(releaseStart.await(5, TimeUnit.SECONDS), "timed out waiting to release start");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                activeHostWriters.decrementAndGet();
            }
        };
        FakeExternalAppHost.onStopHook = () -> {
            final int concurrent = activeHostWriters.incrementAndGet();
            maxConcurrentWriters.accumulateAndGet(concurrent, Math::max);
            activeHostWriters.decrementAndGet();
        };

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try (VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, externalResolver)) {
            adapter.bindExternalAppStartDelegate(linkService::start);
            final RuntimeEditorCommandService commandService = new RuntimeEditorCommandService(
                    adapter, fullGate(), EditorFileCommandResolver.unavailable(), () -> true, semanticCoordinator);

            final Future<EditorCommandResult> cmdFuture =
                    pool.submit(() -> commandService.execute(new EditorExternalAppSettingsRequest(23100, false)));
            assertTrue(insideStart.await(5, TimeUnit.SECONDS), "command did not enter host start");

            // Launch concurrent stop() while command holds lifecycleLock.
            final Future<ExternalAppOperationResult> stopFuture = pool.submit(linkService::stop);
            // Release start; stop must serialize after start finishes and observe connected == true.
            releaseStart.countDown();

            final EditorCommandResult cmdResult = cmdFuture.get(5, TimeUnit.SECONDS);
            final ExternalAppOperationResult stopResult = stopFuture.get(5, TimeUnit.SECONDS);

            assertEquals(EditorCommandResult.Status.EXECUTED, cmdResult.status());
            assertEquals(ExternalAppOperationResult.Status.OK, stopResult.status());
            assertEquals(1, maxConcurrentWriters.get(), "host writes must be strictly serialized by lifecycleLock");
            assertFalse(FakeExternalAppHost.SERVER.connected);
        } finally {
            pool.shutdownNow();
            linkService.close();
        }
    }

    @Test
    void mapsAlreadyConnectedUnavailableUnsupportedVersionAndRollbackFailuresDeterministically() {
        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");
        final RuntimeExternalAppLinkService linkService =
                new RuntimeExternalAppLinkService(externalResolver, configResolver, null, null, FIXED_CLOCK);

        try (VerifiedEditorCommandAdapter adapter =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, externalResolver)) {
            adapter.bindExternalAppStartDelegate(linkService::start);

            // Already connected -> INVALID_STATE
            FakeExternalAppHost.SERVER.connected = true;
            assertEquals(
                    EditorCommandResult.Status.INVALID_STATE,
                    adapter.execute(new EditorExternalAppSettingsRequest(23200, true))
                            .status());
            assertEquals(22033, FakeExternalAppHost.SERVER.port);

            // Start failure -> rollback restores port, remote flag, and persisted config -> FAILED
            FakeExternalAppHost.SERVER.connected = false;
            FakeExternalAppHost.CONFIG.values.put(
                    VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY, false);
            FakeExternalAppHost.failOnStart = true;
            assertEquals(
                    EditorCommandResult.Status.FAILED,
                    adapter.execute(new EditorExternalAppSettingsRequest(23201, true))
                            .status());
            assertEquals(22033, FakeExternalAppHost.SERVER.port);
            assertFalse(FakeExternalAppHost.remoteConnect);
            assertEquals(
                    Boolean.FALSE,
                    FakeExternalAppHost.CONFIG.values.get(
                            VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY));

            // Delegate returning UNAVAILABLE / UNSUPPORTED_VERSION maps deterministically.
            adapter.bindExternalAppStartDelegate(config -> ExternalAppOperationResult.unavailable("missing"));
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    adapter.execute(new EditorExternalAppSettingsRequest(23202, false))
                            .status());

            adapter.bindExternalAppStartDelegate(config ->
                    new ExternalAppOperationResult(ExternalAppOperationResult.Status.UNSUPPORTED_VERSION, "old", null));
            assertEquals(
                    EditorCommandResult.Status.UNSUPPORTED_VERSION,
                    adapter.execute(new EditorExternalAppSettingsRequest(23203, false))
                            .status());
        } finally {
            linkService.close();
        }
    }

    @Test
    void fatalErrorDuringStartPreservesFatalAndAttachesRollbackFailureAsSuppressed() {
        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");
        final RuntimeExternalAppLinkService linkService =
                new RuntimeExternalAppLinkService(externalResolver, configResolver, null, null, FIXED_CLOCK);

        final OutOfMemoryError oom = new OutOfMemoryError("injected OOM on start");
        FakeExternalAppHost.fatalOnStart = oom;
        FakeExternalAppHost.failOnStop = true;

        try {
            final OutOfMemoryError thrown = assertThrows(
                    OutOfMemoryError.class, () -> linkService.start(new ExternalAppLinkConfig(23300, true)));
            assertSame(oom, thrown);
            assertEquals(1, thrown.getSuppressed().length, "rollback failure must be attached as suppressed");
            assertEquals(22033, FakeExternalAppHost.SERVER.port, "port must still be restored despite stop failure");
            assertFalse(FakeExternalAppHost.remoteConnect, "remote flag must still be restored");
        } finally {
            linkService.close();
        }
    }

    @Test
    void standaloneAdapterWithoutBoundDelegateSafelyFallsBackOrReturnsUnavailableWithoutNpe() {
        final VerifiedMemberResolver configResolver = configResolver("5.3.05");

        // Null externalAppResolver + no bound delegate -> UNAVAILABLE, no NPE
        try (VerifiedEditorCommandAdapter withoutSlice =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, null)) {
            assertEquals(
                    EditorCommandResult.Status.UNAVAILABLE,
                    withoutSlice
                            .execute(new EditorExternalAppSettingsRequest(23400, false))
                            .status());
        }

        // Valid externalAppResolver + no bound delegate -> standalone fallback succeeds
        final VerifiedMemberResolver externalResolver = externalResolver("5.3.05");
        try (VerifiedEditorCommandAdapter standalone =
                new VerifiedEditorCommandAdapter(configResolver, configResolver, null, externalResolver)) {
            assertEquals(
                    EditorCommandResult.Status.EXECUTED,
                    standalone
                            .execute(new EditorExternalAppSettingsRequest(23401, true))
                            .status());
            assertTrue(FakeExternalAppHost.SERVER.connected);
            assertEquals(23401, FakeExternalAppHost.SERVER.port);
            assertTrue(FakeExternalAppHost.remoteConnect);
        }
    }

    private static CubismPermissionGate fullGate() {
        return new CubismPermissionGate(
                "test.external-app.plugin",
                List.of(
                        Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_NETWORK, "plugin", "test"),
                        Stubs.permission(PermissionIds.TURBOISM_PROCESS, "plugin", "test")),
                audit -> {},
                FIXED_CLOCK);
    }

    private static VerifiedMemberResolver externalResolver(final String version) {
        final String host = internal(FakeExternalAppHost.class);
        final String mgr = internal(FakeExternalAppHost.FakeManager.class);
        final String srv = internal(FakeExternalAppHost.FakeServer.class);
        final String comp = internal(FakeExternalAppHost.FakeCompanion.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.field(
                        IntegrationExternalAppAliases.MANAGER,
                        mgr,
                        "INSTANCE",
                        "L" + mgr + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.INSTANCE,
                        mgr,
                        "getServer",
                        "()L" + srv + ";",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.field(
                        IntegrationExternalAppAliases.COMPANION,
                        host,
                        "COMPANION",
                        "L" + comp + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.GET_PORT, srv, "getPort", "()I", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.SET_PORT, srv, "setPort", "(I)V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.staticMethod(
                        IntegrationExternalAppAliases.GET_REMOTE,
                        host,
                        "isRemoteConnect",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.SET_REMOTE,
                        comp,
                        "setRemoteConnect",
                        "(Z)V",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.CONNECTED,
                        srv,
                        "isConnected",
                        "()Z",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.START, srv, "start", "()V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        IntegrationExternalAppAliases.STOP, mgr, "stop", "()V", StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                version,
                ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                Set.of(ExternalAppIntegrationVerificationManifest.CAPABILITY_ID),
                selectors,
                FakeExternalAppHost.class.getClassLoader());
    }

    private static VerifiedMemberResolver configResolver(final String version) {
        final String cfg = internal(FakeExternalAppHost.FakeConfig.class);
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.field(
                "cubism.editor-command.config.instance",
                cfg,
                "INSTANCE",
                "L" + cfg + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.method(
                "cubism.editor-command.config.read",
                cfg,
                "read",
                "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.editor-command.config.write",
                cfg,
                "write",
                "(Ljava/lang/String;Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                version,
                "ui-top-menu",
                Set.of("cubism.ui.top-menu"),
                selectors,
                FakeExternalAppHost.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class FakeExternalAppHost {
        public static final FakeCompanion COMPANION = new FakeCompanion();
        public static final FakeServer SERVER = new FakeServer();
        public static final FakeConfig CONFIG = FakeConfig.INSTANCE;
        static volatile boolean remoteConnect;
        static volatile boolean failOnStart;
        static volatile boolean failOnStop;
        static volatile OutOfMemoryError fatalOnStart;
        static volatile Runnable onStartHook;
        static volatile Runnable onStopHook;

        static void reset() {
            SERVER.port = 22033;
            SERVER.connected = false;
            SERVER.started = false;
            remoteConnect = false;
            failOnStart = false;
            failOnStop = false;
            fatalOnStart = null;
            onStartHook = null;
            onStopHook = null;
            CONFIG.values.clear();
        }

        public static boolean isRemoteConnect() {
            return remoteConnect;
        }

        public static final class FakeManager {
            public static final FakeManager INSTANCE = new FakeManager();

            public FakeServer getServer() {
                return SERVER;
            }

            public void stop() {
                final Runnable hook = onStopHook;
                if (hook != null) hook.run();
                if (failOnStop) {
                    throw new IllegalStateException("injected stop failure");
                }
                SERVER.connected = false;
            }
        }

        public static final class FakeServer {
            volatile int port = 22033;
            volatile boolean connected;
            volatile boolean started;

            public int getPort() {
                return port;
            }

            public void setPort(final int port) {
                this.port = port;
            }

            public boolean isConnected() {
                return connected;
            }

            public void start() {
                final Runnable hook = onStartHook;
                if (hook != null) hook.run();
                final OutOfMemoryError fatal = fatalOnStart;
                if (fatal != null) {
                    throw fatal;
                }
                if (failOnStart) {
                    throw new IllegalStateException("injected start failure");
                }
                this.started = true;
                this.connected = true;
            }
        }

        public static final class FakeCompanion {
            public void setRemoteConnect(final boolean allow) {
                remoteConnect = allow;
            }
        }

        public static final class FakeConfig {
            public static final FakeConfig INSTANCE = new FakeConfig();
            final Map<String, Object> values = new HashMap<>();

            public Object read(final String key, final Object defaultValue) {
                return values.getOrDefault(key, defaultValue);
            }

            public void write(final String key, final Object value) {
                values.put(key, value);
            }
        }
    }
}
